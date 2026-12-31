package com.bumi.agropastura.inventory;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Request and response shapes for the generic inventory API. */
public final class InventoryDtos {

    private InventoryDtos() {
    }

    public record WarehouseRequest(
            @NotBlank @Size(max = 40) String code,
            @NotBlank @Size(max = 120) String name) {
    }

    public record WarehouseDto(UUID id, String code, String name) {
    }

    public record BinRequest(
            @NotNull UUID warehouseId,
            @NotBlank @Size(max = 40) String code) {
    }

    public record BinDto(UUID id, UUID warehouseId, String code) {
    }

    public record ItemRequest(
            @NotBlank @Size(max = 60) String code,
            @NotBlank @Size(max = 160) String name,
            @NotBlank String category,
            @NotBlank String uomCode,
            @DecimalMin("0") BigDecimal reorderThreshold,
            UUID cropProtectionProductId,
            @Size(max = 64) String modeOfActionGroup) {
        public ItemRequest(String code, String name, String category, String uomCode) {
            this(code, name, category, uomCode, null, null, null);
        }
        public ItemRequest(String code, String name, String category, String uomCode, BigDecimal reorderThreshold) {
            this(code, name, category, uomCode, reorderThreshold, null, null);
        }
        public ItemRequest(String code, String name, String category, String uomCode,
                           BigDecimal reorderThreshold, UUID cropProtectionProductId) {
            this(code, name, category, uomCode, reorderThreshold, cropProtectionProductId, null);
        }
    }

    public record ItemUpdateRequest(
            @DecimalMin("0") BigDecimal reorderThreshold,
            boolean clearReorderThreshold,
            UUID cropProtectionProductId,
            boolean clearCropProtectionProductId,
            @Size(max = 64) String modeOfActionGroup,
            boolean clearModeOfActionGroup) {
        public ItemUpdateRequest(BigDecimal reorderThreshold, boolean clearReorderThreshold) {
            this(reorderThreshold, clearReorderThreshold, null, false, null, false);
        }
        public ItemUpdateRequest(BigDecimal reorderThreshold, boolean clearReorderThreshold,
                                 UUID cropProtectionProductId, boolean clearCropProtectionProductId) {
            this(reorderThreshold, clearReorderThreshold, cropProtectionProductId, clearCropProtectionProductId, null, false);
        }
    }

    public record ItemDto(UUID id, String code, String name, String category, String uomCode,
                          BigDecimal reorderThreshold,
                          UUID cropProtectionProductId,
                          String cropProtectionProductCode,
                          String cropProtectionProductName,
                          String cropProtectionActiveIngredient,
                          UUID cropProtectionVersionId,
                          Integer defaultPhiDays,
                          Integer defaultReiHours,
                          String modeOfActionGroup) {
        public ItemDto(UUID id, String code, String name, String category, String uomCode) {
            this(id, code, name, category, uomCode, null, null, null, null, null, null, null, null, null);
        }
        public ItemDto(UUID id, String code, String name, String category, String uomCode,
                       BigDecimal reorderThreshold) {
            this(id, code, name, category, uomCode, reorderThreshold, null, null, null, null, null, null, null, null);
        }
        public ItemDto(UUID id, String code, String name, String category, String uomCode,
                       BigDecimal reorderThreshold, UUID cropProtectionProductId,
                       String cropProtectionProductCode, String cropProtectionProductName,
                       String cropProtectionActiveIngredient, UUID cropProtectionVersionId,
                       Integer defaultPhiDays, Integer defaultReiHours) {
            this(id, code, name, category, uomCode, reorderThreshold, cropProtectionProductId,
                    cropProtectionProductCode, cropProtectionProductName, cropProtectionActiveIngredient,
                    cropProtectionVersionId, defaultPhiDays, defaultReiHours, null);
        }
    }

    /** Receipt creates the lot when {@code lotCode} is new. Expiry of an existing lot cannot change. */
    public record ReceiptRequest(
            @NotNull UUID itemId,
            @NotNull UUID binId,
            @NotBlank @Size(max = 80) String lotCode,
            LocalDate expiresOn,
            @NotNull @Positive BigDecimal quantity,
            @DecimalMin("0") BigDecimal unitCostIdr) {
        public ReceiptRequest(UUID itemId, UUID binId, String lotCode, LocalDate expiresOn, BigDecimal quantity) {
            this(itemId, binId, lotCode, expiresOn, quantity, null);
        }
    }

