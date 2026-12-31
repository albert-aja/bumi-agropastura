package com.bumi.agropastura.inventory;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class StockCountDtos {

    private StockCountDtos() {
    }

    /** What to count, without the book quantity: the counter must not see it. */
    public record CountSheetLineDto(UUID binId, String binCode, UUID lotId, String lotCode, UUID itemId,
                                    String itemName, String uomCode, LocalDate expiresOn) {
    }

    public record StockCountRequest(
            @NotNull UUID id,
            @NotNull UUID binId,
            @NotNull Instant countedAt,
            @Size(max = 1000) String notes,
            @NotEmpty @Valid List<StockCountLineInput> lines) {
    }

    public record StockCountLineInput(
            UUID lotId,
            @NotNull UUID itemId,
            @Size(max = 80) String foundLotCode,
            @NotNull @DecimalMin("0") BigDecimal countedQty) {
    }

    public record PostLineDecision(
            @NotNull UUID lineId,
            boolean apply,
            @Size(max = 300) String reason,
            @Pattern(regexp = "before_count|after_count") String movementTiming) {
    }

    public record PostCountRequest(@NotNull @Valid List<PostLineDecision> lines, @Size(max = 500) String note) {
    }

    public record RejectCountRequest(@Size(max = 500) String note) {
    }

    /** A lot with stock that nobody counted has a null {@code id} and {@code countedQty}. */
    public record StockCountLineDto(
            UUID id,
            UUID itemId,
            String itemName,
            String uomCode,
            UUID lotId,
            String lotCode,
            BigDecimal countedQty,
            BigDecimal bookAtCount,
            BigDecimal bookNow,
            BigDecimal correctionQty,
            BigDecimal unitCostIdr,
            List<String> flags) {
        StockCountLineDto withoutCost() {
            return new StockCountLineDto(id, itemId, itemName, uomCode, lotId, lotCode, countedQty, bookAtCount,
                    bookNow, correctionQty, null, flags);
        }
    }

    public record StockCountDto(
            UUID id,
            UUID binId,
            String binCode,
            Instant countedAt,
            String notes,
            String status,
            UUID recordedBy,
            UUID decidedBy,
            String decisionNote,
            boolean samePerson,
            List<StockCountLineDto> lines) {
        StockCountDto withoutCost() {
            return new StockCountDto(id, binId, binCode, countedAt, notes, status, recordedBy, decidedBy,
                    decisionNote, samePerson, lines.stream().map(StockCountLineDto::withoutCost).toList());
        }
    }
}
