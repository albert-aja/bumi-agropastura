package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.engine.modules.flora.FloraNpkModule;
import com.bumi.agropastura.engine.modules.flora.FloraNpkModule.Anchor;
import com.bumi.agropastura.engine.modules.flora.FloraNpkModule.Application;
import com.bumi.agropastura.engine.modules.flora.FloraNpkModule.NpkInput;
import com.bumi.agropastura.engine.modules.flora.FloraNpkModule.Pools;
import com.bumi.agropastura.entity.Batch;
import com.bumi.agropastura.entity.CalcJob;
import com.bumi.agropastura.entity.WaterBalanceSnapshot;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.mapper.BatchMapper;
import com.bumi.agropastura.mapper.WaterBalanceSnapshotMapper;
import com.bumi.agropastura.mapper.ZoneMapper;
import com.bumi.agropastura.platform.jobs.NutrientCascade;
import com.bumi.agropastura.service.ModuleRunRecorder.AlertScope;
import com.bumi.agropastura.service.ModuleRunRecorder.Day;
import com.bumi.agropastura.service.ModuleRunRecorder.Prepared;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Loads the inputs of one zone and day for {@link FloraNpkModule}. */
@Service
@RequiredArgsConstructor
public class FloraNpkService implements ModuleRunner {

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private final ModuleRunRecorder recorder;
    private final ZoneMapper zones;
    private final BatchMapper batches;
    private final WaterBalanceSnapshotMapper snapshots;
    private final NutrientCascade cascade;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    @Override
    public String subjectType(String moduleKey) {
        return FloraNpkModule.KEY.equals(moduleKey) ? "zone" : null;
    }

    @Override
    public ModuleRunRecorder.Outcome run(String key, UUID farmId, UUID zoneId, LocalDate date, String idempotencyKey,
                                         UUID requestedBy) {
        return recorder.run(new ModuleRunRecorder.Request(key, farmId, "zone", zoneId, date, idempotencyKey, requestedBy,
                false), day -> prepare(farmId, zoneId, day));
    }

    @Override
    public Object beforeJob(CalcJob job) {
        return cascade.carried(job);
    }

    @Override
    public void afterJob(CalcJob job, ModuleRunRecorder.Outcome outcome, Object before) {
        cascade.afterRun(job, outcome, before);
    }

