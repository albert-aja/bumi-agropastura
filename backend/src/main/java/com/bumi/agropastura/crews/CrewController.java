package com.bumi.agropastura.crews;

import com.bumi.agropastura.crews.CrewDtos.*;
import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Farm-scoped crews, contractors, attendance, piece rates, and earnings summary (field_ops scope). */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/crews")
@RequiredArgsConstructor
public class CrewController {

    private static final String SCOPE = "field_ops";

    private final FarmAccessGuard guard;
    private final ModuleConfigService modules;
    private final CrewService crews;
    private final IdempotencyService idempotency;

    private record Caller(UUID user, Role role) {}

    private Caller require(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        Role role = guard.requireScope(user, farmId, min, SCOPE);
        UUID orgId = guard.accessibleFarms(user).stream()
                .filter(f -> f.getId().equals(farmId)).findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"))
                .getOrganizationId();
        modules.requireEnabled(orgId, SCOPE);
        return new Caller(user, role);
    }

    @GetMapping
    public List<CrewDto> listCrews(Authentication auth, @PathVariable UUID farmId) {
        require(auth, farmId, Role.SUPERVISOR);
        return crews.listCrews(farmId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createCrew(Authentication auth, @PathVariable UUID farmId,
                            @RequestHeader(value = "Idempotency-Key", required = false) String key,
                            @Valid @RequestBody CrewCreateRequest req) {
        Caller c = require(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /crews", key, req, 201,
                () -> new IdDto(crews.createCrew(farmId, req, c.user())), IdDto.class);
    }

    @GetMapping("/workers")
    public List<WorkerDto> listWorkers(Authentication auth, @PathVariable UUID farmId) {
        Caller c = require(auth, farmId, Role.SUPERVISOR);
        return crews.listWorkers(farmId, c.role().atLeast(Role.MANAGER));
    }

    @PostMapping("/workers")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createWorker(Authentication auth, @PathVariable UUID farmId,
                              @RequestHeader(value = "Idempotency-Key", required = false) String key,
                              @Valid @RequestBody WorkerCreateRequest req) {
        Caller c = require(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /crews/workers", key, req, 201,
                () -> new IdDto(crews.createWorker(farmId, req, c.user(), c.role().atLeast(Role.MANAGER))), IdDto.class);
    }

    @PatchMapping("/workers/{workerId}")
    public WorkerDto updateWorker(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID workerId,
                                  @Valid @RequestBody WorkerUpdateRequest req) {
        require(auth, farmId, Role.MANAGER);
        return crews.updateWorker(farmId, workerId, req);
    }

    @GetMapping("/piece-rates")
    public List<PieceRateDto> listPieceRates(Authentication auth, @PathVariable UUID farmId) {
        require(auth, farmId, Role.MANAGER);
        return crews.listPieceRates(farmId);
    }

    @PostMapping("/piece-rates")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createPieceRate(Authentication auth, @PathVariable UUID farmId,
                                 @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                 @Valid @RequestBody PieceRateRequest req) {
        Caller c = require(auth, farmId, Role.MANAGER);
        return idempotency.executeAtomic(farmId, c.user(), "POST /crews/piece-rates", key, req, 201,
                () -> new IdDto(crews.createPieceRate(farmId, req, c.user())), IdDto.class);
    }

    @GetMapping("/attendance")
    public List<AttendanceDto> listAttendance(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID crewId,
            @RequestParam(required = false) UUID workerId) {
        require(auth, farmId, Role.SUPERVISOR);
        return crews.listAttendance(farmId, from, to, crewId, workerId);
    }

    @PostMapping("/attendance")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto recordAttendance(Authentication auth, @PathVariable UUID farmId,
                                  @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                  @Valid @RequestBody AttendanceRequest req) {
        Caller c = require(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /crews/attendance", key, req, 201,
                () -> new IdDto(crews.recordAttendance(farmId, req, c.user())), IdDto.class);
    }

    @GetMapping("/piece-entries")
    public List<PieceEntryDto> listPieceEntries(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID crewId,
            @RequestParam(required = false) UUID workerId) {
        require(auth, farmId, Role.SUPERVISOR);
        return crews.listPieceEntries(farmId, from, to, crewId, workerId);
    }

    @PostMapping("/piece-entries")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto recordPieceEntry(Authentication auth, @PathVariable UUID farmId,
                                  @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                  @Valid @RequestBody PieceEntryRequest req) {
        Caller c = require(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /crews/piece-entries", key, req, 201,
                () -> new IdDto(crews.recordPieceEntry(farmId, req, c.user())), IdDto.class);
    }

    @GetMapping("/earnings")
    public EarningsSummaryDto earnings(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        require(auth, farmId, Role.MANAGER);
        return crews.earnings(farmId, from, to);
    }
}
