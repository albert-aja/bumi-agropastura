package com.bumi.agropastura.harvest;

import com.bumi.agropastura.dto.FieldOpsDtos.AttachmentRefDto;
import com.bumi.agropastura.harvest.DeliveryMath.PayStatus;
import com.bumi.agropastura.harvest.HarvestDtos.*;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Fresh fruit bunch delivery pricing and expected pay. Never reads or writes calculation_* tables. */
@Service
@RequiredArgsConstructor
public class DeliveryService {

    private static final int MAX_DAYS = 92;

    private final JdbcTemplate jdbc;
    private final HarvestRecordService records;
    private final HarvestJobs jobs;

    @Transactional
    public UUID addPrice(UUID farmId, TicketPriceRequest r, UUID user) {
        records.lock(farmId);
        if (records.isResend("ticket_prices", r.id(), farmId, user)) return r.id();
        boolean voided = records.requireCorrectable("ticket_prices", r.correctsId(), r.voided(), farmId);

        UUID ticketRoot = jdbc.queryForList(
                        "select root_id from mill_tickets where id = ? and farm_id = ?",
                        UUID.class, r.ticketId(), farmId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));

        if (!voided) {
            if (r.pricedOn().isAfter(jobs.today(farmId))) {
                throw new IllegalArgumentException("price date must not be in the future");
            }
            Boolean ticketCurrent = jdbc.queryForObject(
                    "select exists (select 1 from current_mill_tickets where farm_id = ? and root_id = ?)",
                    Boolean.class, farmId, ticketRoot);
            if (!Boolean.TRUE.equals(ticketCurrent)) {
                throw new ConflictException("this ticket was cancelled");
            }
            Boolean dup = jdbc.queryForObject(
                    "select exists (select 1 from current_ticket_prices where farm_id = ? and ticket_root_id = ?"
                            + " and id is distinct from ?::uuid)",
                    Boolean.class, farmId, ticketRoot, r.correctsId());
            if (Boolean.TRUE.equals(dup)) {
                throw new ConflictException("this ticket already has a price; correct it instead");
            }
        }

