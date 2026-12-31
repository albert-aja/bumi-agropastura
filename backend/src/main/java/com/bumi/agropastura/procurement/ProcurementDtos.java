package com.bumi.agropastura.procurement;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Request and response records for purchasing. Prices are null below manager. */
public final class ProcurementDtos {

    private ProcurementDtos() {
    }

    // ------------------------------------------------------------------ orders

    public record StockOrderDto(
            UUID id,
            String orderCode,
            UUID supplierId,
            String supplierName,
            LocalDate orderDate,
            LocalDate expectedDate,
            String status,
            String closedShortReason,
            String notes,
            List<StockOrderLineDto> lines) {
    }

    public record StockOrderLineDto(
            UUID id,
            UUID itemId,
            String itemName,
            String uomCode,
            BigDecimal orderedQty,
            BigDecimal acceptedQty,
            BigDecimal outstandingQty,
            BigDecimal unitPriceIdr) {
    }

    public record StockOrderRequest(
            @NotBlank @Size(max = 40) String orderCode,
            @NotNull UUID supplierId,
            @NotNull LocalDate orderDate,
            LocalDate expectedDate,
            @Size(max = 1000) String notes,
            @NotEmpty @Valid List<StockOrderLineInput> lines) {
    }

    public record StockOrderLineInput(
            @NotNull UUID itemId,
            @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal quantity,
            @DecimalMin("0") BigDecimal unitPriceIdr,
            UUID requestLineId) {
    }

    public record CloseShortRequest(@NotBlank @Size(max = 500) String reason) {
    }

    // ------------------------------------------------------------------ requests

    public record SuggestionDto(
            UUID itemId,
            String itemName,
            String uomCode,
            BigDecimal suggestedQty,
            BigDecimal lowStockGap,
            BigDecimal forecastGap,
            BigDecimal incomingQty,
            LocalDate neededBy,
            LocalDate orderBy,
            List<String> reasons,
            boolean placeholder) {
    }

    public record SuggestionsDto(List<SuggestionDto> suggestions, int unlinkedForecastLines) {
    }

    public record PurchaseRequestInput(
            @Size(max = 1000) String note,
            @NotEmpty @Valid List<PurchaseRequestLineInput> lines) {
    }

    public record PurchaseRequestLineInput(
            @NotNull UUID itemId,
            @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal quantity,
            LocalDate neededBy,
            @Pattern(regexp = "manual|low_stock|forecast") String source) {
    }

    public record DecisionRequest(@Size(max = 500) String note) {
    }

    public record PurchaseRequestDto(
            UUID id,
            String status,
            String note,
            UUID createdBy,
            Instant createdAt,
            UUID decidedBy,
            Instant decidedAt,
            String decisionNote,
            boolean samePerson,
            List<PurchaseRequestLineDto> lines) {
    }

    public record PurchaseRequestLineDto(
            UUID id,
            UUID itemId,
            String itemName,
            String uomCode,
            BigDecimal quantity,
            LocalDate neededBy,
            String source,
            String orderCode) {
    }

    // ------------------------------------------------------------------ scorecards

    /** A measure without a sample is null, never zero. */
    public record ScorecardDto(
            UUID supplierId,
            String supplierName,
            int finishedOrders,
            Integer medianLeadDays,
            BigDecimal onTimePct,
            int onTimeSample,
            BigDecimal fillPct,
            BigDecimal rejectedLinePct,
            int overdueOpenOrders,
            boolean enoughData) {
    }

    // ------------------------------------------------------------------ deliveries

    public record GoodsReceiptRequest(
            @NotNull UUID id,
            @NotNull UUID orderId,
            @NotNull LocalDate deliveredOn,
            @Size(max = 60) String deliveryNoteNo,
            @Size(max = 1000) String notes,
            @NotEmpty @Valid List<GoodsReceiptLineInput> lines) {
    }

    public record GoodsReceiptLineInput(
            @NotNull UUID orderLineId,
            @NotNull @DecimalMin("0") BigDecimal acceptedQty,
            @DecimalMin("0") BigDecimal rejectedQty,
            @Pattern(regexp = "damaged|expired|wrong_item|poor_quality|other") String rejectReason,
            @Size(max = 80) String lotCode,
            LocalDate expiresOn,
            UUID binId) {
    }

    public record ConfirmReceiptRequest(
            @Size(max = 500) String note,
            @Size(max = 500) String noPhotoReason) {
    }

    public record RejectReceiptRequest(@NotBlank @Size(max = 500) String note) {
    }

    public record GoodsReceiptDto(
            UUID id,
            UUID orderId,
            String orderCode,
            String supplierName,
            LocalDate deliveredOn,
            String deliveryNoteNo,
            String notes,
            String status,
            UUID recordedBy,
            UUID decidedBy,
            Instant decidedAt,
            String decisionNote,
            String noPhotoReason,
            List<GoodsReceiptLineDto> lines,
            List<String> flags,
            int photoCount,
            List<UUID> photoIds,
            boolean samePerson) {
    }

    public record GoodsReceiptLineDto(
            UUID orderLineId,
            UUID itemId,
            String itemName,
            String uomCode,
            BigDecimal orderedQty,
            BigDecimal previouslyAcceptedQty,
            BigDecimal acceptedQty,
            BigDecimal rejectedQty,
            String rejectReason,
            String lotCode,
            LocalDate expiresOn,
            UUID binId) {
    }
}
