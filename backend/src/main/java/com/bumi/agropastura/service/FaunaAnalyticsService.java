package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.CoreOpsDtos.FaunaStockingSummary;
import com.bumi.agropastura.dto.CoreOpsDtos.FaunaThiSummary;
import com.bumi.agropastura.dto.CoreOpsDtos.PenAnalyticsDto;
import com.bumi.agropastura.dto.CoreOpsDtos.PenHeatForecastWarningDto;
import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.modules.fauna.FaunaHeatIndexHelper;
import com.bumi.agropastura.engine.modules.fauna.FaunaStockingModule;
import com.bumi.agropastura.engine.modules.fauna.FaunaStockingModule.Group;
import com.bumi.agropastura.engine.modules.fauna.FaunaThiModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.entity.CalcConfigVersion;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.livestock.HerdProfileService;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.platform.ConfigResolver;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * Inputs and alert scope of the pen modules. Runs, write skipping and per-pen alert isolation are
 * {@link ModuleRunRecorder}'s. Advisory only: nothing here controls equipment.
 */
@Service
@RequiredArgsConstructor
public class FaunaAnalyticsService implements ModuleRunner {

    public static final String SUBJECT = "herd_pen";

    private final ModuleRunRecorder recorder;
    private final FaunaOccupancy occupancy;
    private final HerdProfileService profiles;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final FaunaRationTrigger rations;
    private final FarmMapper farms;
    private final ConfigResolver configResolver;
    private final Clock clock;

    @Override
    public String subjectType(String moduleKey) {
        return FaunaThiModule.KEY.equals(moduleKey) || FaunaStockingModule.KEY.equals(moduleKey) ? SUBJECT : null;
    }

    @Override
    public ModuleRunRecorder.Outcome run(String key, UUID farmId, UUID penId, LocalDate date, String idempotencyKey,
                                         UUID requestedBy) {
        boolean heat = FaunaThiModule.KEY.equals(key);
        boolean skipUnchanged = heat && requestedBy == null && idempotencyKey.startsWith("job:");
        return recorder.run(new ModuleRunRecorder.Request(key, farmId, SUBJECT, penId, date, idempotencyKey,
                requestedBy, false), day -> prepare(heat, farmId, penId, day), skipUnchanged);
    }

    private ModuleRunRecorder.Prepared prepare(boolean heat, UUID farmId, UUID penId, ModuleRunRecorder.Day day) {
        List<Map<String, Object>> pen = jdbc.queryForList(
                "select code, area_m2 from livestock_pens where id = ? and farm_id = ?", penId, farmId);
        if (pen.isEmpty()) throw new IllegalStateException("pen " + penId + " is not on farm " + farmId);
        String code = (String) pen.get(0).get("code");
        String moduleKey = heat ? FaunaThiModule.KEY : FaunaStockingModule.KEY;
        FaunaStockingModule.StockingConfig stockingCfg = heat ? null
                : FaunaStockingModule.StockingConfig.from(day.config().getConfig());
        boolean allowPorcine = isPorcineAllowed(farmId);
        List<Group> groups = new ArrayList<>();
        Set<String> broadWithoutProfile = new TreeSet<>();
        Map<String, String> speciesByProfileCode = new TreeMap<>();
        for (Group g : occupancy.occupants(farmId, penId, day.date())) {
            UUID gid = UUID.fromString(g.groupId());
            var prof = profiles.profileOn(farmId, gid, day.date());
            // colony / no-feed herds are not counted by head: never judged for heat or crowding
            if ("bee".equals(g.species()) || prof.map(p -> Boolean.FALSE.equals(p.usesFeed())).orElse(false)) {
                continue;
            }
            boolean isPig = "pig".equalsIgnoreCase(g.species())
                    || prof.map(p -> "PIG".equalsIgnoreCase(p.code())).orElse(false);
            if (heat && isPig && !allowPorcine) {
                continue;
            }
            if (prof.isPresent()) {
                var p = prof.get();
                if (p.calcModules() != null && !p.calcModules().contains(moduleKey)) {
                    continue;
                }
                day.ref("species_profile_version", p.versionId(), Map.of("code", p.code(), "groupId", g.groupId()));
                String tKey = !heat && stockingCfg.species().containsKey(p.code()) ? p.code() : null;
                groups.add(new Group(g.groupId(), g.code(), g.species(), g.headCount(), g.avgWeightKg(), tKey));
                if (heat) {
                    speciesByProfileCode.put(p.code(), g.species());
                }
            } else {
                groups.add(g);
                if (heat) {
                    broadWithoutProfile.add(g.species());
                }
            }
        }
        day.provenance().put("penCode", code);
        day.provenance().put("groups", groups.stream().map(g -> g.code() + " x" + g.headCount()).toList());

        TelemetryModule module;
        if (heat) {
            boolean sensorAttached = hasActiveClimateSensor(farmId, penId, day.start(), day.end());
            day.provenance().put("sensorAttached", sensorAttached);
            List<FaunaThiModule.HourSample> hourSamples = sensorAttached ? hours(farmId, penId, day) : List.of();
            module = new FaunaThiModule(new FaunaThiModule.ThiInput(
                    hourSamples,
                    broadWithoutProfile,
                    day.closed(),
                    FaunaThiModule.ThiConfig.from(day.config().getConfig()),
                    speciesByProfileCode,
                    sensorAttached));
        } else {
            BigDecimal area = (BigDecimal) pen.get(0).get("area_m2");
            module = new FaunaStockingModule(new FaunaStockingModule.StockingInput(
                    area == null ? null : area.doubleValue(), groups, stockingCfg));
        }
        // heat: a running day can only raise. Stocking is a snapshot of who is in the pen, so any run may clear it.
        return new ModuleRunRecorder.Prepared(module, new ModuleRunRecorder.AlertScope(null, true, heat, false,
                Set.of(), d -> withPen(d, penId, code), c -> SUBJECT + ":" + penId + ":" + c),
                // a finished heat day changes what its herds were expected to eat
                heat && day.closed() ? stored -> rations.penHeatDecided(farmId, penId, day.date()) : null);
    }

