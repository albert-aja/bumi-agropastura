package com.bumi.agropastura.harvest;

import com.bumi.agropastura.entity.CalcConfigVersion;
import com.bumi.agropastura.harvest.HarvestDtos.*;
import com.bumi.agropastura.platform.ConfigResolver;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.IdempotencyService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Oil palm harvest & mill delivery enhancements:
 * mill comparison analytics, advisory bank settlement matching (zero payment execution),
 * filtered CSV delivery export, stale bunch-weight / overdue harvest-round advisories,
 * and per-block peat water-table logs.
 */
@Service
@RequiredArgsConstructor
public class HarvestEnhancementService {

    private static final int MAX_DAYS = 92;
    public static final int DEFAULT_BUNCH_WEIGHT_STALE_DAYS = 90;
    public static final int DEFAULT_HARVEST_ROUND_OVERDUE_DAYS = 14;
    public static final BigDecimal DEFAULT_PEAT_DEPTH_ADVISORY_CM = new BigDecimal("40.0");

    private final JdbcTemplate jdbc;
    private final HarvestJobs jobs;
    private final ConfigResolver configs;
    private final IdempotencyService idempotency;

    // ------------------------------------------------------------------ 1. Mill Comparison

    public List<MillComparisonDto> millComparison(UUID farmId, LocalDate from, LocalDate to) {
        validateRange(from, to);
        Date sqlFrom = Date.valueOf(from);
        Date sqlTo = Date.valueOf(to);

        Map<UUID, MillAgg> agg = new LinkedHashMap<>();
        jdbc.query("""
                select m.id as mill_id, m.name as mill_name,
                       t.net_kg, t.deduction_kg,
                       p.price_per_kg, p.freight_deduction_idr,
                       p.withholding_tax_pct, p.withholding_tax_idr
                  from current_mill_tickets t
                  join mills m on m.id = t.mill_id and m.farm_id = t.farm_id
                  join current_truck_loads l on l.root_id = t.load_root_id and l.farm_id = t.farm_id
                  join farms f on f.id = l.farm_id
                  left join current_ticket_prices p on p.ticket_root_id = t.root_id and p.farm_id = t.farm_id
                 where t.farm_id = ?
                   and (l.loaded_at at time zone f.timezone)::date between ? and ?
                 order by m.name, t.created_at""",
                rs -> {
                    UUID millId = rs.getObject("mill_id", UUID.class);
                    String millName = rs.getString("mill_name");
                    MillAgg a = agg.computeIfAbsent(millId, k -> new MillAgg(millId, millName));
                    a.add(
                            rs.getBigDecimal("net_kg"),
                            rs.getBigDecimal("deduction_kg"),
                            rs.getBigDecimal("price_per_kg"),
                            rs.getBigDecimal("freight_deduction_idr"),
                            rs.getBigDecimal("withholding_tax_pct"),
                            rs.getBigDecimal("withholding_tax_idr"));
                }, farmId, sqlFrom, sqlTo);

        return agg.values().stream().map(MillAgg::toDto).toList();
    }

    private static final class MillAgg {
        final UUID millId;
        final String millName;
        int ticketCount;
        BigDecimal totalNetKg = BigDecimal.ZERO;
        BigDecimal knownCutNetKg = BigDecimal.ZERO;
        BigDecimal totalDeductionKg;
        BigDecimal totalFreightIdr;
        BigDecimal totalTaxIdr;
        BigDecimal totalGrossAmountIdr;
        BigDecimal totalExpectedNetIdr;
        BigDecimal pricedNetKg = BigDecimal.ZERO;

        MillAgg(UUID millId, String millName) {
            this.millId = millId;
            this.millName = millName;
        }