    /** Issue takes FEFO from usable lots. With {@code reservationId} it also fulfils that hold. */
    public record IssueRequest(
            @NotNull UUID itemId,
            @NotNull @Positive BigDecimal quantity,
            @NotNull String referenceType,
            @NotNull UUID referenceId,
            UUID reservationId) {
    }

    public record TransferRequest(
            @NotNull UUID itemId,
            @NotNull UUID lotId,
            @NotNull UUID fromBinId,
            @NotNull UUID toBinId,
            @NotNull @Positive BigDecimal quantity) {
    }

    /** Signed correction. Reason is mandatory and the result may not go below zero. */
    public record AdjustmentRequest(
            @NotNull UUID itemId,
            @NotNull UUID lotId,
            @NotNull UUID binId,
            @NotNull BigDecimal quantity,
            @NotBlank @Size(max = 300) String reason) {
    }

    public record ReservationRequest(
            @NotNull UUID itemId,
            @NotNull @Positive BigDecimal quantity,
            @NotNull String referenceType,
            @NotNull UUID referenceId,
            LocalDate neededBy) {
    }

    public record ReservationDto(
            UUID id,
            UUID itemId,
            BigDecimal quantity,
            BigDecimal fulfilledQuantity,
            String referenceType,
            UUID referenceId,
            String status) {
    }

    /** Per item: on hand, expired part, reserved by active holds, and what can still be promised. */
    public record StockDto(
            UUID itemId,
            String code,
            String name,
            String uomCode,
            BigDecimal onHand,
            BigDecimal expired,
            BigDecimal reserved,
            BigDecimal available,
            BigDecimal reorderThreshold,
            boolean lowStock) {
        public StockDto(UUID itemId, String code, String name, String uomCode,
                        BigDecimal onHand, BigDecimal expired, BigDecimal reserved, BigDecimal available) {
            this(itemId, code, name, uomCode, onHand, expired, reserved, available, null, false);
        }
    }

    public record LotHoldRequest(
            @NotBlank @Size(max = 500) String reason) {
    }

    public record LotDto(UUID lotId, String lotCode, LocalDate expiresOn, boolean expired, BigDecimal onHand,
                         BigDecimal unitCostIdr, String currency, boolean blocked, String blockReason) {
        public LotDto(UUID lotId, String lotCode, LocalDate expiresOn, boolean expired, BigDecimal onHand,
                      BigDecimal unitCostIdr, String currency) {
            this(lotId, lotCode, expiresOn, expired, onHand, unitCostIdr, currency, false, null);
        }
    }

    public record MovementDto(UUID id, UUID itemId, String itemCode, String itemName, UUID lotId, String lotCode,
                              UUID binId, String binCode, String warehouseName, String movementType,
                              BigDecimal quantity, String uomCode, String referenceType, UUID referenceId,
                              String reason, java.time.OffsetDateTime createdAt,
                              BigDecimal unitCostIdr, BigDecimal totalCostIdr, String currency) {
    }

    public record BinStockDto(UUID itemId, String itemCode, String itemName, UUID binId, String binCode,
                              String warehouseName, BigDecimal onHand, String uomCode) {
    }

    public record AllocationDto(UUID lotId, UUID binId, BigDecimal quantity,
                                BigDecimal unitCostIdr, BigDecimal totalCostIdr) {
    }

    public record IssueResultDto(UUID referenceId, List<AllocationDto> allocations,
                                 BigDecimal totalCostIdr, boolean costIncomplete) {
    }

    public record ItemCostValuationDto(
            UUID itemId,
            String code,
            String name,
            String category,
            String uomCode,
            BigDecimal onHand,
            BigDecimal pricedOnHand,
            BigDecimal unpricedOnHand,
            BigDecimal avgUnitCostIdr,
            BigDecimal knownValueIdr,
            BigDecimal totalValueIdr,
            boolean incomplete) {
    }

    public record IssueCostByConsumerDto(
            String referenceType,
            UUID referenceId,
            int issueCount,
            BigDecimal knownCostIdr,
            int unpricedIssueCount,
            BigDecimal totalCostIdr,
            boolean incomplete) {
    }

    public record InventoryCostSummaryDto(
            LocalDate from,
            LocalDate to,
            String currency,
            BigDecimal knownStockValueIdr,
            int unpricedLotCount,
            boolean stockIncomplete,
            BigDecimal knownIssuedCostIdr,
            int unpricedIssueCount,
            boolean issuedIncomplete,
            List<ItemCostValuationDto> items,
            List<IssueCostByConsumerDto> issuedByConsumer) {
    }
}