    private Prepared prepare(UUID farmId, UUID zoneId, Day day) {
        Zone zone = zones.selectById(zoneId);
        if (zone == null || !farmId.equals(zone.getFarmId()))
            throw new IllegalStateException("zone " + zoneId + " is not on farm " + farmId);
        LocalDate date = day.date();
        double hectares = zone.getAreaM2().doubleValue() / 10_000;

        Pools prior = null;
        LocalDate priorDate = null;
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id, period_start, outputs::text as outputs from calculation_results
                where module_key = ? and subject_type = 'zone' and subject_id = ? and is_latest_accepted
                  and period_start < ? order by period_start desc limit 1""",
                FloraNpkModule.KEY, zoneId, Timestamp.from(day.start()));
        if (!rows.isEmpty()) {
            Map<String, Object> out = parse((String) rows.get(0).get("outputs"));
            prior = new Pools(number(out, "nCloseKgHa"), number(out, "pCloseKgHa"), number(out, "kCloseKgHa"),
                    number(out, "nOrgCloseKgHa"));
            priorDate = ((Timestamp) rows.get(0).get("period_start")).toInstant().atZone(day.tz()).toLocalDate();
            day.ref("prior_result", (UUID) rows.get(0).get("id"), Map.of("date", priorDate.toString()));
        }

        Anchor n = anchor(day, zoneId, "available_n_kg_ha", "availableN", false);
        Anchor p = anchor(day, zoneId, "available_p_kg_ha", "availableP", true);
        Anchor k = anchor(day, zoneId, "available_k_kg_ha", "availableK", true);
        Anchor org = anchor(day, zoneId, "organic_n_kg_ha", "organicN", false);

        double[] credit = new double[3];
        jdbc.query("select id, allocated_n_kg, allocated_p_kg, allocated_k_kg from fertilizer_credit_zone_allocations "
                + "where zone_id = ? and credit_date = ? order by id", rs -> {
            credit[0] += rs.getDouble("allocated_n_kg") / hectares;
            credit[1] += rs.getDouble("allocated_p_kg") / hectares;
            credit[2] += rs.getDouble("allocated_k_kg") / hectares;
            day.ref("nutrient_credit_allocation", rs.getObject("id", UUID.class), Map.of("date", date.toString()));
        }, zoneId, date);

        List<Application> applications = jdbc.query("select * from zone_nutrient_applications where zone_id = ? "
                + "and applied_date = ? and not is_voided order by created_at, id", (rs, i) -> {
            day.ref("nutrient_application", rs.getObject("id", UUID.class), Map.of("date", date.toString()));
            return new Application(rs.getDouble("n_kg"), rs.getDouble("p_kg"), rs.getDouble("k_kg"),
                    rs.getString("pk_basis"), rs.getDouble("elemental_n_kg_ha"), rs.getDouble("elemental_p_kg_ha"),
                    rs.getDouble("elemental_k_kg_ha"));
        }, zoneId, date);

        Batch batch = batches.selectOne(new LambdaQueryWrapper<Batch>()
                .eq(Batch::getZoneId, zoneId).eq(Batch::getSubareaKey, "").eq(Batch::getStatus, "active")
                .le(Batch::getStartDate, date).and(w -> w.isNull(Batch::getEndDate).or().gt(Batch::getEndDate, date)));
        String crop = null, stage = null;
        if (batch != null) {
            crop = jdbc.queryForObject("select p.code from crop_profile_versions v join crop_profiles p "
                    + "on p.id = v.crop_profile_id where v.id = ?", String.class, batch.getCropProfileVersionId());
            stage = batch.getStage();
            day.ref("batch", batch.getId(), Map.of("stage", stage));
        }

        WaterBalanceSnapshot water = snapshots.selectOne(new LambdaQueryWrapper<WaterBalanceSnapshot>()
                .eq(WaterBalanceSnapshot::getZoneId, zoneId).eq(WaterBalanceSnapshot::getSnapshotDate, date)
                .eq(WaterBalanceSnapshot::getIsLatestAccepted, true));
        Double drainage = null, closingWater = null;
        if (water != null) {
            drainage = water.getOutputs() == null ? null : number(water.getOutputs(), "drainageMm");
            closingWater = water.getClosingMm() == null ? null : water.getClosingMm().doubleValue();
            day.ref("water_balance_snapshot", water.getId(), Map.of("date", date.toString()));
        }

        return new Prepared(new FloraNpkModule(new NpkInput(date, prior, priorDate, n, p, k, org,
                new Pools(credit[0], credit[1], credit[2], null), applications, crop, stage, drainage, closingWater,
                day.config().getConfig())), AlertScope.zone(zoneId, true), null);
    }

    /** The latest soil test on or before the day that measured this nutrient ({@code column} is one of ours). */
    private Anchor anchor(Day day, UUID zoneId, String column, String enteredKey, boolean phosphorusOrPotassium) {
        return jdbc.query("select id, sample_date, " + column + " as value, quality, input_unit, pk_basis, "
                + "raw_input::text as raw from soil_tests where zone_id = ? and sample_date <= ? and " + column
                + " is not null order by sample_date desc, seq desc limit 1", (rs, i) -> {
            LocalDate sampled = rs.getObject("sample_date", LocalDate.class);
            Map<String, Object> raw = new LinkedHashMap<>();
            String text = rs.getString("raw");
            if (text != null && parse(text).get(enteredKey) instanceof Number entered) {
                raw.put(enteredKey, entered);
                raw.put("unit", rs.getString("input_unit")
                        + (phosphorusOrPotassium ? " " + rs.getString("pk_basis") : ""));
            }
            BigDecimal value = rs.getBigDecimal("value");
            day.ref("soil_test", rs.getObject("id", UUID.class), Map.of("sampleDate", sampled.toString(), "nutrient", enteredKey));
            return new Anchor(value.doubleValue(), sampled, rs.getString("quality"), raw);
        }, zoneId, day.date()).stream().findFirst().orElse(null);
    }

    private Map<String, Object> parse(String text) {
        try {
            return json.readValue(text, MAP);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("stored JSON is not an object", e);
        }
    }

    private static Double number(Map<String, Object> m, String key) {
        return m.get(key) instanceof Number n ? n.doubleValue() : null;
    }
}
