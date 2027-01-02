package com.bumi.agropastura.commerce.dispatch;

import com.bumi.agropastura.dto.FieldOpsDtos.AttachmentRefDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Wire DTOs of the dispatch documents. No field carries money. */
public final class DispatchDtos {

    private DispatchDtos() {}

    public record DispatchableLotDto(
            UUID id, String lotCode, BigDecimal quantity, String uomCode, String grade,
            BigDecimal weightKg, String originLabel, String heldReason) {}

    public record TripHeadsDto(UUID groupId, String groupCode, int heads) {}

    public record DispatchableTripDto(
            UUID id, String code, String purpose, String status, String vehiclePlate, String driver,
            List<TripHeadsDto> heads) {}

    public record LoadingSheetLineRequest(
            UUID traceLotId,
            UUID groupId,
            @Size(max = 40) String grade,
            @DecimalMin(value = "0", inclusive = false) BigDecimal quantity,
            @Size(max = 20) String uomCode,
            @Min(0) Integer packageCount,
            @Min(1) Integer headCount,
            @DecimalMin("0") BigDecimal weightKg) {}

    public record LoadingSheetRequest(
            @NotNull UUID id,
            @NotNull UUID orderId,
            UUID tripId,
            @Size(max = 32) String vehiclePlate,
            @Size(max = 120) String driverName,
            @Size(max = 60) String sealNumber,
            @Size(max = 1000) String notes,
            @NotEmpty @Valid List<LoadingSheetLineRequest> lines) {}

    public record LoadingSheetLineDto(
            UUID id, int lineNo, UUID traceLotId, String lotCode, UUID groupId, String groupCode, String grade,
            BigDecimal quantity, String uomCode, Integer packageCount, Integer headCount, BigDecimal weightKg,
            String originLabel) {}

    public record LoadingSheetDto(
            UUID id, UUID farmId, String sheetNo, UUID orderId, String orderCode, String buyerName, UUID tripId,
            String tripCode, String vehiclePlate, String driverName, String sealNumber, String status,
            UUID checkedBy, Instant checkedAt, String notes, UUID deliveryNoteId, UUID receiptId,
            List<LoadingSheetLineDto> lines, List<AttachmentRefDto> photos, Instant createdAt) {}

    public record DeliveryNoteRequest(
            @Size(max = 32) String vehiclePlate,
            @Size(max = 120) String driverName,
            @Size(max = 60) String sealNumber,
            UUID weighbridgeTicketId,
            @Size(max = 1000) String notes) {}

    public record DeliveryNoteDto(
            UUID id, UUID farmId, String noteNo, UUID sheetId, String sheetNo, UUID orderId, String orderCode,
            String buyerName, String buyerAddress, Instant dispatchedAt, String vehiclePlate, String driverName,
            String sealNumber, UUID weighbridgeTicketId, String ticketNo, BigDecimal grossKg, BigDecimal tareKg,
            BigDecimal netKg, UUID correctsId, String notes, boolean handedOver, List<LoadingSheetLineDto> lines,
            List<AttachmentRefDto> photos, Instant createdAt) {}
}
