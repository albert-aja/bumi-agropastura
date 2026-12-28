package com.bumi.agropastura;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Real-database smoke test: UUID binding, jsonb round-trip, generated daterange column, DB triggers.
 * Skipped unless BUMI_IT_DB_URL (jdbc url incl. ?stringtype=unspecified), BUMI_IT_DB_USER, BUMI_IT_DB_PASSWORD are set.
 * Run against a scratch database that has supabase/migrations/001_v1_schema.sql applied. Rolls back.
 */
@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class MapperSmokeTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired SoilProfileVersionMapper soilV;
    @Autowired CropProfileVersionMapper cropV;
    @Autowired CalcConfigVersionMapper cfg;
    @Autowired OrganizationMapper orgs;
    @Autowired FarmMapper farms;
    @Autowired ZoneMapper zones;
    @Autowired BatchMapper batches;
    @Autowired FieldReadingMapper readings;
    @Autowired CalculationRunMapper runs;
    @Autowired WaterBalanceSnapshotMapper snaps;
    @Autowired AnomalyAlertMapper alerts;
    @Autowired AlertTransitionMapper transitions;

    @Test
    void seedProfiles_readWithJsonbAndNumerics() {
        List<SoilProfileVersion> soils = soilV.selectList(null);
        assertEquals(8, soils.size()); // 3 dev seed + 5 Indonesian soils from 086
        assertNotNull(soils.get(0).getId());
        assertTrue(soils.get(0).getFieldCapacityMm().compareTo(BigDecimal.ZERO) > 0);
        CropProfileVersion crop = cropV.selectList(null).get(0);
        assertInstanceOf(Map.class, crop.getParams().get("stages"));
        assertEquals("water_balance", cfg.selectList(null).get(0).getModule());
    }

    @Test
    void writePath_batchReading_run_snapshot_alert() {
        Organization o = new Organization(); o.setName("t"); orgs.insert(o);
        Farm f = new Farm(); f.setOrganizationId(o.getId()); f.setCode("F"); f.setName("F"); farms.insert(f);
        SoilProfileVersion sv = soilV.selectList(null).get(0);
        Zone z = new Zone(); z.setFarmId(f.getId()); z.setCode("Z"); z.setName("Z");
        z.setAreaM2(new BigDecimal("1000")); z.setSoilProfileVersionId(sv.getId()); zones.insert(z);

        Batch b = new Batch(); b.setFarmId(f.getId()); b.setZoneId(z.getId()); b.setSubareaKey("");
        b.setCropProfileVersionId(cropV.selectList(null).get(0).getId()); b.setStatus("active");
        b.setStartDate(LocalDate.of(2026, 1, 1)); b.setStage("growing"); batches.insert(b);
        assertEquals("growing", batches.selectById(b.getId()).getStage()); // generated 'period' column does not break mapping

        FieldReading fr = new FieldReading();
        fr.setFarmId(f.getId()); fr.setZoneId(z.getId()); fr.setReadingDate(LocalDate.of(2026, 3, 1));
        fr.setRainfallMm(null); fr.setRainfallSource("manual"); fr.setRainfallQuality("missing");
        fr.setTempMaxSource("manual"); fr.setTempMaxQuality("missing");
        fr.setEt0Mm(new BigDecimal("4.2")); fr.setEt0Source("weather_api"); fr.setEt0Quality("imported");
        readings.insert(fr);
        FieldReading back = readings.selectById(fr.getId());
        assertNull(back.getRainfallMm(), "missing rainfall must round-trip as null, not 0");
        assertEquals(Boolean.TRUE, back.getIsCurrent());

        CalculationRun run = new CalculationRun();
        run.setFarmId(f.getId()); run.setZoneId(z.getId()); run.setCalcDate(LocalDate.of(2026, 3, 1));
        run.setModule("water_balance"); run.setCalcConfigVersionId(cfg.selectList(null).get(0).getId());
        run.setIdempotencyKey("k-" + UUID.randomUUID()); run.setStatus("completed");
        runs.insert(run);

        WaterBalanceSnapshot s = new WaterBalanceSnapshot();
        s.setRunId(run.getId()); s.setFarmId(f.getId()); s.setZoneId(z.getId()); s.setSnapshotDate(run.getCalcDate());
        s.setAcceptanceStatus("accepted"); s.setClosingMm(new BigDecimal("118.250"));
        s.setActiveFlagsJson(Map.of("stage", "growing"));
        s.setCalculationTraceJson(List.of(Map.of("seq", 1, "step", "input_completeness")));
        snaps.insert(s);
        WaterBalanceSnapshot sb = snaps.selectById(s.getId());
        assertEquals(Boolean.TRUE, sb.getIsLatestAccepted(), "DB trigger sets the flag");
        assertEquals("input_completeness", sb.getCalculationTraceJson().get(0).get("step"));
        assertEquals("growing", sb.getActiveFlagsJson().get("stage"));

        AnomalyAlert a = new AnomalyAlert();
        a.setFarmId(f.getId()); a.setZoneId(z.getId()); a.setDedupKey(z.getId() + ":WATER_STRESS");
        a.setCode("WATER_STRESS"); a.setSeverity("WARNING"); a.setMessage("m");
        a.setDetails(Map.of("x", 1)); a.setFirstSeenDate(run.getCalcDate()); a.setLastSeenDate(run.getCalcDate());
        alerts.insert(a);
        assertEquals("OPEN", alerts.selectById(a.getId()).getStatus());

        AlertTransition t0 = new AlertTransition();
        t0.setAlertId(a.getId()); t0.setToStatus("OPEN"); t0.setActorType("system"); transitions.insert(t0);
        AlertTransition t1 = new AlertTransition();
        t1.setAlertId(a.getId()); t1.setFromStatus("OPEN"); t1.setToStatus("RESOLVED");
        t1.setActorType("system"); t1.setRunId(run.getId()); t1.setReason("condition cleared"); transitions.insert(t1);
        AnomalyAlert resolved = alerts.selectById(a.getId());
        assertEquals("RESOLVED", resolved.getStatus());
        assertNotNull(resolved.getResolvedAt());
        assertEquals(2, transitions.selectCount(new LambdaQueryWrapper<AlertTransition>().eq(AlertTransition::getAlertId, a.getId())));
    }
}