    private static AlertDraft withPen(AlertDraft d, UUID penId, String code) {
        Map<String, Object> details = new LinkedHashMap<>(d.details());
        details.put("penId", penId.toString());
        details.put("penCode", code);
        return new AlertDraft(d.code(), d.severity(), code + ": " + d.message(), details);
    }

    /** Every closed UTC hour of the local day; an hour without a measured value carries null. */
    private List<FaunaThiModule.HourSample> hours(UUID farmId, UUID penId, ModuleRunRecorder.Day day) {
        Map<Instant, Double> temp = new HashMap<>(), rh = new HashMap<>();
        List<Long> featureIds = new ArrayList<>();
        jdbc.query("""
                select id, channel, period_start, mean_value from telemetry_features
                where farm_id = ? and subject_type = 'herd_pen' and subject_id = ? and channel in ('temp_c', 'rh_pct')
                  and period_type = 'hour' and is_current and quality = 'measured' and mean_value is not null
                  and period_start >= ? and period_start < ?
                order by id""", rs -> {
            featureIds.add(rs.getLong("id"));
            ("temp_c".equals(rs.getString("channel")) ? temp : rh)
                    .put(rs.getTimestamp("period_start").toInstant(), rs.getDouble("mean_value"));
        }, farmId, penId, Timestamp.from(day.start()), Timestamp.from(day.end()));
        List<FaunaThiModule.HourSample> out = new ArrayList<>();
        for (Instant h = day.start(); !h.plus(Duration.ofHours(1)).isAfter(day.evalAt()); h = h.plus(Duration.ofHours(1))) {
            out.add(new FaunaThiModule.HourSample(h, temp.get(h), rh.get(h)));
        }
        day.provenance().put("featureIds", featureIds);
        day.provenance().put("closedHoursUntil", day.evalAt().toString());
        return out;
    }

    private boolean hasActiveClimateSensor(UUID farmId, UUID penId, Instant from, Instant to) {
        Integer n = jdbc.queryForObject("""
                select count(*) from device_attachments a
                join devices d on d.id = a.device_id and d.status = 'active'
                join device_type_versions v on v.id = d.device_type_version_id
                join device_types t on t.id = v.device_type_id and t.code = 'PEN_CLIMATE'
                where a.farm_id = ? and a.target_type = 'herd_pen' and a.target_id = ?
                  and a.valid_during && tstzrange(?, ?)""",
                Integer.class, farmId, penId, Timestamp.from(from), Timestamp.from(to));
        return n != null && n > 0;
    }

