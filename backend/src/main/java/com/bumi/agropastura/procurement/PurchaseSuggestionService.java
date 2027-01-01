package com.bumi.agropastura.procurement;

import com.bumi.agropastura.inventory.InventoryDtos.ItemDto;
import com.bumi.agropastura.inventory.InventoryDtos.StockDto;
import com.bumi.agropastura.inventory.InventoryService;
import com.bumi.agropastura.inventory.MrpForecastDtos.MrpDemandLineDto;
import com.bumi.agropastura.inventory.MrpForecastService;
import com.bumi.agropastura.procurement.ProcurementDtos.SuggestionDto;
import com.bumi.agropastura.procurement.ProcurementDtos.SuggestionsDto;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What to buy, computed on read from low stock and the forecast. Nothing is stored or sent. */
@Service
@RequiredArgsConstructor
public class PurchaseSuggestionService {

    private static final int HORIZON_DAYS = 90;

    private final JdbcTemplate jdbc;
    private final InventoryService inventory;
    private final MrpForecastService forecast;
    private final SupplierScorecardService scorecards;

    /**
     * One item's facts. {@code threshold} is null when no reorder level is set, and {@code leadDays}
     * when the supplier last used has too little history.
     */
    public record ItemFacts(UUID itemId, String name, String uomCode, BigDecimal threshold, BigDecimal available,
                            BigDecimal incoming, Integer leadDays) {
    }

    /**
     * Each forecast line subtracts the whole stock by itself, so demand is added up first and
     * stock is subtracted once.
     */
    public static List<SuggestionDto> suggest(List<ItemFacts> items, List<MrpDemandLineDto> lines) {
        Map<UUID, List<MrpDemandLineDto>> byItem = new HashMap<>();
        for (MrpDemandLineDto line : lines) {
            if (line.itemId() != null && line.projectedDemandQty() != null) {
                byItem.computeIfAbsent(line.itemId(), k -> new ArrayList<>()).add(line);
            }
        }
        List<SuggestionDto> out = new ArrayList<>();
        for (ItemFacts item : items) {
            BigDecimal lowGap = item.threshold() == null ? null : item.threshold().subtract(item.available());
            BigDecimal demand = null;
            BigDecimal forecastStock = null;
            LocalDate neededBy = null;
            boolean placeholder = false;
            for (MrpDemandLineDto line : byItem.getOrDefault(item.itemId(), List.of())) {
                if (!item.uomCode().equalsIgnoreCase(line.unit())) continue;
                demand = demand == null ? line.projectedDemandQty() : demand.add(line.projectedDemandQty());
                if (forecastStock == null) forecastStock = line.availableStockQty();
                if (line.earliestNeedDate() != null
                        && (neededBy == null || line.earliestNeedDate().isBefore(neededBy))) {
                    neededBy = line.earliestNeedDate();
                }
                placeholder |= line.isPlaceholder();
            }
            BigDecimal forecastGap = demand == null ? null
                    : demand.subtract(forecastStock == null ? item.available() : forecastStock);

            List<String> reasons = new ArrayList<>();
            BigDecimal gap = BigDecimal.ZERO;
            if (lowGap != null && lowGap.signum() > 0) {
                reasons.add("LOW_STOCK");
                gap = lowGap;
            }
            if (forecastGap != null && forecastGap.signum() > 0) {
                reasons.add("FORECAST");
                gap = gap.max(forecastGap);
            }
            BigDecimal suggested = gap.subtract(item.incoming());
            if (suggested.signum() <= 0) continue;
            out.add(new SuggestionDto(item.itemId(), item.name(), item.uomCode(), suggested,
                    positive(lowGap), positive(forecastGap), item.incoming(), neededBy,
                    neededBy == null || item.leadDays() == null ? null : neededBy.minusDays(item.leadDays()),
                    List.copyOf(reasons), placeholder));
        }
        out.sort(Comparator.comparing(SuggestionDto::itemName));
        return out;
    }

