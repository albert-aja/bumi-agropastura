package com.bumi.agropastura.commerce;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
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

/** H5 commerce DTOs (Slices 14-16). Commercial records and CSV export only; NO banking or payment processing. */
public final class CommerceDtos {

    private CommerceDtos() {}

    public record CommerceSummaryDto(
            int counterpartyCount,
            int activeContractCount,
            int pendingOrderCount,
            int weighbridgeTicketCount,
            int dispatchCount,
            int issuedInvoiceCount,
            int unexportedInvoiceCount,
            BigDecimal invoicedTotalIdr,
            BigDecimal exportedTotalIdr,
            boolean pricesMasked
    ) {}

    public record CounterpartyDto(
            UUID id,
            UUID farmId,
            String code,
            String name,
            String partyKind,
            String taxId,
            String contactName,
            String phone,
            String email,
            String address,
            Integer paymentTermsDays,
            boolean active,
            String notes,
            Instant createdAt
    ) {}

    public record CounterpartyCreateRequest(
            @NotBlank @Size(max = 40) String code,
            @NotBlank @Size(max = 160) String name,
            @NotBlank @Pattern(regexp = "customer|supplier|both|partner") String partyKind,
            @Size(max = 60) String taxId,
            @Size(max = 120) String contactName,
            @Size(max = 40) String phone,
            @Size(max = 160) String email,
            @Size(max = 500) String address,
            @Min(0) Integer paymentTermsDays,
            @Size(max = 1000) String notes
    ) {}

    public record CounterpartyUpdateRequest(
            @Size(max = 160) String name,
            @Pattern(regexp = "customer|supplier|both|partner") String partyKind,
            @Size(max = 60) String taxId,
            @Size(max = 120) String contactName,
            @Size(max = 40) String phone,
            @Size(max = 160) String email,
            @Size(max = 500) String address,
            @Min(0) Integer paymentTermsDays,
            Boolean active,
            @Size(max = 1000) String notes
    ) {}

    public record ContractDto(
            UUID id,
            UUID farmId,
            String contractCode,
            String direction,
            UUID counterpartyId,
            String counterpartyName,
            String productCode,
            String uomCode,
            BigDecimal unitPriceIdr,
            BigDecimal minQty,
            BigDecimal maxQty,
            LocalDate validFrom,
            LocalDate validTo,
            String status,
            String notes,
            Instant createdAt
    ) {}

    public record ContractCreateRequest(
            @NotBlank @Size(max = 40) String contractCode,
            @NotBlank @Pattern(regexp = "sale|purchase") String direction,
            @NotNull UUID counterpartyId,
            @NotBlank @Size(max = 80) String productCode,
            @NotBlank @Size(max = 20) String uomCode,
            @DecimalMin("0") BigDecimal unitPriceIdr,
            @DecimalMin("0") BigDecimal minQty,
            @DecimalMin("0") BigDecimal maxQty,
            @NotNull LocalDate validFrom,
            LocalDate validTo,
            @Size(max = 1000) String notes
    ) {}

    public record StatusUpdateRequest(
            @NotBlank @Size(max = 32) String status
    ) {}

    public record QuoteDto(
            UUID id,
            UUID farmId,
            String quoteCode,
            String direction,
            UUID counterpartyId,
            String counterpartyName,
            UUID contractId,
            String productCode,
            BigDecimal quantity,
            String uomCode,
            BigDecimal unitPriceIdr,
            BigDecimal totalAmountIdr,
            LocalDate validUntil,
            String status,
            String notes,
            Instant createdAt,
            String warning,
            BigDecimal breakevenPricePerKg
    ) {}

    public record QuoteCreateRequest(
            @NotBlank @Size(max = 40) String quoteCode,
            @NotBlank @Pattern(regexp = "sale|purchase") String direction,
            @NotNull UUID counterpartyId,
            UUID contractId,
            @NotBlank @Size(max = 80) String productCode,
            @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal quantity,
            @NotBlank @Size(max = 20) String uomCode,
            @DecimalMin("0") BigDecimal unitPriceIdr,
            LocalDate validUntil,
            @Size(max = 1000) String notes
    ) {}

    public record OrderLineDto(
            UUID id,
            int lineNo,
            String productCode,
            String grade,
            BigDecimal quantity,
            String uomCode,
            BigDecimal unitPriceIdr,
            BigDecimal lineTotalIdr
    ) {}

    public record OrderLineInput(
            @NotBlank @Size(max = 80) String productCode,
            @Size(max = 40) String grade,
            @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal quantity,
            @NotBlank @Size(max = 20) String uomCode,
            @DecimalMin("0") BigDecimal unitPriceIdr
    ) {}

    public record OrderDto(
            UUID id,
            UUID farmId,
            String orderCode,
            String direction,
            UUID counterpartyId,
            String counterpartyName,
            UUID contractId,
            UUID quoteId,
            LocalDate orderDate,
            LocalDate expectedDate,
            String status,
            String notes,
            List<OrderLineDto> lines,
            Instant createdAt
    ) {}

    public record OrderCreateRequest(
            @NotBlank @Size(max = 40) String orderCode,
            @NotBlank @Pattern(regexp = "sale|purchase") String direction,
            @NotNull UUID counterpartyId,
            UUID contractId,
            UUID quoteId,
            @NotNull LocalDate orderDate,
            LocalDate expectedDate,
            @Size(max = 1000) String notes,
            @NotEmpty @Valid List<OrderLineInput> lines
    ) {}