        String note = (r.note() == null || r.note().isBlank()) ? null : r.note().strip();
        jdbc.update("insert into ticket_prices (id, farm_id, ticket_root_id, price_per_kg, currency, priced_on,"
                        + " note, corrects_id, voided, recorded_by, created_at,"
                        + " freight_deduction_idr, withholding_tax_pct, withholding_tax_idr)"
                        + " values (?, ?, ?, ?, 'IDR', ?, ?, ?, ?, ?, clock_timestamp(), ?, ?, ?)",
                r.id(), farmId, ticketRoot, r.pricePerKg(), Date.valueOf(r.pricedOn()),
                note, r.correctsId(), voided, user,
                r.freightDeductionIdr(), r.withholdingTaxPct(), r.withholdingTaxIdr());
        return r.id();
    }

    public DeliveriesDto deliveries(UUID farmId, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("from must be on or before to");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) {
            throw new IllegalArgumentException("date range must be at most " + MAX_DAYS + " days");
        }

        Date sqlFrom = Date.valueOf(from);
        Date sqlTo = Date.valueOf(to);

        // 1. Current loads and bunch sums in range
        List<LoadRow> loads = jdbc.query("""
                select l.id, l.root_id, l.plate, l.driver_name, l.loaded_at,
                       coalesce((select sum(x.bunches) from truck_load_lines x where x.load_id = l.id), 0)::int as bunches
                  from current_truck_loads l
                  join farms f on f.id = l.farm_id
                 where l.farm_id = ?
                   and (l.loaded_at at time zone f.timezone)::date between ? and ?
                 order by l.loaded_at desc, l.id""",
                (rs, i) -> new LoadRow(
                        rs.getObject("root_id", UUID.class),
                        rs.getTimestamp("loaded_at").toInstant().atOffset(ZoneOffset.UTC),
                        rs.getString("plate"),
                        rs.getString("driver_name"),
                        rs.getInt("bunches")),
                farmId, sqlFrom, sqlTo);

        if (loads.isEmpty()) {
            return new DeliveriesDto(List.of(),
                    new DeliveryTotals(0, 0, null, null, null, null, null, null, List.of()));
        }

        // 2. Current tickets for those loads (supports up to 2 split tickets per load)
        Map<UUID, List<TicketRow>> ticketsByLoad = new HashMap<>();
        jdbc.query("""
                select t.id, t.root_id, t.load_root_id, t.mill_id, m.name as mill_name, t.ticket_no,
                       t.gross_kg, t.tare_kg, t.net_kg, t.deduction_kg, t.weighed_at, t.created_at,
                       t.split_sequence
                  from current_mill_tickets t
                  join mills m on m.id = t.mill_id
                  join current_truck_loads l on l.root_id = t.load_root_id and l.farm_id = t.farm_id
                  join farms f on f.id = l.farm_id
                 where t.farm_id = ?
                   and (l.loaded_at at time zone f.timezone)::date between ? and ?
                 order by t.split_sequence nulls first, t.created_at asc, t.id asc""",
                rs -> {
                    ticketsByLoad.computeIfAbsent(rs.getObject("load_root_id", UUID.class), k -> new ArrayList<>())
                            .add(new TicketRow(
                                    rs.getObject("id", UUID.class),
                                    rs.getObject("root_id", UUID.class),
                                    rs.getObject("mill_id", UUID.class),
                                    rs.getString("mill_name"),
                                    rs.getString("ticket_no"),
                                    rs.getBigDecimal("gross_kg"),
                                    rs.getBigDecimal("tare_kg"),
                                    rs.getBigDecimal("net_kg"),
                                    rs.getBigDecimal("deduction_kg"),
                                    rs.getTimestamp("weighed_at").toInstant().atOffset(ZoneOffset.UTC),
                                    rs.getTimestamp("created_at").toInstant(),
                                    rs.getObject("split_sequence") == null ? null : rs.getInt("split_sequence")));
                }, farmId, sqlFrom, sqlTo);

        // 3. Grading rows
        Map<UUID, List<GradingLine>> gradingByTicket = new HashMap<>();
        jdbc.query("""
                select g.ticket_id, g.reason, g.kg, g.percent
                  from mill_ticket_gradings g
                  join current_mill_tickets t on t.id = g.ticket_id and t.farm_id = g.farm_id
                  join current_truck_loads l on l.root_id = t.load_root_id and l.farm_id = t.farm_id
                  join farms f on f.id = l.farm_id
                 where g.farm_id = ?
                   and (l.loaded_at at time zone f.timezone)::date between ? and ?
                 order by g.ticket_id, g.reason""",
                rs -> {
                    gradingByTicket.computeIfAbsent(rs.getObject("ticket_id", UUID.class), k -> new ArrayList<>())
                            .add(new GradingLine(rs.getString("reason"), rs.getBigDecimal("kg"), rs.getBigDecimal("percent")));
                }, farmId, sqlFrom, sqlTo);

        // 4. Ticket photos across root_id chain
        Map<UUID, List<AttachmentRefDto>> photosByRoot = new HashMap<>();
        jdbc.query("""
                select t.root_id, a.id, a.file_name, a.content_type, a.byte_size
                  from attachments a
                  join mill_tickets t on t.id = a.subject_id and t.farm_id = a.farm_id
                  join current_truck_loads l on l.root_id = t.load_root_id and l.farm_id = t.farm_id
                  join farms f on f.id = l.farm_id
                 where a.farm_id = ? and a.subject_type = 'mill_ticket' and a.status = 'complete'
                   and (l.loaded_at at time zone f.timezone)::date between ? and ?
                 order by a.completed_at, a.id""",
                rs -> {
                    photosByRoot.computeIfAbsent(rs.getObject("root_id", UUID.class), k -> new ArrayList<>())
                            .add(new AttachmentRefDto(rs.getObject("id", UUID.class), rs.getString("file_name"),
                                    rs.getString("content_type"), rs.getLong("byte_size")));
                }, farmId, sqlFrom, sqlTo);

        // 5. Current prices by ticket_root_id
        Map<UUID, PriceRow> pricesByRoot = new HashMap<>();
        jdbc.query("""
                select p.id, p.ticket_root_id, p.price_per_kg, p.currency, p.priced_on, p.note, p.created_at,
                       p.freight_deduction_idr, p.withholding_tax_pct, p.withholding_tax_idr
                  from current_ticket_prices p
                  join current_mill_tickets t on t.root_id = p.ticket_root_id and t.farm_id = p.farm_id
                  join current_truck_loads l on l.root_id = t.load_root_id and l.farm_id = t.farm_id
                  join farms f on f.id = l.farm_id
                 where p.farm_id = ?
                   and (l.loaded_at at time zone f.timezone)::date between ? and ?""",
                rs -> {
                    pricesByRoot.put(rs.getObject("ticket_root_id", UUID.class), new PriceRow(
                            rs.getObject("id", UUID.class),
                            rs.getBigDecimal("price_per_kg"),
                            rs.getString("currency"),
                            rs.getObject("priced_on", LocalDate.class),
                            rs.getString("note"),
                            rs.getTimestamp("created_at").toInstant(),
                            rs.getBigDecimal("freight_deduction_idr"),
                            rs.getBigDecimal("withholding_tax_pct"),
                            rs.getBigDecimal("withholding_tax_idr")));
                }, farmId, sqlFrom, sqlTo);

        // Build rows + totals strictly per spec
        List<DeliveryDto> trips = new ArrayList<>(loads.size());
        int pricedTrips = 0;
        BigDecimal totalNet = null;
        BigDecimal knownCutNet = null;
        BigDecimal totalCut = null;
        BigDecimal totalPayable = null;
        BigDecimal totalAmount = null;
        Map<String, BigDecimal> gradingTotals = new LinkedHashMap<>();

        for (LoadRow l : loads) {
            List<TicketRow> loadTickets = ticketsByLoad.getOrDefault(l.rootId(), List.of());
            List<TicketRow> iter = loadTickets.isEmpty() ? java.util.Collections.singletonList(null) : loadTickets;
            for (TicketRow t : iter) {
                PriceRow p = t == null ? null : pricesByRoot.get(t.rootId());
                List<GradingLine> gRows = t == null ? List.of() : gradingByTicket.getOrDefault(t.id(), List.of());
                TicketDto ticketDto = t == null ? null : new TicketDto(
                        t.id(), t.millId(), t.millName(), t.ticketNo(), t.grossKg(), t.tareKg(), t.netKg(),
                        t.deductionKg(), t.weighedAt(), photosByRoot.getOrDefault(t.rootId(), List.of()), gRows);

                BigDecimal net = t == null ? null : t.netKg();
                BigDecimal cut = t == null ? null : t.deductionKg();
                BigDecimal unitPrice = p == null ? null : p.pricePerKg();
                PayStatus st = DeliveryMath.status(net, cut, unitPrice);
                BigDecimal payable = DeliveryMath.payableKg(net, cut);
                BigDecimal amount = DeliveryMath.amount(payable, unitPrice);
                BigDecimal computedTax = p == null ? null
                        : DeliveryMath.withholdingTax(amount, p.withholdingTaxIdr(), p.withholdingTaxPct());
                BigDecimal expectedNet = p == null ? null
                        : DeliveryMath.netPayout(amount, p.freightDeductionIdr(), computedTax);
                TicketPriceDto priceDto = p == null ? null : new TicketPriceDto(
                        p.id(), p.pricePerKg(), p.currency(), p.pricedOn(), p.note(),
                        p.freightDeductionIdr(), p.withholdingTaxPct(), p.withholdingTaxIdr(),
                        computedTax, expectedNet);
                boolean changed = t != null && p != null && t.createdAt().isAfter(p.createdAt());

                trips.add(new DeliveryDto(l.rootId(), l.loadedAt(), l.plate(), l.driverName(), l.bunches(),
                        ticketDto, priceDto, st, payable, amount, changed, t == null ? null : t.splitSequence()));

                if (net != null) {
                    totalNet = totalNet == null ? net : totalNet.add(net);
                }
                if (net != null && cut != null) {
                    knownCutNet = knownCutNet == null ? net : knownCutNet.add(net);
                    totalCut = totalCut == null ? cut : totalCut.add(cut);
                }
                for (GradingLine g : gRows) {
                    gradingTotals.merge(g.reason(), g.kg(), BigDecimal::add);
                }
                if (st == PayStatus.PRICED) {
                    pricedTrips++;
                    totalPayable = totalPayable == null ? payable : totalPayable.add(payable);
                    totalAmount = totalAmount == null ? amount : totalAmount.add(amount);
                }
            }
        }

        BigDecimal deductionPct = (totalCut != null && knownCutNet != null && knownCutNet.signum() > 0)
                ? totalCut.multiply(BigDecimal.valueOf(100)).divide(knownCutNet, 2, RoundingMode.HALF_UP)
                : null;
        BigDecimal avgPrice = (totalAmount != null && totalPayable != null && totalPayable.signum() > 0)
                ? totalAmount.divide(totalPayable, 4, RoundingMode.HALF_UP)
                : null;
        List<GradingTotal> gradingList = gradingTotals.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(e -> new GradingTotal(e.getKey(), e.getValue()))
                .toList();

        return new DeliveriesDto(trips, new DeliveryTotals(
                loads.size(), pricedTrips, totalNet, totalCut, deductionPct,
                totalPayable, totalAmount, avgPrice, gradingList));
    }

    private record LoadRow(UUID rootId, OffsetDateTime loadedAt, String plate, String driverName, int bunches) {}

    private record TicketRow(UUID id, UUID rootId, UUID millId, String millName, String ticketNo,
                             BigDecimal grossKg, BigDecimal tareKg, BigDecimal netKg, BigDecimal deductionKg,
                             OffsetDateTime weighedAt, Instant createdAt, Integer splitSequence) {}

    private record PriceRow(UUID id, BigDecimal pricePerKg, String currency, LocalDate pricedOn,
                            String note, Instant createdAt, BigDecimal freightDeductionIdr,
                            BigDecimal withholdingTaxPct, BigDecimal withholdingTaxIdr) {}
}
