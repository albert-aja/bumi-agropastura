package com.bumi.agropastura.manure;

import com.bumi.agropastura.manure.ManureDtos.*;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * Digesters, what is fed in, the digestate taken out and the gas and electricity log. A digester mixes its content,
 * so a digestate lot traces to every lot fed in the retention days before it: "may contain", not a share.
 * Writes lock the digester row first and a lot row second.
 */
@Service
@RequiredArgsConstructor
public class BiogasService {

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ManureLotService lots;

    @Transactional
    public UUID create(UUID farmId, UUID user, DigesterRequest r) {
        UUID id = UUID.randomUUID();
        String code = r.code().trim();
        int added = jdbc.update("insert into biogas_digesters (id, farm_id, code, name, volume_m3, retention_days,"
                        + " created_by) values (?,?,?,?,?,?,?) on conflict (farm_id, code) do nothing",
                id, farmId, code, r.name().trim(), r.volumeM3(), r.retentionDays(), user);
        if (added == 0) throw new ConflictException("digester code already used");
        return id;
    }

    public List<DigesterDto> digesters(UUID farmId) {
        return jdbc.query("select d.*, a.status as alert_status, (a.details->>'recentAvgM3')::numeric as recent,"
                        + " (a.details->>'baselineAvgM3')::numeric as baseline,"
                        + " (a.details->>'dropPct')::numeric as drop_pct from biogas_digesters d"
                        + " left join anomaly_alerts a on a.farm_id = d.farm_id and a.status <> 'RESOLVED'"
                        + " and a.dedup_key = d.farm_id::text || ':" + BiogasDropAlerts.CODE + ":' || d.id::text"
                        + " where d.farm_id = ? order by d.code",
                (rs, i) -> new DigesterDto(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"),
                        rs.getBigDecimal("volume_m3"), rs.getInt("retention_days"),
                        rs.getObject("retired_on", LocalDate.class),
                        rs.getString("alert_status") == null ? null : new OutputDropDto(rs.getString("alert_status"),
                                rs.getBigDecimal("recent"), rs.getBigDecimal("baseline"),
                                rs.getBigDecimal("drop_pct"))),
                farmId);
    }

    @Transactional
    public void retire(UUID farmId, UUID digesterId, LocalDate on) {
        Digester d = digester(farmId, digesterId, " for update");
        if (d.retiredOn() != null) throw new ConflictException("digester is already retired");
        notAfterToday(farmId, on, "retiredOn");
        jdbc.update("update biogas_digesters set retired_on = ? where id = ?", on, digesterId);
    }

    /** Draws from the lot and returns what is left in it. */
    @Transactional
    public BigDecimal feed(UUID farmId, UUID orgId, UUID digesterId, UUID user, FeedRequest r) {
        Digester d = digester(farmId, digesterId, " for update");
        // a saved feed is repeated after the retirement too; draw decides whether it is the same one
        if (jdbc.queryForList("select 1 from manure_movements where id = ?", r.id()).isEmpty()) {
            notAfterRetirement(d, r.fedOn());
        }
        BigDecimal left = lots.draw(farmId, r.lotId(), r.id(), "to_digester", r.quantity(), digesterId, r.fedOn(),
                null, user);
        // phone records arrive late: digestate already saved may hold this feed
        jdbc.update("insert into trace_lot_edges (organization_id, farm_id, parent_lot_id, child_lot_id,"
                        + " relation_type, source_domain, source_event_id)"
                        + " select ?, f.farm_id, f.trace_lot_id, o.trace_lot_id, 'processed_into', 'livestock', o.id"
                        + " from manure_lots f join manure_lots o on o.farm_id = f.farm_id"
                        + " where f.id = ? and f.digester_id is distinct from ?::uuid and o.digester_id = ?"
                        + " and o.voided_at is null and o.collected_on between ? and ?"
                        + " and not exists (select 1 from trace_lot_edges e where e.parent_lot_id = f.trace_lot_id"
                        + " and e.child_lot_id = o.trace_lot_id)",
                orgId, r.lotId(), digesterId, digesterId, r.fedOn(), r.fedOn().plusDays(d.retentionDays()));
        return left;
    }