    private static BigDecimal positive(BigDecimal value) {
        return value == null || value.signum() <= 0 ? null : value;
    }

    public SuggestionsDto suggestions(UUID farmId, UUID orgId) {
        List<MrpDemandLineDto> lines = forecast.forecast(farmId, orgId, HORIZON_DAYS, false).lines();
        Map<UUID, StockDto> stock = new HashMap<>();
        for (StockDto s : inventory.stock(farmId, orgId)) stock.put(s.itemId(), s);
        Map<UUID, BigDecimal> incoming = incoming(farmId);

        Map<UUID, Integer> leadDays = leadDays(farmId);

        List<ItemFacts> facts = new ArrayList<>();
        for (ItemDto item : inventory.items(orgId, farmId)) {
            StockDto s = stock.get(item.id());
            facts.add(new ItemFacts(item.id(), item.name(), item.uomCode(), item.reorderThreshold(),
                    s == null ? BigDecimal.ZERO : s.available(), incoming.getOrDefault(item.id(), BigDecimal.ZERO),
                    leadDays.get(item.id())));
        }
        int unlinked = (int) lines.stream().filter(l -> l.itemId() == null).count();
        return new SuggestionsDto(suggest(facts, lines), unlinked);
    }

    /** Median lead time of the supplier last ordered from, per item. */
    private Map<UUID, Integer> leadDays(UUID farmId) {
        Map<UUID, Integer> bySupplier = new HashMap<>();
        scorecards.scorecards(farmId, 24).forEach(s -> {
            if (s.enoughData() && s.medianLeadDays() != null) bySupplier.put(s.supplierId(), s.medianLeadDays());
        });
        Map<UUID, Integer> out = new HashMap<>();
        jdbc.query("select distinct on (l.inv_item_id) l.inv_item_id, o.counterparty_id from com_order_lines l"
                + " join com_orders o on o.id = l.order_id where l.farm_id = ? and l.inv_item_id is not null"
                + " and o.direction = 'purchase' and o.status not in ('draft', 'cancelled')"
                + " order by l.inv_item_id, o.order_date desc, o.created_at desc", rs -> {
            Integer days = bySupplier.get(rs.getObject("counterparty_id", UUID.class));
            if (days != null) out.put(rs.getObject("inv_item_id", UUID.class), days);
        }, farmId);
        return out;
    }

    /** Still to arrive on confirmed orders, plus request lines that are not on a confirmed order yet. */
    private Map<UUID, BigDecimal> incoming(UUID farmId) {
        Map<UUID, BigDecimal> out = new HashMap<>();
        jdbc.query("select item_id, sum(qty) qty from ("
                + " select l.inv_item_id item_id, greatest(l.quantity - coalesce((select sum(rl.accepted_qty)"
                + "   from prc_goods_receipt_lines rl join prc_goods_receipts r on r.id = rl.receipt_id"
                + "  where rl.order_line_id = l.id and r.status = 'confirmed'), 0), 0) qty"
                + " from com_order_lines l join com_orders o on o.id = l.order_id"
                + " where l.farm_id = ? and l.inv_item_id is not null and o.direction = 'purchase'"
                + "   and o.status in ('confirmed', 'partial')"
                + " union all"
                + " select q.inv_item_id, q.quantity from prc_purchase_request_lines q"
                + " join prc_purchase_requests p on p.id = q.request_id"
                + " where q.farm_id = ? and p.status in ('draft', 'submitted', 'approved')"
                + "   and not exists (select 1 from com_order_lines ol join com_orders o2 on o2.id = ol.order_id"
                + "      where ol.purchase_request_line_id = q.id and o2.status in ('confirmed', 'partial', 'fulfilled'))"
                + ") t group by item_id", rs -> {
            out.put(rs.getObject("item_id", UUID.class), rs.getBigDecimal("qty"));
        }, farmId, farmId);
        return out;
    }
}
