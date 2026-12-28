package com.bumi.agropastura.fertilizer;

import com.bumi.agropastura.engine.modules.circular.CircularCompostModule;
import com.bumi.agropastura.engine.modules.circular.CircularCompostModule.*;
import com.bumi.agropastura.engine.modules.flora.NutrientUnitConverter;
import com.bumi.agropastura.fertilizer.CircularCompostDtos.CircularCompostAnalysisDto;
import com.bumi.agropastura.service.ModuleRunRecorder;
import com.bumi.agropastura.service.ModuleRunner;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/**
 * Advisory circular.compost@1 runner & query service over existing fertilizer_batches,
 * fertilizer_bom_lines, manure_lots, and fertilizer_qa_logs.
 * Boundary rule: NEVER posts a second nutrient credit to blocks/zones.
 */
@Service
@RequiredArgsConstructor
public class CircularCompostService implements ModuleRunner {

    private final ModuleRunRecorder recorder;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    @Override
    public String subjectType(String moduleKey) {
        return CircularCompostModule.KEY.equals(moduleKey) ? CircularCompostModule.SUBJECT : null;
    }

    @Override
    public ModuleRunRecorder.Outcome run(String key, UUID farmId, UUID batchId, LocalDate date,
                                         String idempotencyKey, UUID requestedBy) {
        return recorder.run(
                new ModuleRunRecorder.Request(key, farmId, CircularCompostModule.SUBJECT, batchId, date,
                        idempotencyKey, requestedBy, false),
                day -> prepare(farmId, batchId, day));
    }

    public CircularCompostAnalysisDto analysis(UUID farmId, UUID batchId) {
        requireBatch(farmId, batchId);
        Map<String, Object> cfg = loadLatestConfig();
        boolean placeholder = Boolean.TRUE.equals(cfg.get("__placeholder"));
        CompostInput in = buildInput(farmId, batchId, cfg, null);
        CompostOutput out = CircularCompostModule.compute(in);
        UUID runId = jdbc.query(
                "select run_id from calculation_results"
                        + " where module_key = ? and subject_type = ? and subject_id = ?"
                        + " order by is_latest_accepted desc, period_start desc, created_at desc limit 1",
                (rs, i) -> rs.getObject(1, UUID.class),
                CircularCompostModule.KEY, CircularCompostModule.SUBJECT, batchId)
                .stream().findFirst().orElse(null);

        return new CircularCompostAnalysisDto(
                batchId, runId, out.totalMassKg(),
                out.inputNKg(), out.inputPKg(), out.inputKKg(),
                out.curedNKg(), out.curedPKg(), out.curedKKg(),
                out.estNPct(), out.estPPct(), out.estKPct(),
                out.nOrgAfterFieldLossKg(), out.blendedCnRatio(), out.meanMoisturePct(),
                out.thermophilicDays(), out.thermophilicOk(), out.estimated(),
                out.flags(), out.incomplete(), out.missing(), placeholder);
    }