    private Set<UUID> currentlyAttachedClimatePens(UUID farmId, Instant now) {
        return new HashSet<>(jdbc.queryForList("""
                select distinct a.target_id from device_attachments a
                join devices d on d.id = a.device_id and d.status = 'active'
                join device_type_versions v on v.id = d.device_type_version_id
                join device_types t on t.id = v.device_type_id and t.code = 'PEN_CLIMATE'
                where a.farm_id = ? and a.target_type = 'herd_pen'
                  and a.valid_during && tstzrange(?, ?)""",
                UUID.class, farmId, Timestamp.from(now), Timestamp.from(now.plusMillis(1))));
    }

    private boolean isPorcineAllowed(UUID farmId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select halal_designated, allow_porcine from farms where id = ?", farmId);
        if (rows.isEmpty()) return false;
        boolean halal = Boolean.TRUE.equals(rows.get(0).get("halal_designated"));
        boolean allowPorcine = Boolean.TRUE.equals(rows.get(0).get("allow_porcine"));
        return !halal && allowPorcine;
    }

    private record CachedForecastRow(LocalDate forecastDate, OffsetDateTime fetchedAt,
                                     Double tempMaxC, Double rhMeanPct, Double rainMm) {}

    private List<CachedForecastRow> upcomingForecasts(UUID farmId, LocalDate from, LocalDate to) {
        return jdbc.query("""
                select forecast_date, fetched_at, temp_max_c, rh_mean_pct, rain_mm
                  from weather_forecasts
                 where farm_id = ? and forecast_date between ? and ?
                 order by forecast_date asc""",
                (rs, i) -> {
                    BigDecimal tMax = rs.getBigDecimal("temp_max_c");
                    BigDecimal rh = rs.getBigDecimal("rh_mean_pct");
                    BigDecimal rain = rs.getBigDecimal("rain_mm");
                    Timestamp fetched = rs.getTimestamp("fetched_at");
                    return new CachedForecastRow(
                            rs.getObject("forecast_date", LocalDate.class),
                            fetched == null ? null : fetched.toInstant().atOffset(java.time.ZoneOffset.UTC),
                            tMax == null ? null : tMax.doubleValue(),
                            rh == null ? null : rh.doubleValue(),
                            rain == null ? null : rain.doubleValue());
                }, farmId, from, to);
    }

    private PenHeatForecastWarningDto worstForecastWarning(UUID farmId, UUID penId, LocalDate today, Instant now,
                                                           boolean allowPorcine, FaunaThiModule.ThiConfig thiConfig,
                                                           List<CachedForecastRow> forecasts) {
        if (thiConfig == null || forecasts.isEmpty()) return null;
        Set<String> broadWithoutProfile = new TreeSet<>();
        Map<String, String> speciesByProfile = new TreeMap<>();
        Set<String> displaySpecies = new TreeSet<>();
        for (Group g : occupancy.occupants(farmId, penId, today)) {
            UUID gid = UUID.fromString(g.groupId());
            var prof = profiles.profileOn(farmId, gid, today);
            if ("bee".equals(g.species()) || prof.map(p -> Boolean.FALSE.equals(p.usesFeed())).orElse(false)) {
                continue;
            }
            if (prof.isPresent()) {
                var p = prof.get();
                if (p.calcModules() != null && !p.calcModules().contains(FaunaThiModule.KEY)) {
                    continue;
                }
                if ("PIG".equalsIgnoreCase(p.code()) && !allowPorcine) continue;
                speciesByProfile.put(p.code(), g.species());
                displaySpecies.add(p.code());
            } else {
                if ("pig".equalsIgnoreCase(g.species()) && !allowPorcine) continue;
                broadWithoutProfile.add(g.species());
                displaySpecies.add(g.species());
            }
        }
        if (displaySpecies.isEmpty()) return null;
        var resolved = FaunaHeatIndexHelper.resolveThresholds(broadWithoutProfile, speciesByProfile, thiConfig);
        if (resolved.thresholds() == null) return null;

        FaunaHeatIndexHelper.ForecastWarning best = null;
        for (CachedForecastRow f : forecasts) {
            var outcome = FaunaHeatIndexHelper.evaluateForecast(new FaunaHeatIndexHelper.ForecastInput(
                    f.forecastDate(), f.tempMaxC(), f.rhMeanPct(), f.rainMm(), f.fetchedAt(), now,
                    FaunaHeatIndexHelper.DEFAULT_FORECAST_MAX_AGE, resolved.thresholds(), displaySpecies,
                    resolved.isPlaceholder(), allowPorcine));
            var w = outcome.warning();
            if (w == null) continue;
            if (best == null
                    || ("CRITICAL".equals(w.severity()) && !"CRITICAL".equals(best.severity()))
                    || (w.severity().equals(best.severity()) && w.projectedThi() > best.projectedThi())) {
                best = w;
            }
        }
        if (best == null) return null;
        return new PenHeatForecastWarningDto(best.forecastDate(), best.code(), best.severity(),
                best.projectedThi(), best.heatIndexC(), best.tempMaxC(), best.rhMeanPct(), best.rainMm(),
                best.thresholdThi(), best.isPlaceholder(), best.species());
    }