    /** A new digestate lot, traced to what was fed in the retention days up to the day it was taken out. */
    @Transactional
    public UUID digestate(UUID farmId, UUID orgId, UUID digesterId, UUID user, DigestateRequest r) {
        Digester d = digester(farmId, digesterId, " for update");
        boolean created = lots.create(farmId, orgId, user, new ManureLotService.NewLot(r.id(), null, digesterId,
                "D-" + d.code(), r.collectedOn(), r.form(), r.quantity(), r.basis(), r.nPct(), r.pPct(), r.kPct(),
                r.note()), () -> {
            notAfterRetirement(d, r.collectedOn());
            return false;
        });
        if (created) {
            // digestate fed back into its own digester gets no edge, so the trace cannot loop
            jdbc.update("insert into trace_lot_edges (organization_id, farm_id, parent_lot_id, child_lot_id,"
                            + " relation_type, source_domain, source_event_id)"
                            + " select ?, f.farm_id, f.trace_lot_id, o.trace_lot_id, 'processed_into', 'livestock', o.id"
                            + " from manure_lots o join manure_lots f on f.farm_id = o.farm_id"
                            + " where o.id = ? and f.digester_id is distinct from o.digester_id"
                            + " and exists (select 1 from manure_movements m where m.lot_id = f.id"
                            + " and m.kind = 'to_digester' and m.reference_id = o.digester_id"
                            + " and m.moved_on between ? and ?)",
                    orgId, r.id(), r.collectedOn().minusDays(d.retentionDays()), r.collectedOn());
        }
        return r.id();
    }

    @Transactional
    public UUID log(UUID farmId, UUID digesterId, UUID user, GasLogRequest r) {
        Digester d = digester(farmId, digesterId, " for update");
        BigDecimal gas = measure(r.gasM3());
        BigDecimal kwh = measure(r.electricityKwh());
        if (gas == null && kwh == null) throw new IllegalArgumentException("gas or electricity is required");

        List<Boolean> same = jdbc.queryForList("select farm_id = ? and digester_id = ? and logged_on = ?"
                        + " and gas_m3 is not distinct from ?::numeric"
                        + " and electricity_kwh is not distinct from ?::numeric"
                        + " and gas_use is not distinct from ?::text and note is not distinct from ?::text"
                        + " and recorded_by = ? from biogas_logs where id = ?",
                Boolean.class, farmId, digesterId, r.loggedOn(), gas, kwh, r.gasUse(), r.note(), user, r.id());
        if (!same.isEmpty()) {
            if (same.get(0)) return r.id();
            throw new ConflictException("record id already used");
        }
        notAfterToday(farmId, r.loggedOn(), "loggedOn");
        notAfterRetirement(d, r.loggedOn());
        jdbc.update("insert into biogas_logs (id, farm_id, digester_id, logged_on, gas_m3, electricity_kwh, gas_use,"
                        + " note, recorded_by) values (?,?,?,?,?,?,?,?,?)",
                r.id(), farmId, digesterId, r.loggedOn(), gas, kwh, r.gasUse(), r.note(), user);
        return r.id();
    }