    public ModuleRunRecorder.Outcome runToday(UUID farmId, UUID batchId, UUID user) {
        requireBatch(farmId, batchId);
        String tz = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(tz == null ? "Asia/Jakarta" : tz)));
        return run(CircularCompostModule.KEY, farmId, batchId, today,
                "compost:" + batchId + ":" + today + ":" + clock.instant().toEpochMilli(), user);
    }

    private ModuleRunRecorder.Prepared prepare(UUID farmId, UUID batchId, ModuleRunRecorder.Day day) {
        requireBatch(farmId, batchId);
        day.ref("fertilizer_batch", batchId, Map.of());
        CompostInput in = buildInput(farmId, batchId, day.config().getConfig(), day);
        return new ModuleRunRecorder.Prepared(
                new CircularCompostModule(in),
                new ModuleRunRecorder.AlertScope(null, false, false, false, Set.of(),
                        d -> d, code -> CircularCompostModule.SUBJECT + ":" + batchId + ":" + code),
                null);
    }

    private CompostInput buildInput(UUID farmId, UUID batchId, Map<String, Object> cfg, ModuleRunRecorder.Day day) {
        List<BomFeedLine> lines = jdbc.query("""
                select b.id, b.source_kind, b.feedstock_type, b.quantity,
                       b.n_pct, b.p_pct, b.k_pct, b.cn_ratio, b.moisture_pct,
                       m.id as manure_lot_id, m.n_pct as m_n_pct, m.p_pct as m_p_pct, m.k_pct as m_k_pct
                  from fertilizer_bom_lines b
                  left join manure_lots m on m.trace_lot_id = b.source_trace_lot_id and m.farm_id = b.farm_id
                 where b.farm_id = ? and b.batch_id = ?
                 order by b.id
                """, (rs, i) -> {
            UUID lineId = rs.getObject("id", UUID.class);
            UUID manureLotId = rs.getObject("manure_lot_id", UUID.class);
            if (day != null && manureLotId != null) {
                day.ref("manure_lot", manureLotId, Map.of());
            }
            Double n = num(rs.getObject("m_n_pct"));
            Double p = num(rs.getObject("m_p_pct"));
            Double k = num(rs.getObject("m_k_pct"));
            if (n == null) n = num(rs.getObject("n_pct"));
            if (p == null) p = num(rs.getObject("p_pct"));
            if (k == null) k = num(rs.getObject("k_pct"));
            // Treat all-zero on an internal manure/residue line with a feedstock default as unmeasured (null),
            // so the engine can apply explicit feedstock estimation instead of silent 0.
            String feedstock = rs.getString("feedstock_type");
            if (feedstock != null && n != null && p != null && k != null
                    && n == 0.0 && p == 0.0 && k == 0.0) {
                n = null;
                p = null;
                k = null;
            }
            return new BomFeedLine(
                    lineId.toString(),
                    rs.getString("source_kind"),
                    feedstock,
                    num(rs.getObject("quantity")),
                    n, p, k, NutrientUnitConverter.ELEMENT,
                    num(rs.getObject("cn_ratio")),
                    num(rs.getObject("moisture_pct")));
        }, farmId, batchId);

        List<QaSample> qaLogs = jdbc.query("""
                select id, logged_on, temperature_c, moisture_pct, cn_ratio
                  from fertilizer_qa_logs
                 where farm_id = ? and batch_id = ?
                 order by logged_on, created_at
                """, (rs, i) -> {
            if (day != null) {
                day.ref("fertilizer_qa_log", rs.getObject("id", UUID.class), Map.of());
            }
            Date d = rs.getDate("logged_on");
            return new QaSample(
                    d == null ? null : d.toLocalDate(),
                    num(rs.getObject("temperature_c")),
                    num(rs.getObject("moisture_pct")),
                    num(rs.getObject("cn_ratio")));
        }, farmId, batchId);

        Map<String, FeedstockDefault> defaults = new LinkedHashMap<>();
        Object rawDefaults = cfg.get("feedstock_defaults");
        if (rawDefaults instanceof Map<?, ?> m) {
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (e.getValue() instanceof Map<?, ?> fm) {
                    defaults.put(String.valueOf(e.getKey()), new FeedstockDefault(
                            numOr(fm.get("n_pct"), 0.0),
                            numOr(fm.get("p_pct"), 0.0),
                            numOr(fm.get("k_pct"), 0.0),
                            num(fm.get("cn_ratio"))));
                }
            }
        }

        return new CompostInput(
                numOr(cfg.get("volatilization_n_loss_fraction"), 0.25),
                numOr(cfg.get("thermophilic_min_temp_c"), 55.0),
                (int) numOr(cfg.get("thermophilic_min_days"), 3),
                numOr(cfg.get("cn_target_min"), 15.0),
                numOr(cfg.get("cn_target_max"), 35.0),
                numOr(cfg.get("moisture_min_pct"), 40.0),
                numOr(cfg.get("moisture_max_pct"), 65.0),
                numOr(cfg.get("n_field_volatilization_loss"), 0.15),
                defaults,
                lines,
                qaLogs);
    }

    private void requireBatch(UUID farmId, UUID batchId) {
        if (jdbc.queryForList("select 1 from fertilizer_batches where id = ? and farm_id = ?", batchId, farmId).isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
    }

    private Map<String, Object> loadLatestConfig() {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select config::text as config_text, notes
                  from calc_config_versions
                 where module = ? and organization_id is null
                 order by effective_from desc, version desc limit 1
                """, CircularCompostModule.KEY);
        if (rows.isEmpty()) return Map.of();
        String raw = rows.get(0).get("config_text") == null ? null : String.valueOf(rows.get(0).get("config_text"));
        String notes = rows.get(0).get("notes") == null ? "" : String.valueOf(rows.get(0).get("notes"));
        Map<String, Object> out = new LinkedHashMap<>();
        if (raw != null && !raw.isBlank()) {
            try {
                out.putAll(json.readValue(raw, new TypeReference<Map<String, Object>>() {}));
            } catch (Exception ignored) {
                // leave empty; module will flag incomplete rather than guessing 0
            }
        }
        out.put("__placeholder", notes.toLowerCase().contains("placeholder") || notes.toLowerCase().contains("pending"));
        return out;
    }

    private static Double num(Object v) {
        if (v instanceof BigDecimal bd) return bd.doubleValue();
        if (v instanceof Number n) return Double.isFinite(n.doubleValue()) ? n.doubleValue() : null;
        return null;
    }

    private static double numOr(Object v, double fallback) {
        Double d = num(v);
        return d == null ? fallback : d;
    }
}
