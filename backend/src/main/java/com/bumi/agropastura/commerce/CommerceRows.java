package com.bumi.agropastura.commerce;

import com.bumi.agropastura.commerce.CommerceDtos.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
/** Row mappers and {@code require…} checks shared by the commerce services. */
@Component
@RequiredArgsConstructor
class CommerceRows {

    private final JdbcTemplate jdbc;

    void requireExists(UUID farmId, String table, UUID id, String msg) {
        Integer c = jdbc.queryForObject("select count(*) from " + table + " where farm_id = ? and id = ?",
                Integer.class, farmId, id);
        if (c == null || c == 0) throw new IllegalArgumentException(msg);
    }

    void requireCounterparty(UUID farmId, UUID id) {
        requireExists(farmId, "com_counterparties", id, "counterparty not found");
    }

    void requireContract(UUID farmId, UUID id) {
        requireExists(farmId, "com_contracts", id, "contract not found");
    }

    void requireQuote(UUID farmId, UUID id) {
        requireExists(farmId, "com_quotes", id, "quote not found");
    }

    void requireOrder(UUID farmId, UUID id) {
        requireExists(farmId, "com_orders", id, "order not found");
    }

    CounterpartyDto mapCounterparty(ResultSet rs, int row) throws SQLException {
        return new CounterpartyDto(
                rs.getObject("id", UUID.class), rs.getObject("farm_id", UUID.class),
                rs.getString("code"), rs.getString("name"), rs.getString("party_kind"),
                rs.getString("tax_id"), rs.getString("contact_name"), rs.getString("phone"),
                rs.getString("email"), rs.getString("address"),
                (Integer) rs.getObject("payment_terms_days"), rs.getBoolean("active"),
                rs.getString("notes"), toInstant(rs.getTimestamp("created_at")));
    }

    ContractDto mapContract(ResultSet rs, int row) throws SQLException {
        return new ContractDto(
                rs.getObject("id", UUID.class), rs.getObject("farm_id", UUID.class),
                rs.getString("contract_code"), rs.getString("direction"),
                rs.getObject("counterparty_id", UUID.class), rs.getString("counterparty_name"),
                rs.getString("product_code"), rs.getString("uom_code"),
                rs.getBigDecimal("unit_price_idr"), rs.getBigDecimal("min_qty"), rs.getBigDecimal("max_qty"),
                rs.getDate("valid_from").toLocalDate(), toLocalDate(rs.getDate("valid_to")),
                rs.getString("status"), rs.getString("notes"), toInstant(rs.getTimestamp("created_at")));
    }

    QuoteDto mapQuote(ResultSet rs, int row) throws SQLException {
        return new QuoteDto(
                rs.getObject("id", UUID.class), rs.getObject("farm_id", UUID.class),
                rs.getString("quote_code"), rs.getString("direction"),
                rs.getObject("counterparty_id", UUID.class), rs.getString("counterparty_name"),
                rs.getObject("contract_id", UUID.class), rs.getString("product_code"),
                rs.getBigDecimal("quantity"), rs.getString("uom_code"),
                rs.getBigDecimal("unit_price_idr"), rs.getBigDecimal("total_amount_idr"),
                toLocalDate(rs.getDate("valid_until")), rs.getString("status"),
                rs.getString("notes"), toInstant(rs.getTimestamp("created_at")),
                null, null);
    }

    WeighbridgeTicketDto mapWeighbridgeTicket(ResultSet rs, int row) throws SQLException {
        BigDecimal net = rs.getBigDecimal("net_kg");
        BigDecimal ded = rs.getBigDecimal("deduction_kg");
        BigDecimal payable = net.subtract(ded).setScale(3, RoundingMode.HALF_UP);
        return new WeighbridgeTicketDto(
                rs.getObject("id", UUID.class), rs.getObject("farm_id", UUID.class),
                rs.getString("ticket_no"), rs.getObject("order_id", UUID.class), rs.getString("order_code"),
                rs.getObject("truck_load_id", UUID.class), rs.getObject("mill_ticket_id", UUID.class),
                rs.getString("vehicle_plate"), rs.getString("driver_name"),
                rs.getBigDecimal("gross_kg"), rs.getBigDecimal("tare_kg"), net, ded, payable,
                toInstant(rs.getTimestamp("weighed_at")), rs.getObject("corrects_id", UUID.class),
                rs.getBoolean("voided"), rs.getString("notes"), toInstant(rs.getTimestamp("created_at")));
    }

    LotDispatchDto mapDispatch(ResultSet rs, int row) throws SQLException {
        return new LotDispatchDto(
                rs.getObject("id", UUID.class), rs.getObject("farm_id", UUID.class),
                rs.getString("dispatch_code"), rs.getObject("order_id", UUID.class), rs.getString("order_code"),
                rs.getObject("trace_lot_id", UUID.class), rs.getString("lot_code"),
                rs.getObject("weighbridge_ticket_id", UUID.class), rs.getString("ticket_no"),
                rs.getBigDecimal("quantity"), rs.getString("uom_code"), rs.getBigDecimal("weight_kg"),
                rs.getDate("dispatched_on").toLocalDate(), rs.getString("notes"),
                toInstant(rs.getTimestamp("created_at")));
    }

    InvoiceDto mapInvoice(ResultSet rs, int row) throws SQLException {
        return new InvoiceDto(
                rs.getObject("id", UUID.class), rs.getObject("farm_id", UUID.class),
                rs.getString("invoice_no"), rs.getString("direction"),
                rs.getObject("counterparty_id", UUID.class), rs.getString("counterparty_name"),
                rs.getObject("order_id", UUID.class), rs.getString("order_code"),
                rs.getDate("issued_on").toLocalDate(), toLocalDate(rs.getDate("due_on")),
                rs.getBigDecimal("subtotal_idr"), rs.getBigDecimal("tax_idr"), rs.getBigDecimal("total_idr"),
                rs.getString("currency"), rs.getString("status"), rs.getBoolean("exported"),
                rs.getString("notes"), toInstant(rs.getTimestamp("created_at")));
    }

    ExportBatchItemDto mapExportItem(ResultSet rs) throws SQLException {
        return new ExportBatchItemDto(
                rs.getObject("id", UUID.class), rs.getObject("batch_id", UUID.class),
                rs.getObject("invoice_id", UUID.class), rs.getString("invoice_no"),
                rs.getString("direction"), rs.getString("counterparty_code"),
                rs.getString("counterparty_name"), rs.getDate("issued_on").toLocalDate(),
                toLocalDate(rs.getDate("due_on")), rs.getBigDecimal("subtotal_idr"),
                rs.getBigDecimal("tax_idr"), rs.getBigDecimal("total_idr"), rs.getString("currency"));
    }

    static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    static LocalDate toLocalDate(Date d) {
        return d == null ? null : d.toLocalDate();
    }

    static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
