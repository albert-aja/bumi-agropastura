package com.bumi.agropastura.manure;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.manure.ManureDtos.*;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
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

/**
 * Manure stock and biogas. Part of livestock: module and write scope {@code livestock}. Collecting, feeding, taking
 * digestate and logging gas are field work; creating or retiring a digester, discarding and voiding are supervisor;
 * releasing a held lot is manager.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ManureController {

    private static final String LIVESTOCK = "livestock";

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final ManureLotService lots;
    private final BiogasService biogas;
    private final BiogasValueService values;
    private final BiogasDropAlerts dropAlerts;
    private final ManureSpreadService spreads;

    private record Caller(UUID user, UUID organizationId) {
    }

    private Caller reader(Authentication auth, UUID farmId) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.FIELD_OPERATOR, LIVESTOCK);
        return caller(user, farmId);
    }

    private Caller writer(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, min, LIVESTOCK);
        return caller(user, farmId);
    }

    private Caller caller(UUID user, UUID farmId) {
        Farm farm = farms.selectById(farmId);
        modules.requireEnabled(farm.getOrganizationId(), LIVESTOCK);
        return new Caller(user, farm.getOrganizationId());
    }

    @PostMapping("/farms/{farmId}/manure/lots")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto collect(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody CollectRequest r) {
        Caller c = writer(auth, farmId, Role.FIELD_OPERATOR);
        return new IdDto(lots.collect(farmId, c.organizationId(), c.user(), r));
    }

    @GetMapping("/farms/{farmId}/manure/lots")
    public List<LotDto> list(Authentication auth, @PathVariable UUID farmId,
                             @RequestParam(defaultValue = "false") boolean available) {
        reader(auth, farmId);
        return lots.lots(farmId, available);
    }

    @PostMapping("/farms/{farmId}/manure/lots/{id}/release")
    public void release(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                        @Valid @RequestBody ReasonRequest r) {
        Caller c = writer(auth, farmId, Role.MANAGER);
        lots.release(farmId, id, r.reason(), c.user());
    }

    @PostMapping("/farms/{farmId}/manure/lots/{id}/void")
    public void voidLot(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                        @Valid @RequestBody ReasonRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        lots.voidLot(farmId, id, r.reason(), c.user());
    }

    @PostMapping("/farms/{farmId}/manure/lots/{id}/discard")
    public StockDto discard(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                            @Valid @RequestBody DiscardRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return new StockDto(lots.draw(farmId, id, r.id(), "discarded", r.quantity(), null, r.movedOn(),
                r.reason().trim(), c.user()));
    }

    @PostMapping("/farms/{farmId}/manure/lots/{id}/spread")
    @ResponseStatus(HttpStatus.CREATED)
    public SpreadDto spread(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                            @Valid @RequestBody SpreadRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return spreads.spread(farmId, c.organizationId(), id, c.user(), r);
    }

    @GetMapping("/farms/{farmId}/biogas/rates")
    public List<RateDto> rates(Authentication auth, @PathVariable UUID farmId) {
        writer(auth, farmId, Role.SUPERVISOR); // money: supervisors and above
        return values.rates(farmId);
    }

    @PostMapping("/farms/{farmId}/biogas/rates")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto addRate(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody RateRequest r) {
        Caller c = writer(auth, farmId, Role.MANAGER);
        if (r.organizationWide() && !guard.isOrganizationManager(c.user(), farmId)) {
            throw new AccessDeniedException("access denied");
        }
        return new IdDto(values.addRate(farmId, c.organizationId(), c.user(), r));
    }

    @GetMapping("/farms/{farmId}/biogas/valuation")
    public ValuationDto valuation(Authentication auth, @PathVariable UUID farmId,
                                  @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                  @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        writer(auth, farmId, Role.SUPERVISOR);
        return values.valuation(farmId, from, to);
    }

    @PostMapping("/farms/{farmId}/biogas/digesters")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createDigester(Authentication auth, @PathVariable UUID farmId,
                                @Valid @RequestBody DigesterRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return new IdDto(biogas.create(farmId, c.user(), r));
    }

    @GetMapping("/farms/{farmId}/biogas/digesters")
    public List<DigesterDto> digesters(Authentication auth, @PathVariable UUID farmId) {
        reader(auth, farmId);
        return biogas.digesters(farmId);
    }

    @PostMapping("/farms/{farmId}/biogas/digesters/{id}/retire")
    public void retire(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                       @Valid @RequestBody RetireRequest r) {
        writer(auth, farmId, Role.SUPERVISOR);
        biogas.retire(farmId, id, r.retiredOn());
    }

    @PostMapping("/farms/{farmId}/biogas/digesters/{id}/feeds")
    @ResponseStatus(HttpStatus.CREATED)
    public StockDto feed(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                         @Valid @RequestBody FeedRequest r) {
        Caller c = writer(auth, farmId, Role.FIELD_OPERATOR);
        return new StockDto(biogas.feed(farmId, c.organizationId(), id, c.user(), r));
    }

    @PostMapping("/farms/{farmId}/biogas/digesters/{id}/digestate")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto digestate(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                           @Valid @RequestBody DigestateRequest r) {
        Caller c = writer(auth, farmId, Role.FIELD_OPERATOR);
        return new IdDto(biogas.digestate(farmId, c.organizationId(), id, c.user(), r));
    }

    @PostMapping("/farms/{farmId}/biogas/digesters/{id}/logs")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto log(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                     @Valid @RequestBody GasLogRequest r) {
        Caller c = writer(auth, farmId, Role.FIELD_OPERATOR);
        UUID saved = biogas.log(farmId, id, c.user(), r);
        dropAlerts.check(farmId, id);
        return new IdDto(saved);
    }

    @GetMapping("/farms/{farmId}/biogas/digesters/{id}/logs")
    public List<GasLogDto> logs(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        reader(auth, farmId);
        return biogas.logs(farmId, id, from, to);
    }

    @PostMapping("/farms/{farmId}/biogas/logs/{id}/void")
    public void voidLog(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                        @Valid @RequestBody ReasonRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        dropAlerts.check(farmId, biogas.voidLog(farmId, id, r.reason(), c.user()));
    }

    @GetMapping("/farms/{farmId}/biogas/digesters/{id}/summary")
    public BiogasSummaryDto summary(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                    @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                    @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        reader(auth, farmId);
        return biogas.summary(farmId, id, from, to);
    }
}