    @Transactional
    public UUID voidLog(UUID farmId, UUID logId, String reason, UUID user) {
        boolean voided = jdbc.queryForList("select voided_at is not null from biogas_logs where id = ? and farm_id = ?"
                        + " for update", Boolean.class, logId, farmId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
        if (voided) throw new ConflictException("entry is already voided");
        jdbc.update("update biogas_logs set voided_at = ?, voided_by = ?, void_reason = ? where id = ?",
                Timestamp.from(clock.instant()), user, reason.trim(), logId);
        return jdbc.queryForObject("select digester_id from biogas_logs where id = ?", UUID.class, logId);
    }

    /** Newest day first, voided entries included. */
    public List<GasLogDto> logs(UUID farmId, UUID digesterId, LocalDate from, LocalDate to) {
        digester(farmId, digesterId, "");
        period(from, to);
        return jdbc.query("select * from biogas_logs where digester_id = ? and logged_on between ? and ?"
                        + " order by logged_on desc, created_at desc",
                (rs, i) -> new GasLogDto(rs.getObject("id", UUID.class), rs.getObject("logged_on", LocalDate.class),
                        rs.getBigDecimal("gas_m3"), rs.getBigDecimal("electricity_kwh"), rs.getString("gas_use"),
                        rs.getString("note"), rs.getTimestamp("voided_at") != null),
                digesterId, from, to);
    }

    public BiogasSummaryDto summary(UUID farmId, UUID digesterId, LocalDate from, LocalDate to) {
        digester(farmId, digesterId, "");
        period(from, to);
        Sums fed = sums("select sum(-m.quantity) filter (where l.uom_code = 'kg') as kg,"
                + " sum(-m.quantity) filter (where l.uom_code = 'L') as l"
                + " from manure_movements m join manure_lots l on l.id = m.lot_id"
                + " where m.reference_id = ? and m.kind = 'to_digester' and m.moved_on between ? and ?",
                digesterId, from, to);
        Sums out = sums("select sum(quantity) filter (where uom_code = 'kg') as kg,"
                + " sum(quantity) filter (where uom_code = 'L') as l from manure_lots"
                + " where digester_id = ? and voided_at is null and collected_on between ? and ?",
                digesterId, from, to);
        return jdbc.queryForObject("select sum(gas_m3) as gas, sum(electricity_kwh) as kwh,"
                        + " count(distinct logged_on) as days from biogas_logs"
                        + " where digester_id = ? and voided_at is null and logged_on between ? and ?",
                (rs, i) -> {
                    BigDecimal gas = rs.getBigDecimal("gas");
                    BigDecimal perKg = gas == null || fed.kg() == null || fed.l() != null ? null
                            : gas.divide(fed.kg(), 4, RoundingMode.HALF_UP);
                    return new BiogasSummaryDto(gas, rs.getBigDecimal("kwh"), fed.kg(), fed.l(), out.kg(), out.l(),
                            perKg, rs.getInt("days"));
                },
                digesterId, from, to);
    }

    private record Sums(BigDecimal kg, BigDecimal l) {
    }

    private Sums sums(String sql, Object... args) {
        return jdbc.queryForObject(sql, (rs, i) -> new Sums(rs.getBigDecimal("kg"), rs.getBigDecimal("l")), args);
    }

    private record Digester(String code, int retentionDays, LocalDate retiredOn) {
    }

    private Digester digester(UUID farmId, UUID digesterId, String lock) {
        return jdbc.query("select code, retention_days, retired_on from biogas_digesters where id = ? and farm_id = ?"
                                + lock,
                        (rs, i) -> new Digester(rs.getString("code"), rs.getInt("retention_days"),
                                rs.getObject("retired_on", LocalDate.class)),
                        digesterId, farmId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    /** Late records from before the retirement are accepted. */
    private static void notAfterRetirement(Digester d, LocalDate on) {
        if (d.retiredOn() != null && on.isAfter(d.retiredOn())) {
            throw new ConflictException("digester is retired");
        }
    }

    private void notAfterToday(UUID farmId, LocalDate on, String field) {
        if (on.isAfter(lots.farmToday(farmId))) throw new IllegalArgumentException(field + " is after today");
    }

    /** Both ends included, at most 366 days. */
    private static void period(LocalDate from, LocalDate to) {
        if (from.isAfter(to) || ChronoUnit.DAYS.between(from, to) >= 366) {
            throw new IllegalArgumentException("from must not be after to, at most 366 days");
        }
    }

    private static BigDecimal measure(BigDecimal value) {
        return value == null ? null : value.setScale(3, RoundingMode.HALF_UP);
    }
}
