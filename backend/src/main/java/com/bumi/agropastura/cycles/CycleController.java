package com.bumi.agropastura.cycles;

import com.bumi.agropastura.cycles.CycleDtos.CloseHerdRequest;
import com.bumi.agropastura.cycles.CycleDtos.CloseHerdResult;
import com.bumi.agropastura.cycles.CycleDtos.CloseRequest;
import com.bumi.agropastura.cycles.CycleDtos.CloseResult;
import com.bumi.agropastura.cycles.CycleDtos.CycleTargets;
import com.bumi.agropastura.cycles.CycleDtos.CycleTargetsDto;
import com.bumi.agropastura.cycles.CycleDtos.ReviseRequest;
import com.bumi.agropastura.cycles.CycleDtos.ScorecardDto;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Cycle targets, closing and scorecards. The module and scope follow the cycle type; cost needs finance access. */
@RestController
@RequestMapping("/api/v1/farms/{farmId}")
@RequiredArgsConstructor
public class CycleController {

    private final FarmAccessGuard guard;
    private final ModuleConfigService modules;
    private final FarmMapper farms;
    private final CycleTargetService targets;
    private final CycleScorecardService scorecards;
    private final CycleCloseService closes;
    private final IdempotencyService idempotency;

    private record Caller(UUID user, boolean finance) {}

    private Caller require(Authentication auth, UUID farmId, CycleType type, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        Role role = guard.requireScope(user, farmId, min, type.scope());
        UUID org = farms.selectById(farmId).getOrganizationId();
        modules.requireEnabled(org, type.moduleKey());
        return new Caller(user, role.atLeast(Role.MANAGER) && modules.isEnabled(org, "ag_business"));
    }

    @GetMapping("/cycles/{type}/{subjectId}/targets")
    public CycleTargetsDto targets(Authentication auth, @PathVariable UUID farmId, @PathVariable String type,
                                   @PathVariable UUID subjectId) {
        CycleType cycle = CycleType.fromDb(type);
        Caller caller = require(auth, farmId, cycle, Role.FIELD_OPERATOR);
        return visible(targets.current(farmId, cycle, subjectId), caller);
    }

    @PutMapping("/cycles/{type}/{subjectId}/targets")
    public CycleTargetsDto saveTargets(Authentication auth, @PathVariable UUID farmId, @PathVariable String type,
                                       @PathVariable UUID subjectId, @Valid @RequestBody CycleTargets body) {
        CycleType cycle = CycleType.fromDb(type);
        Caller caller = require(auth, farmId, cycle, Role.SUPERVISOR);
        CycleTargets saved = body;
        if (!caller.finance()) {
            if (body.unitCostIdr() != null) throw new AccessDeniedException("access denied");
            // keep the cost target this caller cannot see
            saved = body.withUnitCost(targets.latest(farmId, cycle, subjectId).unitCostIdr());
        }
        targets.save(farmId, cycle, subjectId, saved, caller.user());
        return visible(targets.current(farmId, cycle, subjectId), caller);
    }

    @GetMapping("/cycles/{type}/{subjectId}/scorecards")
    public List<ScorecardDto> scorecards(Authentication auth, @PathVariable UUID farmId, @PathVariable String type,
                                         @PathVariable UUID subjectId) {
        CycleType cycle = CycleType.fromDb(type);
        Caller caller = require(auth, farmId, cycle, Role.FIELD_OPERATOR);
        // proves the cycle is on this farm
        targets.current(farmId, cycle, subjectId);
        return scorecards.list(farmId, cycle, subjectId).stream().map(s -> visible(s, caller)).toList();
    }