    public record WeighbridgeTicketDto(
            UUID id,
            UUID farmId,
            String ticketNo,
            UUID orderId,
            String orderCode,
            UUID truckLoadId,
            UUID millTicketId,
            String vehiclePlate,
            String driverName,
            BigDecimal grossKg,
            BigDecimal tareKg,
            BigDecimal netKg,
            BigDecimal deductionKg,
            BigDecimal payableKg,
            Instant weighedAt,
            UUID correctsId,
            boolean voided,
            String notes,
            Instant createdAt
    ) {}

    public record WeighbridgeTicketCreateRequest(
            @NotBlank @Size(max = 60) String ticketNo,
            UUID orderId,
            UUID truckLoadId,
            UUID millTicketId,
            @NotBlank @Size(max = 32) String vehiclePlate,
            @Size(max = 120) String driverName,
            @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal grossKg,
            @NotNull @DecimalMin("0") BigDecimal tareKg,
            @DecimalMin("0") BigDecimal deductionKg,
            @NotNull Instant weighedAt,
            UUID correctsId,
            @Size(max = 1000) String notes
    ) {}

    public record LotDispatchDto(
            UUID id,
            UUID farmId,
            String dispatchCode,
            UUID orderId,
            String orderCode,
            UUID traceLotId,
            String lotCode,
            UUID weighbridgeTicketId,
            String ticketNo,
            BigDecimal quantity,
            String uomCode,
            BigDecimal weightKg,
            LocalDate dispatchedOn,
            String notes,
            Instant createdAt
    ) {}

    public record LotDispatchCreateRequest(
            @NotBlank @Size(max = 40) String dispatchCode,
            @NotNull UUID orderId,
            @NotNull UUID traceLotId,
            UUID weighbridgeTicketId,
            @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal quantity,
            @NotBlank @Size(max = 20) String uomCode,
            @DecimalMin("0") BigDecimal weightKg,
            @NotNull LocalDate dispatchedOn,
            @Size(max = 1000) String notes
    ) {}

    public record InvoiceDto(
            UUID id,
            UUID farmId,
            String invoiceNo,
            String direction,
            UUID counterpartyId,
            String counterpartyName,
            UUID orderId,
            String orderCode,
            LocalDate issuedOn,
            LocalDate dueOn,
            BigDecimal subtotalIdr,
            BigDecimal taxIdr,
            BigDecimal totalIdr,
            String currency,
            String status,
            boolean exported,
            String notes,
            Instant createdAt
    ) {}

    public record InvoiceCreateRequest(
            @NotBlank @Size(max = 60) String invoiceNo,
            @NotBlank @Pattern(regexp = "sale|purchase") String direction,
            @NotNull UUID counterpartyId,
            UUID orderId,
            @NotNull LocalDate issuedOn,
            LocalDate dueOn,
            @DecimalMin("0") BigDecimal subtotalIdr,
            @DecimalMin("0") BigDecimal taxIdr,
            @Size(max = 1000) String notes
    ) {}

    public record ExportBatchItemDto(
            UUID id,
            UUID batchId,
            UUID invoiceId,
            String invoiceNo,
            String direction,
            String counterpartyCode,
            String counterpartyName,
            LocalDate issuedOn,
            LocalDate dueOn,
            BigDecimal subtotalIdr,
            BigDecimal taxIdr,
            BigDecimal totalIdr,
            String currency
    ) {}

    public record ExportBatchDto(
            UUID id,
            UUID farmId,
            String batchCode,
            String targetSystem,
            LocalDate fromDate,
            LocalDate toDate,
            int invoiceCount,
            BigDecimal totalAmountIdr,
            Instant exportedAt,
            List<ExportBatchItemDto> items,
            LocalDate laborFrom,
            LocalDate laborTo,
            int laborWorkerCount,
            int laborUnpricedCount,
            BigDecimal laborPricedIdr,
            BigDecimal laborTotalIdr,
            UUID approvedBy,
            Instant approvedAt,
            List<LaborItemDto> laborItems
    ) {
        /** For a manager who may not see crew pay: the batch without its labor amounts and lines. */
        public ExportBatchDto withoutCrewPay() {
            return new ExportBatchDto(id, farmId, batchCode, targetSystem, fromDate, toDate, invoiceCount, totalAmountIdr, exportedAt, items, laborFrom, laborTo, laborWorkerCount, laborUnpricedCount, null, null, approvedBy, approvedAt, List.of());
        }
    }

    /** Gross pay of one worker from one kind of record; {@code amountIdr} is null when it cannot be worked out. */
    public record LaborItemDto(
            UUID id,
            UUID batchId,
            UUID workerId,
            String workerCode,
            String workerName,
            String workerKind,
            String contractorCompany,
            String crewCode,
            String sourceType,
            int entryCount,
            Integer daysPresent,
            Integer halfDays,
            BigDecimal totalHours,
            BigDecimal amountIdr,
            List<String> missingReasons
    ) {}

    public record ExportBatchCreateRequest(
            @NotBlank @Size(max = 40) String batchCode,
            LocalDate fromDate,
            LocalDate toDate,
            List<UUID> invoiceIds,
            Boolean includeInvoices,
            LocalDate laborFrom,
            LocalDate laborTo,
            Boolean laborApproved
    ) {
        public boolean wantsLabor() {
            return laborFrom != null || laborTo != null;
        }
    }
}
