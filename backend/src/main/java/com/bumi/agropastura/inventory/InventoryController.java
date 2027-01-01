package com.bumi.agropastura.inventory;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.inventory.InventoryDtos.*;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * Generic inventory (H2 / D6). Reads and writes need the inventory scope,
 * and stock issues from the field use the field-operator role. The movement and reservation posts take an
 * optional Idempotency-Key, so a network retry cannot move stock twice.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class InventoryController {

    private static final String INVENTORY = "inventory";

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final InventoryService inventory;
    private final MrpForecastService mrpForecast;
    private final IdempotencyService idempotency;

    private record Caller(UUID user, UUID organizationId, Role role) {
    }

    private Caller reader(Authentication auth, UUID farmId) {
        UUID user = FarmAccessGuard.userId(auth);
        Role role = guard.requireScope(user, farmId, Role.FIELD_OPERATOR, INVENTORY);
        return caller(user, farmId, role);
    }

    private Caller writer(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        Role role = guard.requireScope(user, farmId, min, INVENTORY);
        return caller(user, farmId, role);
    }

    private Caller caller(UUID user, UUID farmId, Role role) {
        Farm farm = farms.selectById(farmId);
        modules.requireEnabled(farm.getOrganizationId(), INVENTORY);
        return new Caller(user, farm.getOrganizationId(), role);
    }

    // ------------------------------------------------------------------ catalog

    @PostMapping("/farms/{farmId}/inventory/warehouses")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createWarehouse(Authentication auth, @PathVariable UUID farmId,
                                 @Valid @RequestBody WarehouseRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return new IdDto(inventory.createWarehouse(farmId, c.organizationId(), c.user(), r));
    }

    @GetMapping("/farms/{farmId}/inventory/warehouses")
    public List<WarehouseDto> warehouses(Authentication auth, @PathVariable UUID farmId) {
        reader(auth, farmId);
        return inventory.warehouses(farmId);
    }

    @PostMapping("/farms/{farmId}/inventory/bins")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createBin(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody BinRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return new IdDto(inventory.createBin(farmId, c.user(), r));
    }

    @GetMapping("/farms/{farmId}/inventory/bins")
    public List<BinDto> bins(Authentication auth, @PathVariable UUID farmId) {
        reader(auth, farmId);
        return inventory.bins(farmId);
    }

    @PostMapping("/farms/{farmId}/inventory/items")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createItem(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody ItemRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return new IdDto(inventory.createItem(c.organizationId(), c.user(), r));
    }

    @GetMapping("/farms/{farmId}/inventory/items")
    public List<ItemDto> items(Authentication auth, @PathVariable UUID farmId) {
        Caller c = reader(auth, farmId);
        return inventory.items(c.organizationId(), farmId);
    }

    @PatchMapping("/farms/{farmId}/inventory/items/{itemId}")
    public ItemDto updateItem(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID itemId,
                              @Valid @RequestBody ItemUpdateRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return inventory.updateItem(c.organizationId(), itemId, r, inventory.farmToday(farmId));
    }

    // ------------------------------------------------------------------ movements

    @PostMapping("/farms/{farmId}/inventory/receipts")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto receive(Authentication auth, @PathVariable UUID farmId,
                         @RequestHeader(value = "Idempotency-Key", required = false) String key,
                         @Valid @RequestBody ReceiptRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /inventory/receipts", key, r, 201,
                () -> new IdDto(inventory.receive(farmId, c.organizationId(), c.user(), r)), IdDto.class);
    }

    @PostMapping("/farms/{farmId}/inventory/issues")
    public IssueResultDto issue(Authentication auth, @PathVariable UUID farmId,
                                @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                @Valid @RequestBody IssueRequest r) {
        Caller c = writer(auth, farmId, Role.FIELD_OPERATOR);
        boolean includeCost = c.role().atLeast(Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /inventory/issues", key, r, 200,
                () -> inventory.issue(farmId, c.organizationId(), c.user(), r, includeCost), IssueResultDto.class);
    }

    @PostMapping("/farms/{farmId}/inventory/transfers")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto transfer(Authentication auth, @PathVariable UUID farmId,
                          @RequestHeader(value = "Idempotency-Key", required = false) String key,
                          @Valid @RequestBody TransferRequest r) {
        Caller c = writer(auth, farmId, Role.FIELD_OPERATOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /inventory/transfers", key, r, 201,
                () -> new IdDto(inventory.transfer(farmId, c.organizationId(), c.user(), r)), IdDto.class);
    }

    @PostMapping("/farms/{farmId}/inventory/adjustments")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto adjust(Authentication auth, @PathVariable UUID farmId,
                        @RequestHeader(value = "Idempotency-Key", required = false) String key,
                        @Valid @RequestBody AdjustmentRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /inventory/adjustments", key, r, 201,
                () -> new IdDto(inventory.adjust(farmId, c.organizationId(), c.user(), r)), IdDto.class);
    }

    // ------------------------------------------------------------------ reservations

    @PostMapping("/farms/{farmId}/inventory/reservations")
    @ResponseStatus(HttpStatus.CREATED)
    public ReservationDto reserve(Authentication auth, @PathVariable UUID farmId,
                                  @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                  @Valid @RequestBody ReservationRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /inventory/reservations", key, r, 201,
                () -> inventory.reserve(farmId, c.organizationId(), c.user(), r), ReservationDto.class);
    }

    @PostMapping("/farms/{farmId}/inventory/reservations/{id}/release")
    public ReservationDto release(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return inventory.release(farmId, c.organizationId(), id);
    }

    @GetMapping("/farms/{farmId}/inventory/reservations")
    public List<ReservationDto> reservations(Authentication auth, @PathVariable UUID farmId) {
        reader(auth, farmId);
        return inventory.reservations(farmId);
    }

    // ------------------------------------------------------------------ reads

    @GetMapping("/farms/{farmId}/inventory/stock")
    public List<StockDto> stock(Authentication auth, @PathVariable UUID farmId) {
        Caller c = reader(auth, farmId);
        return inventory.stock(farmId, c.organizationId());
    }

    @GetMapping("/farms/{farmId}/inventory/low-stock")
    public List<StockDto> lowStock(Authentication auth, @PathVariable UUID farmId) {
        Caller c = reader(auth, farmId);
        return inventory.lowStock(farmId, c.organizationId());
    }

    @GetMapping("/farms/{farmId}/inventory/movements")
    public List<MovementDto> movements(Authentication auth, @PathVariable UUID farmId,
                                       @RequestParam(required = false) String q,
                                       @RequestParam(required = false) String category,
                                       @RequestParam(required = false) String type,
                                       @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate from,
                                       @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate to,
                                       @RequestParam(defaultValue = "200") int limit,
                                       @RequestParam(defaultValue = "0") int offset) {
        Caller c = reader(auth, farmId);
        return inventory.movements(farmId, new InventoryService.MovementFilter(q, category, type, from, to, limit, offset),
                c.role().atLeast(Role.SUPERVISOR));
    }

    @GetMapping("/farms/{farmId}/inventory/bin-stock")
    public List<BinStockDto> binStock(Authentication auth, @PathVariable UUID farmId) {
        reader(auth, farmId);
        return inventory.binStock(farmId);
    }

    @GetMapping("/farms/{farmId}/inventory/items/{itemId}/lots")
    public List<LotDto> lots(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID itemId) {
        Caller c = reader(auth, farmId);
        return inventory.lots(farmId, itemId, c.role().atLeast(Role.SUPERVISOR));
    }

    @PostMapping("/farms/{farmId}/inventory/lots/{lotId}/hold")
    public LotDto holdLot(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID lotId,
                          @Valid @RequestBody LotHoldRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return inventory.holdLot(farmId, c.organizationId(), c.user(), lotId, r.reason());
    }

    @PostMapping("/farms/{farmId}/inventory/lots/{lotId}/release")
    public LotDto releaseLot(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID lotId,
                             @Valid @RequestBody LotHoldRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return inventory.releaseLot(farmId, c.organizationId(), c.user(), lotId, r.reason());
    }

    @GetMapping("/farms/{farmId}/inventory/cost-summary")
    public InventoryCostSummaryDto costSummary(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate from,
            @RequestParam @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate to) {
        Caller c = writer(auth, farmId, Role.MANAGER);
        return inventory.costSummary(farmId, c.organizationId(), from, to);
    }

    @GetMapping("/farms/{farmId}/inventory/mrp-forecast")
    public MrpForecastDtos.MrpForecastDto mrpForecast(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(defaultValue = "90") int horizonDays) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return mrpForecast.forecast(farmId, c.organizationId(), horizonDays, c.role().atLeast(Role.MANAGER));
    }

    @GetMapping("/farms/{farmId}/inventory/nutrient-item-mappings")
    public MrpForecastDtos.NutrientItemMappingsResponseDto nutrientItemMappings(
            Authentication auth, @PathVariable UUID farmId) {
        Caller c = reader(auth, farmId);
        return mrpForecast.listNutrientItemMappings(c.organizationId());
    }

    @PutMapping("/farms/{farmId}/inventory/nutrient-item-mappings/{nutrientCode}")
    public MrpForecastDtos.NutrientItemMappingsResponseDto upsertNutrientItemMapping(
            Authentication auth, @PathVariable UUID farmId,
            @PathVariable String nutrientCode,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody MrpForecastDtos.NutrientItemMappingRequest r) {
        Caller c = writer(auth, farmId, Role.MANAGER);
        guard.requireScope(c.user(), farmId, Role.MANAGER, "crop");
        return idempotency.executeAtomic(farmId, c.user(),
                "PUT /inventory/nutrient-item-mappings/" + nutrientCode.toUpperCase(java.util.Locale.ROOT),
                key, r, 200,
                () -> mrpForecast.upsertNutrientItemMapping(c.organizationId(), c.user(), nutrientCode, r),
                MrpForecastDtos.NutrientItemMappingsResponseDto.class);
    }

    @DeleteMapping("/farms/{farmId}/inventory/nutrient-item-mappings/{nutrientCode}")
    public MrpForecastDtos.NutrientItemMappingsResponseDto deleteNutrientItemMapping(
            Authentication auth, @PathVariable UUID farmId,
            @PathVariable String nutrientCode,
            @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        Caller c = writer(auth, farmId, Role.MANAGER);
        guard.requireScope(c.user(), farmId, Role.MANAGER, "crop");
        return idempotency.executeAtomic(farmId, c.user(),
                "DELETE /inventory/nutrient-item-mappings/" + nutrientCode.toUpperCase(java.util.Locale.ROOT),
                key, nutrientCode.toUpperCase(java.util.Locale.ROOT), 200,
                () -> mrpForecast.deleteNutrientItemMapping(c.organizationId(), nutrientCode),
                MrpForecastDtos.NutrientItemMappingsResponseDto.class);
    }
}
