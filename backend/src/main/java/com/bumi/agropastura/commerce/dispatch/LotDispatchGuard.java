package com.bumi.agropastura.commerce.dispatch;

import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/** The only checks a commercial lot passes before it leaves: an open sale order and no hold. */
@Component
@RequiredArgsConstructor
public class LotDispatchGuard {

    private final JdbcTemplate jdbc;

    public record DispatchableLot(UUID id, String lotCode, BigDecimal quantity, String uomCode) {}

    /** Reason code of the newest hold on any inventory lot linked to trace lot {@code l}, else null. */
    static final String INVENTORY_HOLD_SQL =
            "(select coalesce(h.reason_code, 'INVENTORY_HOLD')"
                    + " from inv_lot_trace_links lnk"
                    + " cross join lateral (select e.action, e.reason_code from inv_lot_hold_events e"
                    + "   where e.farm_id = lnk.farm_id and e.lot_id = lnk.inv_lot_id"
                    + "   order by e.created_at desc, e.id desc limit 1) h"
                    + " where lnk.farm_id = l.farm_id and lnk.trace_lot_id = l.id and h.action = 'hold' limit 1)";

    /** Orders ship while confirmed or partly delivered; the row stays locked until the transaction ends. */
    public void requireSaleOrder(UUID farmId, UUID orderId) {
        List<String> found = jdbc.query(
                "select direction || ':' || status from com_orders where farm_id = ? and id = ? for update",
                (rs, i) -> rs.getString(1), farmId, orderId);
        if (found.isEmpty()) throw new IllegalArgumentException("order not found");
        String state = found.get(0);
        if (!state.equals("sale:confirmed") && !state.equals("sale:partial")) {
            throw new ConflictException("ORDER_NOT_DISPATCHABLE",
                    "only a confirmed or partly delivered sales order can be dispatched (" + state + ")");
        }
    }

    public DispatchableLot requireDispatchable(UUID farmId, UUID lotId) {
        record Row(DispatchableLot lot, String status, String quarantineReason) {}
        List<Row> found = jdbc.query(
                "select id, lot_code, quantity, uom_code, status, quarantine_reason from trace_lots"
                        + " where farm_id = ? and id = ? for update",
                (rs, i) -> new Row(new DispatchableLot(rs.getObject("id", UUID.class), rs.getString("lot_code"),
                        rs.getBigDecimal("quantity"), rs.getString("uom_code")),
                        rs.getString("status"), rs.getString("quarantine_reason")), farmId, lotId);
        if (found.isEmpty()) throw new IllegalArgumentException("trace lot not found");
        Row row = found.get(0);
        if (!"active".equals(row.status())) {
            throw new ConflictException("LOT_HELD", "cannot dispatch lot " + row.lot().lotCode() + " in status: "
                    + row.status() + (row.quarantineReason() == null ? "" : " (" + row.quarantineReason() + ")"));
        }
        List<String> held = jdbc.query(
                "select " + INVENTORY_HOLD_SQL + " from trace_lots l where l.farm_id = ? and l.id = ?",
                (rs, i) -> rs.getString(1), farmId, lotId);
        if (!held.isEmpty() && held.get(0) != null) {
            throw new ConflictException("LOT_HELD", "cannot dispatch lot " + row.lot().lotCode()
                    + " linked to an inventory lot on hold (" + held.get(0) + ")");
        }
        return row.lot();
    }

    public LocalDate farmToday(UUID farmId) {
        String zone = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        return LocalDate.now(ZoneId.of(zone));
    }
}