        void add(BigDecimal netKg, BigDecimal deductionKg, BigDecimal pricePerKg,
                 BigDecimal freightIdr, BigDecimal taxPct, BigDecimal taxIdr) {
            ticketCount++;
            if (netKg != null) {
                totalNetKg = totalNetKg.add(netKg);
            }
            if (netKg != null && deductionKg != null) {
                knownCutNetKg = knownCutNetKg.add(netKg);
                totalDeductionKg = addNullable(totalDeductionKg, deductionKg);
            }
            BigDecimal payable = DeliveryMath.payableKg(netKg, deductionKg);
            BigDecimal gross = DeliveryMath.amount(payable, pricePerKg);
            if (gross != null) {
                BigDecimal computedTax = DeliveryMath.withholdingTax(gross, taxIdr, taxPct);
                BigDecimal netPayout = DeliveryMath.netPayout(gross, freightIdr, computedTax);
                totalGrossAmountIdr = addNullable(totalGrossAmountIdr, gross);
                totalFreightIdr = addNullable(totalFreightIdr, freightIdr);
                totalTaxIdr = addNullable(totalTaxIdr, computedTax);
                totalExpectedNetIdr = addNullable(totalExpectedNetIdr, netPayout);
                if (netKg != null) pricedNetKg = pricedNetKg.add(netKg);
            }
        }

        MillComparisonDto toDto() {
            BigDecimal avgCutPct = (totalDeductionKg != null && knownCutNetKg.signum() > 0)
                    ? totalDeductionKg.multiply(BigDecimal.valueOf(100))
                        .divide(knownCutNetKg, 2, RoundingMode.HALF_UP)
                    : null;
            BigDecimal effectivePrice = DeliveryMath.effectivePricePerKg(totalExpectedNetIdr, pricedNetKg);
            return new MillComparisonDto(
                    millId, millName, ticketCount,
                    totalNetKg.setScale(3, RoundingMode.HALF_UP),
                    totalDeductionKg,
                    avgCutPct,
                    totalFreightIdr,
                    totalTaxIdr,
                    totalGrossAmountIdr,
                    totalExpectedNetIdr,
                    effectivePrice);
        }
    }

    // ------------------------------------------------------------------ 2. Bank Settlement Matching (Advisory)

    public List<SettlementMatchDto> settlements(UUID farmId) {
        return jdbc.query("""
                select s.id, s.farm_id, s.mill_ticket_id, t.ticket_no, m.name as mill_name,
                       s.bank_reference, s.settled_on, s.expected_net_idr, s.received_idr,
                       s.variance_idr, s.notes, s.recorded_by, s.created_at
                  from mill_settlement_matches s
                  join mill_tickets t on t.id = s.mill_ticket_id and t.farm_id = s.farm_id
                  join mills m on m.id = t.mill_id and m.farm_id = s.farm_id
                 where s.farm_id = ?
                 order by s.settled_on desc, s.created_at desc""",
                (rs, i) -> {
                    BigDecimal variance = rs.getBigDecimal("variance_idr");
                    return new SettlementMatchDto(
                            rs.getObject("id", UUID.class),
                            rs.getObject("farm_id", UUID.class),
                            rs.getObject("mill_ticket_id", UUID.class),
                            rs.getString("ticket_no"),
                            rs.getString("mill_name"),
                            rs.getString("bank_reference"),
                            rs.getObject("settled_on", LocalDate.class),
                            rs.getBigDecimal("expected_net_idr"),
                            rs.getBigDecimal("received_idr"),
                            variance,
                            DeliveryMath.settlementStatus(variance),
                            rs.getString("notes"),
                            rs.getObject("recorded_by", UUID.class),
                            rs.getTimestamp("created_at").toInstant().atOffset(ZoneOffset.UTC));
                }, farmId);
    }

