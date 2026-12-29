package com.bumi.agropastura.manure;

import com.bumi.agropastura.manure.ManureDtos.*;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Estate-level worth of the gas and electricity the digesters made, priced with the rate in force on each day.
 * A report only: it never touches a fertilizer batch or its unit cost. A day with no rate is unpriced, not zero.
 *
 * <p>Per digester and day the typed entries count; the gas meter's day total is used only when nothing was typed.
 * Flared gas is worth nothing. An entry with electricity from the generator (or with no use given) is priced on the
 * electricity alone, so the same gas is not counted twice.
 */
@Service
@RequiredArgsConstructor
public class BiogasValueService {

    private final JdbcTemplate jdbc;
    private final ManureLotService lots;

    private record Rate(UUID id, UUID farmId, LocalDate from, BigDecimal idrPerM3, BigDecimal kwhPerM3,
                        BigDecimal idrPerKwh, boolean placeholder) {
    }

    /** One typed entry, or one meter day. */
    private record Made(UUID digesterId, LocalDate date, BigDecimal gas, BigDecimal kwh, String use, boolean meter) {
    }

    private static final String APPLICABLE = " from biogas_energy_rates"
            + " where organization_id = (select organization_id from farms where id = ?)"
            + " and (farm_id is null or farm_id = ?)";

    public List<RateDto> rates(UUID farmId) {
        return jdbc.query("select *" + APPLICABLE + " order by effective_from desc, created_at desc",
                (rs, i) -> new RateDto(rs.getObject("id", UUID.class), rs.getObject("farm_id", UUID.class) == null,
                        rs.getObject("effective_from", LocalDate.class), rs.getBigDecimal("idr_per_m3"),
                        rs.getBigDecimal("kwh_per_m3"), rs.getBigDecimal("idr_per_kwh"), rs.getString("notes"),
                        rs.getBoolean("is_placeholder")),
                farmId, farmId);
    }

