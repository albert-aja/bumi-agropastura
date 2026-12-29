package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.CoreOpsDtos.FaunaStockingSummary;
import com.bumi.agropastura.dto.CoreOpsDtos.FaunaThiSummary;
import com.bumi.agropastura.dto.CoreOpsDtos.PenAnalyticsDto;
import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.modules.fauna.FaunaStockingModule;
import com.bumi.agropastura.engine.modules.fauna.FaunaStockingModule.Group;
import com.bumi.agropastura.engine.modules.fauna.FaunaThiModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.livestock.HerdProfileService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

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
        List<Group> groups = new ArrayList<>();
        for (Group g : occupancy.occupants(farmId, penId, day.date())) {
            UUID gid = UUID.fromString(g.groupId());
            var prof = profiles.profileOn(farmId, gid, day.date());
            // colony / no-feed herds are not counted by head: never judged for heat or crowding
            if ("bee".equals(g.species()) || prof.map(p -> Boolean.FALSE.equals(p.usesFeed())).orElse(false)) {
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
            } else {
                groups.add(g);
            }
        }
        day.provenance().put("penCode", code);
        day.provenance().put("groups", groups.stream().map(g -> g.code() + " x" + g.headCount()).toList());

        TelemetryModule module;
        if (heat) {
            module = new FaunaThiModule(new FaunaThiModule.ThiInput(hours(farmId, penId, day),
                    groups.stream().map(Group::species).collect(Collectors.toSet()), day.closed(),
                    FaunaThiModule.ThiConfig.from(day.config().getConfig())));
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

    // ------------------------------------------------------------------ read

    private record Latest(UUID runId, LocalDate date, String status, JsonNode outputs) {}

    /** Every pen of the farm with the newest result of each pen module, for the trace drawer. */
    public List<PenAnalyticsDto> analytics(UUID farmId) {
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
                    return new PenAnalyticsDto(id, rs.getString("code"), rs.getString("name"),
                            rs.getBigDecimal("area_m2"),
                            t == null ? null : new FaunaThiSummary(t.runId(), t.date(), t.status(),
                                    number(t, "maxThi"), number(t, "meanThi"), whole(t, "hoursMild"),
                                    whole(t, "hoursCritical")),
                            s == null ? null : new FaunaStockingSummary(s.runId(), s.date(), s.status(),
                                    whole(s, "totalHeads"), number(s, "utilizationRatio")));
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