    @Transactional
    public SettlementMatchDto recordSettlement(UUID farmId, SettlementMatchRequest r, UUID user,
                                               String idempotencyKey) {
        return idempotency.execute(farmId, user, "harvest.settlements.create", idempotencyKey, r, 201, () -> {
            record TicketPayout(UUID rootId, String ticketNo, String millName, BigDecimal netKg,
                                BigDecimal deductionKg, BigDecimal pricePerKg,
                                BigDecimal freightIdr, BigDecimal taxPct, BigDecimal taxIdr) {}

            TicketPayout tp = jdbc.query("""
                    select t.root_id, t.ticket_no, m.name as mill_name, t.net_kg, t.deduction_kg,
                           p.price_per_kg, p.freight_deduction_idr,
                           p.withholding_tax_pct, p.withholding_tax_idr
                      from current_mill_tickets t
                      join mills m on m.id = t.mill_id and m.farm_id = t.farm_id
                      left join current_ticket_prices p on p.ticket_root_id = t.root_id and p.farm_id = t.farm_id
                     where t.farm_id = ? and t.id = ?""",
                    (rs, i) -> new TicketPayout(
                            rs.getObject("root_id", UUID.class),
                            rs.getString("ticket_no"),
                            rs.getString("mill_name"),
                            rs.getBigDecimal("net_kg"),
                            rs.getBigDecimal("deduction_kg"),
                            rs.getBigDecimal("price_per_kg"),
                            rs.getBigDecimal("freight_deduction_idr"),
                            rs.getBigDecimal("withholding_tax_pct"),
                            rs.getBigDecimal("withholding_tax_idr")),
                    farmId, r.millTicketId()).stream().findFirst()
                    .orElseThrow(() -> new AccessDeniedException("access denied"));

            BigDecimal payable = DeliveryMath.payableKg(tp.netKg(), tp.deductionKg());
            BigDecimal gross = DeliveryMath.amount(payable, tp.pricePerKg());
            if (gross == null) {
                throw new ConflictException("cannot reconcile settlement before ticket deduction and price are recorded");
            }
            BigDecimal computedTax = DeliveryMath.withholdingTax(gross, tp.taxIdr(), tp.taxPct());
            BigDecimal expectedNet = DeliveryMath.netPayout(gross, tp.freightIdr(), computedTax);

            UUID id = UUID.randomUUID();
            String notes = blankToNull(r.notes());
            jdbc.update("""
                    insert into mill_settlement_matches
                        (id, farm_id, mill_ticket_id, bank_reference, settled_on,
                         expected_net_idr, received_idr, notes, recorded_by)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    id, farmId, r.millTicketId(), r.bankReference().strip(), Date.valueOf(r.settledOn()),
                    expectedNet, r.receivedIdr(), notes, user);

            BigDecimal variance = r.receivedIdr().subtract(expectedNet).setScale(2, RoundingMode.HALF_UP);
            OffsetDateTime createdAt = jdbc.queryForObject(
                    "select created_at from mill_settlement_matches where id = ?",
                    (rs, i) -> rs.getTimestamp(1).toInstant().atOffset(ZoneOffset.UTC), id);
            return new SettlementMatchDto(
                    id, farmId, r.millTicketId(), tp.ticketNo(), tp.millName(),
                    r.bankReference().strip(), r.settledOn(), expectedNet, r.receivedIdr(),
                    variance, DeliveryMath.settlementStatus(variance), notes, user, createdAt);
        }, SettlementMatchDto.class);
    }

    // ------------------------------------------------------------------ 3. Filtered Delivery CSV Export

    public String exportDeliveriesCsv(UUID farmId, LocalDate from, LocalDate to,
                                      String millName, UUID blockId) {
        validateRange(from, to);
        StringBuilder sql = new StringBuilder("""
                select (l.loaded_at at time zone f.timezone)::date as load_date,
                       l.plate, l.driver_name,
                       t.ticket_no, t.split_sequence, m.name as mill_name,
                       t.gross_kg, t.tare_kg, t.net_kg, t.deduction_kg,
                       p.price_per_kg, p.freight_deduction_idr,
                       p.withholding_tax_pct, p.withholding_tax_idr,
                       sm.status as settlement_status, sm.received_idr
                  from current_truck_loads l
                  join farms f on f.id = l.farm_id
                  left join current_mill_tickets t on t.load_root_id = l.root_id and t.farm_id = l.farm_id
                  left join mills m on m.id = t.mill_id and m.farm_id = t.farm_id
                  left join current_ticket_prices p on p.ticket_root_id = t.root_id and p.farm_id = t.farm_id
                  left join lateral (
                      select s.received_idr, s.expected_net_idr,
                             case when s.variance_idr = 0 then 'matched'
                                  when s.variance_idr < 0 then 'short'
                                  else 'over' end as status
                        from mill_settlement_matches s
                       where s.farm_id = l.farm_id and s.mill_ticket_id = t.id
                       order by s.created_at desc limit 1
                  ) sm on true
                 where l.farm_id = ?
                   and (l.loaded_at at time zone f.timezone)::date between ? and ?""");
        List<Object> params = new ArrayList<>();
        params.add(farmId);
        params.add(Date.valueOf(from));
        params.add(Date.valueOf(to));

        if (millName != null && !millName.isBlank()) {
            sql.append(" and lower(m.name) = lower(?)");
            params.add(millName.strip());
        }
        if (blockId != null) {
            sql.append("""
                     and exists (
                         select 1 from truck_load_lines x
                           join zones z on z.id = x.zone_id and z.farm_id = l.farm_id
                          where x.load_id = l.id and z.block_id = ?
                     )""");
            params.add(blockId);
        }
        sql.append(" order by l.loaded_at desc, l.id, t.split_sequence nulls first, t.created_at");

        StringBuilder csv = new StringBuilder();
        csv.append("load_date,plate,driver_name,ticket_no,split_sequence,mill_name,")
                .append("gross_kg,tare_kg,net_kg,deduction_kg,payable_kg,price_per_kg,")
                .append("gross_amount_idr,freight_deduction_idr,withholding_tax_idr,")
                .append("expected_net_idr,settlement_status,received_idr\n");

        jdbc.query(sql.toString(), rs -> {
            BigDecimal netKg = rs.getBigDecimal("net_kg");
            BigDecimal cutKg = rs.getBigDecimal("deduction_kg");
            BigDecimal price = rs.getBigDecimal("price_per_kg");
            BigDecimal freight = rs.getBigDecimal("freight_deduction_idr");
            BigDecimal taxPct = rs.getBigDecimal("withholding_tax_pct");
            BigDecimal taxIdr = rs.getBigDecimal("withholding_tax_idr");

            BigDecimal payable = DeliveryMath.payableKg(netKg, cutKg);
            BigDecimal grossAmt = DeliveryMath.amount(payable, price);
            BigDecimal computedTax = DeliveryMath.withholdingTax(grossAmt, taxIdr, taxPct);
            BigDecimal expectedNet = DeliveryMath.netPayout(grossAmt, freight, computedTax);

            csv.append(csvCell(rs.getObject("load_date"))).append(',')
                    .append(csvCell(rs.getString("plate"))).append(',')
                    .append(csvCell(rs.getString("driver_name"))).append(',')
                    .append(csvCell(rs.getString("ticket_no"))).append(',')
                    .append(csvCell(rs.getObject("split_sequence"))).append(',')
                    .append(csvCell(rs.getString("mill_name"))).append(',')
                    .append(csvCell(rs.getBigDecimal("gross_kg"))).append(',')
                    .append(csvCell(rs.getBigDecimal("tare_kg"))).append(',')
                    .append(csvCell(netKg)).append(',')
                    .append(csvCell(cutKg)).append(',')
                    .append(csvCell(payable)).append(',')
                    .append(csvCell(price)).append(',')
                    .append(csvCell(grossAmt)).append(',')
                    .append(csvCell(freight)).append(',')
                    .append(csvCell(computedTax)).append(',')
                    .append(csvCell(expectedNet)).append(',')
                    .append(csvCell(rs.getString("settlement_status"))).append(',')
                    .append(csvCell(rs.getBigDecimal("received_idr")))
                    .append('\n');
        }, params.toArray());

        return csv.toString();
    }

    // ------------------------------------------------------------------ 4. Stale Bunch-Weight & Overdue Round Advisories

    public HarvestAdvisoriesDto advisories(UUID farmId) {
        LocalDate today = jobs.today(farmId);
        int staleDays = configInt(farmId, today, "bunch_weight_stale_days", DEFAULT_BUNCH_WEIGHT_STALE_DAYS);
        int roundDays = configInt(farmId, today, "harvest_round_overdue_days", DEFAULT_HARVEST_ROUND_OVERDUE_DAYS);

        List<StaleBunchWeightAlertDto> stale = new ArrayList<>();
        jdbc.query("""
                select z.id as zone_id, z.code as zone_code, b.id as block_id, b.code as block_code,
                       (select max(bw.effective_from) from bunch_weights bw
                         where bw.farm_id = z.farm_id and bw.zone_id = z.id) as last_effective
                  from zones z
                  join blocks b on b.id = z.block_id and b.farm_id = z.farm_id
                 where z.farm_id = ? and z.is_active = true
                 order by b.code, z.code""",
                rs -> {
                    LocalDate last = rs.getObject("last_effective", LocalDate.class);
                    Integer days = last == null ? null : (int) ChronoUnit.DAYS.between(last, today);
                    if (last == null || days > staleDays) {
                        stale.add(new StaleBunchWeightAlertDto(
                                rs.getObject("zone_id", UUID.class),
                                rs.getString("zone_code"),
                                rs.getObject("block_id", UUID.class),
                                rs.getString("block_code"),
                                last, days, staleDays));
                    }
                }, farmId);

        List<OverdueHarvestRoundAlertDto> overdue = new ArrayList<>();
        jdbc.query("""
                select b.id as block_id, b.code as block_code, b.planting_year,
                       (select max(p.harvest_date) from current_palm_harvest_entries p
                         where p.farm_id = b.farm_id and p.block_id = b.id) as last_harvest
                  from blocks b
                 where b.farm_id = ?
                   and b.planting_year is not null
                   and (? - b.planting_year) >= 4
                 order by b.code""",
                rs -> {
                    LocalDate last = rs.getObject("last_harvest", LocalDate.class);
                    Integer days = last == null ? null : (int) ChronoUnit.DAYS.between(last, today);
                    if (last == null || days > roundDays) {
                        overdue.add(new OverdueHarvestRoundAlertDto(
                                rs.getObject("block_id", UUID.class),
                                rs.getString("block_code"),
                                rs.getObject("planting_year") == null ? null : rs.getInt("planting_year"),
                                last, days, roundDays));
                    }
                }, farmId, today.getYear());

        return new HarvestAdvisoriesDto(stale, overdue, staleDays, roundDays);
    }

    // ------------------------------------------------------------------ 5. Per-Block Peat Water-Table Logs

    public List<PeatWaterTableDto> peatWaterTableLogs(UUID farmId, UUID blockId) {
        requireBlockInFarm(farmId, blockId);
        BigDecimal threshold = configDecimal(farmId, jobs.today(farmId), "peat_depth_advisory_cm",
                DEFAULT_PEAT_DEPTH_ADVISORY_CM);
        return jdbc.query("""
                select p.id, p.farm_id, p.block_id, b.code as block_code, p.measured_on,
                       p.water_table_depth_cm, p.piezometer_code, p.notes, p.recorded_by, p.created_at
                  from block_peat_water_table_logs p
                  join blocks b on b.id = p.block_id and b.farm_id = p.farm_id
                 where p.farm_id = ? and p.block_id = ?
                 order by p.measured_on desc, p.created_at desc""",
                (rs, i) -> {
                    BigDecimal depth = rs.getBigDecimal("water_table_depth_cm");
                    return new PeatWaterTableDto(
                            rs.getObject("id", UUID.class),
                            rs.getObject("farm_id", UUID.class),
                            rs.getObject("block_id", UUID.class),
                            rs.getString("block_code"),
                            rs.getObject("measured_on", LocalDate.class),
                            depth,
                            rs.getString("piezometer_code"),
                            rs.getString("notes"),
                            DeliveryMath.isPeatDepthAdvisory(depth, threshold),
                            threshold,
                            rs.getObject("recorded_by", UUID.class),
                            rs.getTimestamp("created_at").toInstant().atOffset(ZoneOffset.UTC));
                }, farmId, blockId);
    }

    @Transactional
    public PeatWaterTableDto recordPeatWaterTable(UUID farmId, UUID blockId, PeatWaterTableRequest r,
                                                  UUID user, String idempotencyKey) {
        String blockCode = requireBlockInFarm(farmId, blockId);
        BigDecimal threshold = configDecimal(farmId, jobs.today(farmId), "peat_depth_advisory_cm",
                DEFAULT_PEAT_DEPTH_ADVISORY_CM);
        return idempotency.execute(farmId, user, "blocks.peat-water-table.create", idempotencyKey, r, 201, () -> {
            UUID id = UUID.randomUUID();
            String piezometer = blankToNull(r.piezometerCode());
            String notes = blankToNull(r.notes());
            jdbc.update("""
                    insert into block_peat_water_table_logs
                        (id, farm_id, block_id, measured_on, water_table_depth_cm,
                         piezometer_code, notes, recorded_by)
                    values (?, ?, ?, ?, ?, ?, ?, ?)""",
                    id, farmId, blockId, Date.valueOf(r.measuredOn()),
                    r.waterTableDepthCm(), piezometer, notes, user);
            OffsetDateTime createdAt = jdbc.queryForObject(
                    "select created_at from block_peat_water_table_logs where id = ?",
                    (rs, i) -> rs.getTimestamp(1).toInstant().atOffset(ZoneOffset.UTC), id);
            return new PeatWaterTableDto(
                    id, farmId, blockId, blockCode, r.measuredOn(),
                    r.waterTableDepthCm(), piezometer, notes,
                    DeliveryMath.isPeatDepthAdvisory(r.waterTableDepthCm(), threshold),
                    threshold, user, createdAt);
        }, PeatWaterTableDto.class);
    }

    // ------------------------------------------------------------------ Helpers

    private int configInt(UUID farmId, LocalDate date, String key, int fallback) {
        try {
            CalcConfigVersion cfg = configs.resolveForFarm("harvest.block", date, farmId);
            Object val = cfg.getConfig().get(key);
            return val instanceof Number n ? n.intValue() : fallback;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private BigDecimal configDecimal(UUID farmId, LocalDate date, String key, BigDecimal fallback) {
        try {
            CalcConfigVersion cfg = configs.resolveForFarm("harvest.block", date, farmId);
            Object val = cfg.getConfig().get(key);
            return val instanceof Number n ? new BigDecimal(n.toString()) : fallback;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private String requireBlockInFarm(UUID farmId, UUID blockId) {
        return jdbc.queryForList(
                        "select code from blocks where id = ? and farm_id = ?",
                        String.class, blockId, farmId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    private static void validateRange(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("from must be on or before to");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) {
            throw new IllegalArgumentException("date range must be at most " + MAX_DAYS + " days");
        }
    }

    private static BigDecimal addNullable(BigDecimal a, BigDecimal b) {
        if (b == null) return a;
        return a == null ? b : a.add(b);
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.strip();
    }

    private static String csvCell(Object val) {
        if (val == null) return "";
        String s = val.toString();
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }
}