    /**
     * Appends a rate. Only the first rate of a scope may start in the past; later ones start today or later, so a day
     * that already has a value keeps it.
     */
    @Transactional
    public UUID addRate(UUID farmId, UUID orgId, UUID user, RateRequest r) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> {
        }, "biogas-rate:" + orgId);
        String scope = r.organizationWide() ? "" : " and (farm_id is null or farm_id = '" + farmId + "')";
        if (r.effectiveFrom().isBefore(lots.farmToday(farmId))
                && jdbc.queryForObject("select count(*) from biogas_energy_rates where organization_id = ?" + scope,
                Integer.class, orgId) > 0) {
            throw new ConflictException("a later rate cannot start before today");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("insert into biogas_energy_rates (id, organization_id, farm_id, effective_from, idr_per_m3,"
                        + " kwh_per_m3, idr_per_kwh, notes, created_by) values (?,?,?,?,?,?,?,?,?)",
                id, orgId, r.organizationWide() ? null : farmId, r.effectiveFrom(), r.idrPerM3(), r.kwhPerM3(),
                r.idrPerKwh(), r.notes() == null || r.notes().isBlank() ? null : r.notes().trim(), user);
        return id;
    }

    /** Gas m³ per day of one digester; a day with no reading is absent. */
    Map<LocalDate, BigDecimal> dailyGas(UUID farmId, UUID digesterId, LocalDate from, LocalDate to) {
        Map<LocalDate, BigDecimal> typed = new TreeMap<>();
        Map<LocalDate, BigDecimal> meter = new HashMap<>();
        for (Made m : made(farmId, from, to)) {
            if (!m.digesterId().equals(digesterId) || m.gas() == null) continue;
            (m.meter() ? meter : typed).merge(m.date(), m.gas(), BigDecimal::add);
        }
        meter.forEach(typed::putIfAbsent);
        return typed;
    }

    public ValuationDto valuation(UUID farmId, LocalDate from, LocalDate to) {
        if (from.isAfter(to) || ChronoUnit.DAYS.between(from, to) >= 366) {
            throw new IllegalArgumentException("from must not be after to, at most 366 days");
        }
        // oldest first: the last match below is the one in force; a farm rate beats an organisation rate
        List<Rate> rates = jdbc.query("select *" + APPLICABLE + " order by farm_id nulls first, effective_from,"
                        + " created_at",
                (rs, i) -> new Rate(rs.getObject("id", UUID.class), rs.getObject("farm_id", UUID.class),
                        rs.getObject("effective_from", LocalDate.class), rs.getBigDecimal("idr_per_m3"),
                        rs.getBigDecimal("kwh_per_m3"), rs.getBigDecimal("idr_per_kwh"),
                        rs.getBoolean("is_placeholder")),
                farmId, farmId);

        List<Made> all = made(farmId, from, to);
        Set<String> typedDays = new HashSet<>();
        all.stream().filter(m -> !m.meter()).forEach(m -> typedDays.add(m.digesterId() + "|" + m.date()));
        Map<LocalDate, List<Made>> byDate = new TreeMap<>();
        all.stream().filter(m -> !m.meter() || !typedDays.contains(m.digesterId() + "|" + m.date()))
                .forEach(m -> byDate.computeIfAbsent(m.date(), d -> new ArrayList<>()).add(m));

        List<ValuationDayDto> days = new ArrayList<>();
        BigDecimal gasTotal = null;
        BigDecimal kwhTotal = null;
        BigDecimal valueTotal = null;
        int unpriced = 0;
        boolean placeholder = false;
        for (Map.Entry<LocalDate, List<Made>> day : byDate.entrySet()) {
            Rate rate = rates.stream().filter(r -> !r.from().isAfter(day.getKey()))
                    .reduce((a, b) -> b).orElse(null);
            BigDecimal gas = null;
            BigDecimal kwh = null;
            BigDecimal value = null;
            for (Made m : day.getValue()) {
                gas = add(gas, m.gas());
                if (rate == null) continue;
                boolean flared = "flared".equals(m.use());
                boolean electricOnly = m.kwh() != null && (m.use() == null || m.use().equals("generator"));
                BigDecimal fromGas = m.gas() == null || electricOnly || flared ? BigDecimal.ZERO : m.gas();
                BigDecimal electric = m.kwh() == null ? BigDecimal.ZERO : m.kwh();
                kwh = add(kwh, fromGas.multiply(rate.kwhPerM3()).add(electric));
                value = add(value, fromGas.multiply(rate.idrPerM3()).add(electric.multiply(rate.idrPerKwh())));
            }
            if (rate == null) unpriced++;
            else placeholder |= rate.placeholder();
            String source = day.getValue().stream().allMatch(Made::meter) ? "meter"
                    : day.getValue().stream().noneMatch(Made::meter) ? "log" : "mixed";
            days.add(new ValuationDayDto(day.getKey(), scale(gas, 3), scale(kwh, 3), scale(value, 0), source,
                    rate == null ? null : rate.id()));
            gasTotal = add(gasTotal, gas);
            kwhTotal = add(kwhTotal, kwh);
            valueTotal = add(valueTotal, value);
        }
        return new ValuationDto(from, to, days, scale(gasTotal, 3), unpriced > 0 ? null : scale(kwhTotal, 3),
                unpriced > 0 ? null : scale(valueTotal, 0), scale(valueTotal, 0), unpriced, placeholder);
    }

    private List<Made> made(UUID farmId, LocalDate from, LocalDate to) {
        List<Made> out = new ArrayList<>(jdbc.query("select digester_id, logged_on, gas_m3, electricity_kwh, gas_use"
                        + " from biogas_logs where farm_id = ? and voided_at is null and logged_on between ? and ?",
                (rs, i) -> new Made(rs.getObject(1, UUID.class), rs.getObject(2, LocalDate.class), rs.getBigDecimal(3),
                        rs.getBigDecimal(4), rs.getString(5), false),
                farmId, from, to));
        // only whole-enough meter days: aggregation marks a day with too few readings as missing
        out.addAll(jdbc.query("select t.subject_id, (t.period_start at time zone f.timezone)::date as d, t.sum_value"
                        + " from telemetry_features t join farms f on f.id = t.farm_id"
                        + " where t.farm_id = ? and t.subject_type = 'biogas_digester' and t.channel = 'gas_m3'"
                        + " and t.period_type = 'day' and t.is_current and t.quality = 'measured'"
                        + " and t.sum_value is not null"
                        + " and (t.period_start at time zone f.timezone)::date between ? and ?",
                (rs, i) -> new Made(rs.getObject(1, UUID.class), rs.getObject(2, LocalDate.class), rs.getBigDecimal(3),
                        null, null, true),
                farmId, from, to));
        return out;
    }

    private static BigDecimal add(BigDecimal sum, BigDecimal value) {
        if (value == null) return sum;
        return sum == null ? value : sum.add(value);
    }

    private static BigDecimal scale(BigDecimal value, int scale) {
        return value == null ? null : value.setScale(scale, RoundingMode.HALF_UP);
    }
}