    // ------------------------------------------------------------------ read

    private record Latest(UUID runId, LocalDate date, String status, JsonNode outputs) {}

    /** Every pen of the farm with the newest result of each pen module, for the trace drawer. */
    public List<PenAnalyticsDto> analytics(UUID farmId) {
        return analytics(farmId, farms.selectById(farmId));
    }

    /** Variant reusing an already-loaded {@link Farm} row to avoid a redundant lookup. */
    public List<PenAnalyticsDto> analytics(Farm farm) {
        if (farm == null) return List.of();
        return analytics(farm.getId(), farm);
    }

    private List<PenAnalyticsDto> analytics(UUID farmId, Farm farm) {
        Instant now = clock.instant();
        ZoneId tz = farm == null || farm.getTimezone() == null ? ZoneId.of("UTC") : ZoneId.of(farm.getTimezone());
        LocalDate today = now.atZone(tz).toLocalDate();
        boolean allowPorcine = isPorcineAllowed(farmId);
        Set<UUID> attachedPens = currentlyAttachedClimatePens(farmId, now);
        List<CachedForecastRow> forecasts = upcomingForecasts(farmId, today.plusDays(1), today.plusDays(2));
        FaunaThiModule.ThiConfig thiCfg = null;
        if (farm != null && !forecasts.isEmpty()) {
            try {
                CalcConfigVersion cfg = configResolver.resolve(FaunaThiModule.KEY, today, farm.getOrganizationId());
                thiCfg = FaunaThiModule.ThiConfig.from(cfg.getConfig());
            } catch (RuntimeException ignored) {
                thiCfg = null;
            }
        }
        final FaunaThiModule.ThiConfig activeThiCfg = thiCfg;

        Map<String, Latest> latest = new HashMap<>();
        jdbc.query("""
                select distinct on (r.subject_id, r.module_key)
                       r.subject_id, r.module_key, r.run_id, c.calc_date, r.acceptance_status, r.outputs::text as outputs
                  from calculation_results r join calculation_runs c on c.id = r.run_id
                 where r.farm_id = ? and r.subject_type = 'herd_pen'
                 order by r.subject_id, r.module_key, r.period_start desc, r.created_at desc""", rs -> {
            latest.put(rs.getString("subject_id") + rs.getString("module_key"), new Latest(
                    rs.getObject("run_id", UUID.class), rs.getObject("calc_date", LocalDate.class),
                    rs.getString("acceptance_status"), tree(rs.getString("outputs"))));
        }, farmId);
        return jdbc.query("select id, code, name, area_m2 from livestock_pens where farm_id = ? order by code",
                (rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    Latest t = latest.get(id + FaunaThiModule.KEY), s = latest.get(id + FaunaStockingModule.KEY);
                    PenHeatForecastWarningDto warn = worstForecastWarning(
                            farmId, id, today, now, allowPorcine, activeThiCfg, forecasts);
                    return new PenAnalyticsDto(id, rs.getString("code"), rs.getString("name"),
                            rs.getBigDecimal("area_m2"),
                            t == null ? null : new FaunaThiSummary(t.runId(), t.date(), t.status(),
                                    number(t, "maxThi"), number(t, "meanThi"), whole(t, "hoursMild"),
                                    whole(t, "hoursCritical")),
                            s == null ? null : new FaunaStockingSummary(s.runId(), s.date(), s.status(),
                                    whole(s, "totalHeads"), number(s, "utilizationRatio")),
                            attachedPens.contains(id),
                            warn);
                }, farmId);
    }

    private JsonNode tree(String text) {
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("stored outputs are not JSON", e);
        }
    }

    private static Double number(Latest l, String key) {
        return l.outputs().hasNonNull(key) ? l.outputs().get(key).asDouble() : null;
    }

    private static Integer whole(Latest l, String key) {
        return l.outputs().hasNonNull(key) ? l.outputs().get(key).asInt() : null;
    }
}
