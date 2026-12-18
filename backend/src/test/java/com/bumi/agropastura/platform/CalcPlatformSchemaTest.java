package com.bumi.agropastura.platform;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** F0 schema checks. Needs the scratch DB (BUMI_IT_DB_URL etc.) with 001 + 002 applied. Rolls back. */
@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class CalcPlatformSchemaTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired SoilProfileVersionMapper soilV;
    @Autowired CalcConfigVersionMapper cfg;
    @Autowired OrganizationMapper orgs;
    @Autowired FarmMapper farms;
    @Autowired ZoneMapper zones;
    @Autowired CalculationRunMapper runs;
    @Autowired CalculationResultMapper results;
    @Autowired ZoneAttributeVersionMapper zattrs;
    @Autowired CalcJobMapper jobs;

    private Farm farm() {
        Organization o = new Organization(); o.setName("t"); orgs.insert(o);
        Farm f = new Farm(); f.setOrganizationId(o.getId()); f.setCode("F"); f.setName("F"); farms.insert(f);
        return f;
    }

    private Zone zone(Farm f) {
        Zone z = new Zone(); z.setFarmId(f.getId()); z.setCode("Z"); z.setName("Z");
        z.setAreaM2(new BigDecimal("1000")); z.setSoilProfileVersionId(soilV.selectList(null).get(0).getId());
        zones.insert(z);
        return z;
    }

    private CalculationRun run(Farm f, String type, UUID zoneId, UUID subjectId) {
        CalculationRun r = new CalculationRun();
        r.setFarmId(f.getId()); r.setZoneId(zoneId); r.setSubjectType(type); r.setSubjectId(subjectId);
        r.setCalcDate(LocalDate.of(2026, 3, 1)); r.setModule("m");
        r.setCalcConfigVersionId(cfg.selectList(null).get(0).getId());
        r.setIdempotencyKey("k-" + UUID.randomUUID()); r.setStatus("completed");
        runs.insert(r);
        return r;
    }

    private static final OffsetDateTime T0 = OffsetDateTime.parse("2026-03-01T00:00:00Z");

    private CalculationResult result(Farm f, UUID subject, String status, String outputKey) {
        CalculationRun r = run(f, "device", null, subject);
        CalculationResult c = new CalculationResult();
        c.setRunId(r.getId()); c.setFarmId(f.getId()); c.setModuleKey("m"); c.setSubjectType("device");
        c.setSubjectId(subject); c.setPeriodStart(T0); c.setPeriodEnd(T0.plusDays(1));
        c.setAcceptanceStatus(status); c.setOutputs(Map.of(outputKey, 1));
        results.insert(c);
        return c;
    }

    @Test
    void existingRuns_wereBackfilledAsZoneSubjects() {
        // the migration backfill ran over pre-002 rows; no run may violate the new invariant
        assertEquals(0, jdbc.queryForObject("select count(*) from calculation_runs where subject_id is null "
                + "or (subject_type = 'zone' and (subject_id <> zone_id or zone_id is null))", Integer.class));
        // a run written the v1 way (no subject fields) is a zone subject at module version 1
        Farm f = farm(); Zone z = zone(f);
        CalculationRun r = run(f, null, z.getId(), null);
        CalculationRun back = runs.selectById(r.getId());
        assertEquals("zone", back.getSubjectType());
        assertEquals(z.getId(), back.getSubjectId());
        assertEquals(1, back.getModuleVersion());
    }

    @Test
    void nonZoneRun_needsNoZoneId() {
        Farm f = farm();
        UUID device = UUID.randomUUID();
        CalculationRun r = run(f, "device", null, device);
        assertNull(runs.selectById(r.getId()).getZoneId());
        assertEquals(device, runs.selectById(r.getId()).getSubjectId());
    }

    @Test
    void zoneRun_needsMatchingSubject() {
        Farm f = farm(); Zone z = zone(f);
        assertThrows(DataIntegrityViolationException.class, () -> run(f, "zone", z.getId(), UUID.randomUUID()));
    }

    @Test
    void calculationResults_latestFlagMovesOnlyOnAccepted() {
        Farm f = farm(); UUID s = UUID.randomUUID();
        CalculationResult a = result(f, s, "accepted", "a");
        assertTrue(results.selectById(a.getId()).getIsLatestAccepted());
        CalculationResult b = result(f, s, "incomplete", "b");
        assertFalse(results.selectById(b.getId()).getIsLatestAccepted());
        assertTrue(results.selectById(a.getId()).getIsLatestAccepted(), "incomplete never demotes");
        CalculationResult c = result(f, s, "accepted", "c");
        assertTrue(results.selectById(c.getId()).getIsLatestAccepted());
        CalculationResult aBack = results.selectById(a.getId());
        assertFalse(aBack.getIsLatestAccepted());
        assertEquals(1, aBack.getOutputs().get("a"));
        assertEquals(1, results.selectCount(new LambdaQueryWrapper<CalculationResult>()
                .eq(CalculationResult::getSubjectId, s).eq(CalculationResult::getIsLatestAccepted, true)));
    }

    @Test
    void calculationResults_contentIsImmutable() {
        Farm f = farm();
        CalculationResult a = result(f, UUID.randomUUID(), "accepted", "a");
        assertThrows(DataAccessException.class,
                () -> jdbc.update("update calculation_results set outputs = '{}'::jsonb where id = ?", a.getId()));
    }

    @Test
    void calculationResults_cannotBeDeleted() {
        Farm f = farm();
        CalculationResult a = result(f, UUID.randomUUID(), "accepted", "a");
        assertThrows(DataAccessException.class,
                () -> jdbc.update("delete from calculation_results where id = ?", a.getId()));
    }

    private ZoneAttributeVersion zattr(Farm f, Zone z, LocalDate from) {
        ZoneAttributeVersion v = new ZoneAttributeVersion();
        v.setFarmId(f.getId()); v.setZoneId(z.getId()); v.setEffectiveFrom(from);
        v.setExposureIndex(new BigDecimal("1.200")); v.setFCover(new BigDecimal("0.800"));
        zattrs.insert(v);
        return v;
    }

    @Test
    void zoneAttributeVersions_areImmutable() {
        Farm f = farm(); Zone z = zone(f);
        ZoneAttributeVersion v = zattr(f, z, LocalDate.of(2026, 1, 1));
        ZoneAttributeVersion back = zattrs.selectById(v.getId());
        assertEquals(0, new BigDecimal("0.8").compareTo(back.getFCover()));
        assertThrows(DataAccessException.class,
                () -> jdbc.update("update zone_attribute_versions set notes = 'x' where id = ?", v.getId()));
    }

    @Test
    void zoneAttributeVersions_uniquePerDate() {
        Farm f = farm(); Zone z = zone(f);
        zattr(f, z, LocalDate.of(2026, 1, 1));
        assertThrows(DuplicateKeyException.class, () -> zattr(f, z, LocalDate.of(2026, 1, 1)));
    }

    private CalcJob job(Farm f, UUID subject) {
        CalcJob j = new CalcJob();
        j.setFarmId(f.getId()); j.setModuleKey("m"); j.setSubjectType("device"); j.setSubjectId(subject);
        j.setPeriodDate(LocalDate.of(2026, 3, 1)); j.setOriginDate(LocalDate.of(2026, 3, 1)); j.setReason("nightly");
        jobs.insert(j);
        return j;
    }

    @Test
    void calcJobs_dedupeOnlyWhilePending() {
        Farm f = farm(); UUID s = UUID.randomUUID();
        CalcJob first = job(f, s);
        assertNotNull(first.getId());
        assertEquals("pending", jobs.selectById(first.getId()).getStatus());
        jdbc.update("update calc_jobs set status = 'running' where id = ?", first.getId());
        CalcJob second = job(f, s); // a running job does not block a newer pending one
        jdbc.update("update calc_jobs set status = 'done' where id = ?", second.getId());
        job(f, s); // nor does a done one
        // last: a constraint violation aborts the (rolled-back) test transaction
        assertThrows(DuplicateKeyException.class, () -> job(f, s)); // second pending one for same key
    }

    @Test
    void farmLocation_rangeChecked() {
        Farm f = farm();
        f.setLatitude(new BigDecimal("-6.2")); f.setLongitude(new BigDecimal("106.8")); f.setElevationM(new BigDecimal("12.5"));
        farms.updateById(f);
        assertEquals(0, new BigDecimal("-6.2").compareTo(farms.selectById(f.getId()).getLatitude()));
        f.setLatitude(new BigDecimal("91"));
        assertThrows(DataIntegrityViolationException.class, () -> farms.updateById(f));
    }
}
