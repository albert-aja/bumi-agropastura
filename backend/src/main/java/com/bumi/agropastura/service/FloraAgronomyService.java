package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.FloraAgronomyDtos.DiseaseSummaryDto;
import com.bumi.agropastura.dto.FloraAgronomyDtos.GddSummaryDto;
import com.bumi.agropastura.dto.FloraAgronomyDtos.VpdSummaryDto;
import com.bumi.agropastura.dto.FloraAgronomyDtos.YieldSummaryDto;
import com.bumi.agropastura.dto.FloraAgronomyDtos.ZoneAgronomyDto;
import com.bumi.agropastura.engine.modules.flora.FloraDiseaseModule;
import com.bumi.agropastura.engine.modules.flora.FloraGddModule;
import com.bumi.agropastura.engine.modules.flora.FloraVpdModule;
import com.bumi.agropastura.engine.modules.flora.FloraYieldModule;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.milestones.MilestoneDtos.MilestoneEstimateDto;
import com.bumi.agropastura.milestones.MilestoneEstimatorService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Reads latest F4 agronomy calculation results for a zone and its active whole-zone batch. */
@Service
@RequiredArgsConstructor
public class FloraAgronomyService {

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final MilestoneEstimatorService milestones;
    private final FarmMapper farms;

    public ZoneAgronomyDto summary(Zone zone) {
        UUID batchId = jdbc.query(
                "select id from batches where zone_id = ? and subarea_key = '' and status = 'active'"
                        + " order by start_date desc limit 1",
                (rs, i) -> rs.getObject(1, UUID.class), zone.getId())
                .stream().findFirst().orElse(null);

        boolean placeholder = Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from crop_agronomy_param_versions where is_placeholder)",
                Boolean.class));

        LocalDate today = farmToday(zone.getFarmId());
        GddSummaryDto gdd = batchId == null ? null : readGdd(zone.getFarmId(), batchId, today);
        VpdSummaryDto vpd = readVpd(zone.getId());
        DiseaseSummaryDto disease = readDisease(zone.getId());
        YieldSummaryDto yield = batchId == null ? readMissingYieldV2() : readYield(batchId);

        return new ZoneAgronomyDto(zone.getId(), batchId, placeholder, gdd, vpd, disease, yield);
    }

    private LocalDate farmToday(UUID farmId) {
        Farm farm = farms.selectById(farmId);
        ZoneId tz = (farm != null && farm.getTimezone() != null && !farm.getTimezone().isBlank())
                ? ZoneId.of(farm.getTimezone())
                : ZoneId.of("Asia/Jakarta");
        return LocalDate.now(tz);
    }

    private Map<String, Object> latestRow(String moduleKey, String subjectType, UUID subjectId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select run_id, period_start, acceptance_status, outputs::text as outputs,
                       flags::text as flags, completeness::text as completeness
                  from calculation_results
                 where module_key = ? and subject_type = ? and subject_id = ?
                 order by is_latest_accepted desc, period_start desc, created_at desc
                 limit 1
                """, moduleKey, subjectType, subjectId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private GddSummaryDto readGdd(UUID farmId, UUID batchId, LocalDate today) {
        Map<String, Object> row = latestRow(FloraGddModule.KEY, FloraGddModule.SUBJECT, batchId);
        if (row == null) return null;
        Map<String, Object> out = parse((String) row.get("outputs"));
        Map<String, Object> fl = parse((String) row.get("flags"));
        Map<String, Object> cp = parse((String) row.get("completeness"));
        BigDecimal gddCum = decimal(out.get("gddCum"));
        Double targetGdd = out.get("targetGdd") instanceof Number n ? n.doubleValue() : null;
        BigDecimal remainingGdd = decimal(out.get("remainingGdd"));
        if (remainingGdd == null && targetGdd != null && gddCum != null) {
            remainingGdd = BigDecimal.valueOf(Math.max(0.0, targetGdd - gddCum.doubleValue()))
                    .setScale(2, java.math.RoundingMode.HALF_UP);
        }
        boolean skipped = Boolean.TRUE.equals(out.get("skipped"));
        boolean incomplete = "incomplete".equals(row.get("acceptance_status"));
        LocalDate estHarvest = null;
        if (!skipped && !incomplete) {
            MilestoneEstimateDto est = milestones.estimateForBatch(farmId, batchId, today);
            if (est != null) {
                estHarvest = est.estimatedDate();
            }
        }
        return new GddSummaryDto(
                (UUID) row.get("run_id"),
                localDate(row.get("period_start")),
                skipped,
                incomplete,
                decimal(out.get("gddDay")),
                gddCum,
                targetGdd,
                remainingGdd,
                estHarvest,
                strings(fl.get("alertCodes")),
                strings(cp.get("missing")));
    }

    private VpdSummaryDto readVpd(UUID zoneId) {
        Map<String, Object> row = latestRow(FloraVpdModule.KEY, FloraVpdModule.SUBJECT, zoneId);
        if (row == null) return null;
        Map<String, Object> out = parse((String) row.get("outputs"));
        Map<String, Object> fl = parse((String) row.get("flags"));
        Map<String, Object> cp = parse((String) row.get("completeness"));
        return new VpdSummaryDto(
                (UUID) row.get("run_id"),
                localDate(row.get("period_start")),
                "incomplete".equals(row.get("acceptance_status")),
                decimal(out.get("esKpa")),
                decimal(out.get("eaKpa")),
                decimal(out.get("vpdKpa")),
                cp.get("resultQuality") instanceof String s ? s : null,
                strings(fl.get("alertCodes")),
                strings(cp.get("missing")));
    }

    private DiseaseSummaryDto readDisease(UUID zoneId) {
        Map<String, Object> row = latestRow(FloraDiseaseModule.KEY, FloraDiseaseModule.SUBJECT, zoneId);
        if (row == null) return null;
        Map<String, Object> out = parse((String) row.get("outputs"));
        Map<String, Object> fl = parse((String) row.get("flags"));
        Map<String, Object> cp = parse((String) row.get("completeness"));
        return new DiseaseSummaryDto(
                (UUID) row.get("run_id"),
                localDate(row.get("period_start")),
                Boolean.TRUE.equals(out.get("skipped")),
                "incomplete".equals(row.get("acceptance_status")),
                out.get("profileCode") instanceof String s ? s : null,
                decimal(out.get("riskIndex")),
                out.get("wetHours") instanceof Number n ? n.intValue() : null,
                out.get("validHours") instanceof Number n ? n.intValue() : null,
                strings(fl.get("alertCodes")),
                strings(cp.get("missing")));
    }

    private YieldSummaryDto readYield(UUID batchId) {
        Map<String, Object> row = latestRow(FloraYieldModule.KEY, FloraYieldModule.SUBJECT, batchId);
        if (row == null) return readMissingYieldV2();
        Map<String, Object> out = parse((String) row.get("outputs"));
        Map<String, Object> fl = parse((String) row.get("flags"));
        Map<String, Object> cp = parse((String) row.get("completeness"));
        return new YieldSummaryDto(
                (UUID) row.get("run_id"),
                localDate(row.get("period_start")),
                "incomplete".equals(row.get("acceptance_status")),
                decimal(out.get("relativeYieldRatio")),
                decimal(out.get("forecastYieldKgHa")),
                decimal(out.get("forecastTotalYieldKg")),
                decimal(out.get("heatPenaltyFraction")),
                strings(fl.get("alertCodes")),
                strings(cp.get("missing")));
    }

    private static YieldSummaryDto readMissingYieldV2() {
        return new YieldSummaryDto(null, null, true, null, null, null, null,
                List.of(), List.of(FloraYieldModule.MISSING_WB_V2));
    }

    private Map<String, Object> parse(String raw) {
        if (raw == null || raw.isBlank()) return Map.of();
        try {
            return json.readValue(raw, MAP);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private static LocalDate localDate(Object ts) {
        return ts instanceof Timestamp t ? t.toInstant().atZone(java.time.ZoneOffset.UTC).toLocalDate() : null;
    }

    private static BigDecimal decimal(Object v) {
        if (v instanceof BigDecimal bd) return bd;
        if (v instanceof Number n) {
            double d = n.doubleValue();
            return Double.isFinite(d) ? BigDecimal.valueOf(d) : null;
        }
        return null;
    }

    private static List<String> strings(Object v) {
        if (!(v instanceof List<?> list)) return List.of();
        List<String> out = new ArrayList<>();
        for (Object item : list) {
            if (item != null) out.add(item.toString());
        }
        return List.copyOf(out);
    }
}