    @GetMapping("/cycle-history")
    public List<CycleDtos.HistoryRow> history(Authentication auth, @PathVariable UUID farmId,
                                              @RequestParam String profileKind, @RequestParam UUID profileId) {
        Caller caller = require(auth, farmId, CycleType.fromProfileKind(profileKind), Role.FIELD_OPERATOR);
        return scorecards.history(farmId, profileKind, profileId).stream()
                .map(r -> caller.finance() ? r : new CycleDtos.HistoryRow(r.subjectId(), r.subjectType(), r.label(),
                        r.profileVersionId(), r.profileVersion(), r.startedOn(), r.endedOn(),
                        r.metrics().stream().filter(m -> !CycleScorecardService.isCost(m)).toList(), r.notes()))
                .toList();
    }

    @GetMapping("/crop-batches")
    public List<CycleDtos.CropBatch> cropBatches(Authentication auth, @PathVariable UUID farmId,
                                                 @RequestParam UUID zoneId) {
        require(auth, farmId, CycleType.BATCH, Role.FIELD_OPERATOR);
        return closes.cropBatches(farmId, zoneId);
    }

    @PostMapping("/crop-batches/{batchId}/close")
    public CloseResult closeCrop(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID batchId,
                                 @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                 @Valid @RequestBody CloseRequest body) {
        Caller caller = require(auth, farmId, CycleType.BATCH, Role.SUPERVISOR);
        requireKey(key);
        return idempotency.executeAtomic(farmId, caller.user(), "POST /crop-batches/" + batchId + "/close", key,
                body, 200, () -> {
                    closes.closeCrop(farmId, batchId, body.lastDay(), caller.user());
                    return new CloseResult(batchId, body.lastDay());
                }, CloseResult.class);
    }

    @PostMapping("/animal-groups/{groupId}/close")
    public CloseHerdResult closeHerd(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID groupId,
                                     @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                     @Valid @RequestBody CloseHerdRequest body) {
        Caller caller = require(auth, farmId, CycleType.HERD, Role.SUPERVISOR);
        requireKey(key);
        return idempotency.executeAtomic(farmId, caller.user(), "POST /animal-groups/" + groupId + "/close", key,
                body, 200, () -> {
                    closes.closeHerd(farmId, groupId, body.closedOn(), body.placedOn(), body.soldWeightKg(),
                            caller.user());
                    return new CloseHerdResult(groupId, body.closedOn());
                }, CloseHerdResult.class);
    }

    @PostMapping("/cycles/{type}/{subjectId}/scorecards")
    @ResponseStatus(HttpStatus.CREATED)
    public ScorecardDto revise(Authentication auth, @PathVariable UUID farmId, @PathVariable String type,
                               @PathVariable UUID subjectId,
                               @RequestHeader(value = "Idempotency-Key", required = false) String key,
                               @Valid @RequestBody ReviseRequest body) {
        CycleType cycle = CycleType.fromDb(type);
        Caller caller = require(auth, farmId, cycle, Role.SUPERVISOR);
        requireKey(key);
        return visible(idempotency.executeAtomic(farmId, caller.user(),
                "POST /cycles/" + type + "/" + subjectId + "/scorecards", key, body, 201,
                () -> scorecards.revise(farmId, cycle, subjectId, body.reason(), caller.user()),
                ScorecardDto.class), caller);
    }

    private static void requireKey(String key) {
        if (key == null || key.isBlank()) throw new IllegalArgumentException("Idempotency-Key header is required");
    }

    private static ScorecardDto visible(ScorecardDto s, Caller caller) {
        if (caller.finance()) return s;
        return new ScorecardDto(s.id(), s.subjectType(), s.subjectId(), s.label(), s.revision(), s.reason(),
                s.startedOn(), s.endedOn(), s.metrics().stream().filter(m -> !CycleScorecardService.isCost(m)).toList(),
                s.alerts(), s.notes(), null, s.automatic(), s.createdAt());
    }

    private static CycleTargetsDto visible(CycleTargetsDto dto, Caller caller) {
        return caller.finance() ? dto
                : new CycleTargetsDto(dto.current().withUnitCost(null), dto.suggested(), dto.locked());
    }
}
