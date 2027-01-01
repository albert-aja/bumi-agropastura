package com.bumi.agropastura.procurement;

import com.bumi.agropastura.procurement.ProcurementDtos.ScorecardDto;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Four separate measures per supplier. There is no combined score: any weighting would be invented. */
@Service
@RequiredArgsConstructor
public class SupplierScorecardService {

    private static final int ENOUGH_ORDERS = 3;

    private final JdbcTemplate jdbc;

    public record FillLine(BigDecimal ordered, BigDecimal accepted) {
    }

    /** One order with its confirmed deliveries; dates are null when there is none. */
    public record OrderFacts(String status, LocalDate orderDate, LocalDate expectedDate, LocalDate firstDelivery,
                             LocalDate lastDelivery, List<FillLine> lines, int deliveryLines, int rejectedLines) {
    }

    public static ScorecardDto score(UUID supplierId, String name, List<OrderFacts> orders, LocalDate today) {
        int finished = 0;
        int onTime = 0;
        int onTimeSample = 0;
        int overdue = 0;
        int deliveryLines = 0;
        int rejectedLines = 0;
        int fillLines = 0;
        BigDecimal fill = BigDecimal.ZERO;
        List<Long> lead = new ArrayList<>();
        for (OrderFacts order : orders) {
            if (order.status().equals("cancelled") || order.status().equals("draft")) continue;
            boolean done = order.status().equals("fulfilled");
            LocalDate expected = order.expectedDate();
            deliveryLines += order.deliveryLines();
            rejectedLines += order.rejectedLines();
            if (order.firstDelivery() != null) {
                lead.add(ChronoUnit.DAYS.between(order.orderDate(), order.firstDelivery()));
            }
            if (done) {
                finished++;
                for (FillLine line : order.lines()) {
                    fill = fill.add(line.accepted().divide(line.ordered(), 6, RoundingMode.HALF_UP).min(BigDecimal.ONE));
                    fillLines++;
                }
                if (expected != null && order.lastDelivery() != null) {
                    onTimeSample++;
                    if (!order.lastDelivery().isAfter(expected)) onTime++;
                }
            } else if (expected != null && expected.isBefore(today)) {
                overdue++;
                onTimeSample++;
            }
        }
        return new ScorecardDto(supplierId, name, finished, median(lead), percent(onTime, onTimeSample), onTimeSample,
                fillLines == 0 ? null
                        : fill.multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(fillLines), 1, RoundingMode.HALF_UP),
                percent(rejectedLines, deliveryLines), overdue, finished >= ENOUGH_ORDERS);
    }

    private static BigDecimal percent(int part, int whole) {
        return whole == 0 ? null
                : BigDecimal.valueOf(part * 100L).divide(BigDecimal.valueOf(whole), 1, RoundingMode.HALF_UP);
    }

    private static Integer median(List<Long> values) {
        if (values.isEmpty()) return null;
        List<Long> sorted = values.stream().sorted().toList();
        int middle = sorted.size() / 2;
        double median = sorted.size() % 2 == 1 ? sorted.get(middle)
                : (sorted.get(middle - 1) + sorted.get(middle)) / 2.0;
        return (int) Math.round(median);
    }

    private record Row(UUID supplierId, UUID orderId, String status, LocalDate orderDate, LocalDate expected,
                       LocalDate first, LocalDate last, BigDecimal ordered, BigDecimal accepted, int deliveryLines,
                       int rejectedLines) {
    }

    public List<ScorecardDto> scorecards(UUID farmId, int months) {
        int period = Math.max(3, Math.min(24, months));
        LocalDate today = jdbc.queryForObject("select (now() at time zone timezone)::date from farms where id = ?",
                LocalDate.class, farmId);

        Map<UUID, String> suppliers = new LinkedHashMap<>();
        jdbc.query("select id, name from com_counterparties where farm_id = ? and party_kind in ('supplier', 'both')"
                        + " order by name", rs -> {
            suppliers.put(rs.getObject("id", UUID.class), rs.getString("name"));
        }, farmId);

        List<Row> rows = jdbc.query("select o.counterparty_id, o.id order_id, o.status, o.order_date,"
                        + " o.expected_date, d.first_on, d.last_on, l.quantity, coalesce(d.accepted, 0) accepted,"
                        + " coalesce(d.lines, 0) lines, coalesce(d.rejected, 0) rejected"
                        + " from com_orders o join com_order_lines l on l.order_id = o.id"
                        + " left join lateral (select min(r.delivered_on) first_on, max(r.delivered_on) last_on,"
                        + "   sum(rl.accepted_qty) accepted, count(*) lines,"
                        + "   count(*) filter (where rl.rejected_qty > 0) rejected"
                        + "   from prc_goods_receipt_lines rl join prc_goods_receipts r on r.id = rl.receipt_id"
                        + "   where rl.order_line_id = l.id and r.status = 'confirmed') d on true"
                        + " where o.farm_id = ? and o.order_date >= ? and " + StockOrderService.IS_STOCK_ORDER,
                (rs, n) -> new Row(rs.getObject("counterparty_id", UUID.class), rs.getObject("order_id", UUID.class),
                        rs.getString("status"), rs.getDate("order_date").toLocalDate(),
                        date(rs.getDate("expected_date")), date(rs.getDate("first_on")), date(rs.getDate("last_on")),
                        rs.getBigDecimal("quantity"), rs.getBigDecimal("accepted"), rs.getInt("lines"),
                        rs.getInt("rejected")),
                farmId, Date.valueOf(today.minusMonths(period)));

        Map<UUID, Map<UUID, OrderFacts>> bySupplier = new LinkedHashMap<>();
        for (Row row : rows) {
            bySupplier.computeIfAbsent(row.supplierId(), k -> new LinkedHashMap<>()).merge(row.orderId(),
                    new OrderFacts(row.status(), row.orderDate(), row.expected(), row.first(), row.last(),
                            List.of(new FillLine(row.ordered(), row.accepted())), row.deliveryLines(),
                            row.rejectedLines()),
                    SupplierScorecardService::combine);
        }
        return suppliers.entrySet().stream()
                .map(s -> score(s.getKey(), s.getValue(),
                        List.copyOf(bySupplier.getOrDefault(s.getKey(), Map.of()).values()), today))
                .sorted(Comparator.comparing(ScorecardDto::supplierName))
                .toList();
    }

    private static OrderFacts combine(OrderFacts a, OrderFacts b) {
        List<FillLine> lines = new ArrayList<>(a.lines());
        lines.addAll(b.lines());
        return new OrderFacts(a.status(), a.orderDate(), a.expectedDate(),
                pick(a.firstDelivery(), b.firstDelivery(), true), pick(a.lastDelivery(), b.lastDelivery(), false),
                lines, a.deliveryLines() + b.deliveryLines(), a.rejectedLines() + b.rejectedLines());
    }

    private static LocalDate pick(LocalDate a, LocalDate b, boolean earliest) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isBefore(b) == earliest ? a : b;
    }

    private static LocalDate date(Date value) {
        return value == null ? null : value.toLocalDate();
    }
}
