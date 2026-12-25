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
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * Manure stock. Part of livestock: module and write scope {@code livestock}. Collecting is field work,
 * discarding and voiding are supervisor, releasing a held lot is manager.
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

    private record Caller(UUID user, UUID organizationId) {
    }

    private Caller reader(Authentication auth, UUID farmId) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.FIELD_OPERATOR);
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
}
