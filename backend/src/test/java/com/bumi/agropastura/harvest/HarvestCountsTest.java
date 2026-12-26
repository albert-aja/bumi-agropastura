package com.bumi.agropastura.harvest;

import com.bumi.agropastura.harvest.HarvestDtos.LoadLine;
import com.bumi.agropastura.harvest.HarvestDtos.TruckLoadRequest;
import com.bumi.agropastura.palm.PalmHarvestDtos.PalmHarvestRequest;
import com.bumi.agropastura.palm.PalmHarvestService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Combined harvest counts: oil palm entries win over bunch reports on the same zone and day. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class HarvestCountsTest {

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID SUPERVISOR = UUID.fromString("b0000000-0000-0000-0000-000000000003");
    static final UUID OPERATOR = UUID.fromString("b0000000-0000-0000-0000-000000000004");
    static final LocalDate DAY = LocalDate.of(2026, 4, 10);

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired PalmHarvestService palm;

    UUID singleBlock;
    UUID singleZone;
    UUID multiBlock;
    UUID multiZoneA;
    UUID multiZoneB;
    UUID soilProfileVersion;

    @BeforeEach
    void setup() {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key = 'crop_plantation'", ORG);
        soilProfileVersion = jdbc.queryForObject("select id from soil_profile_versions limit 1", UUID.class);
        singleBlock = createBlock("HC-S");
        singleZone = createZone(singleBlock, "HC-S1");
        multiBlock = createBlock("HC-M");
        multiZoneA = createZone(multiBlock, "HC-M1");
        multiZoneB = createZone(multiBlock, "HC-M2");
    }

    @Test
    void palmEntryCounts() {
        UUID id = palmEntry(multiBlock, multiZoneA, DAY, 100, null, null, null);
        List<Map<String, Object>> rows = counts(multiZoneA);
        assertEquals(1, rows.size());
        assertEquals(0, new BigDecimal("100").compareTo((BigDecimal) rows.get(0).get("bunches")));
        assertEquals("palm", rows.get(0).get("source"));
        assertEquals(id, rows.get(0).get("record_id"));
        assertEquals(DAY, ((java.sql.Date) rows.get(0).get("harvest_date")).toLocalDate());
    }

    @Test
    void singleZoneBlock_isFilledIn() {
        palmEntry(singleBlock, null, DAY, 80, null, null, null);
        List<Map<String, Object>> rows = counts(singleZone);
        assertEquals(1, rows.size());
        assertEquals(0, new BigDecimal("80").compareTo((BigDecimal) rows.get(0).get("bunches")));
        assertEquals("palm", rows.get(0).get("source"));
        assertEquals(0, unplaced(singleBlock));
    }

    @Test
    void manyZones_isUnplaced() {
        palmEntry(multiBlock, null, DAY, 80, null, null, null);
        assertEquals(0, counts(multiZoneA).size());
        assertEquals(0, counts(multiZoneB).size());
        assertEquals(1, unplaced(multiBlock));
    }

    @Test
    void palmWinsOverReport() {
        palmEntry(multiBlock, multiZoneA, DAY, 100, null, null, null);
        bunchReport(multiZoneA, DAY, 90);
        bunchReport(multiZoneA, DAY.plusDays(1), 50);

        List<Map<String, Object>> rows = counts(multiZoneA);
        assertEquals(2, rows.size());
        Map<String, Object> day1 = rows.stream()
                .filter(r -> ((java.sql.Date) r.get("harvest_date")).toLocalDate().equals(DAY))
                .findFirst().orElseThrow();
        Map<String, Object> day2 = rows.stream()
                .filter(r -> ((java.sql.Date) r.get("harvest_date")).toLocalDate().equals(DAY.plusDays(1)))
                .findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("100").compareTo((BigDecimal) day1.get("bunches")));
        assertEquals("palm", day1.get("source"));
        assertEquals(0, new BigDecimal("50").compareTo((BigDecimal) day2.get("bunches")));
        assertEquals("report", day2.get("source"));
    }

    @Test
    void lossesAreNotHarvested() {
        palmEntry(multiBlock, multiZoneA, DAY, 100, 5, null, null);
        List<Map<String, Object>> rows = counts(multiZoneA);
        assertEquals(1, rows.size());
        assertEquals(0, new BigDecimal("100").compareTo((BigDecimal) rows.get(0).get("bunches")));
    }

    @Test
    void palmEntryQueuesJobs() {
        palmEntry(multiBlock, multiZoneA, DAY, 100, null, null, null);
        assertEquals(1, pendingBlockJobs(multiZoneA));
        assertEquals(0, pendingBlockJobs(multiZoneB));

        palmEntry(multiBlock, null, DAY.plusDays(1), 70, null, null, null);
        assertEquals(1, pendingBlockJobs(multiZoneB));
    }

    UUID createBlock(String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into blocks (id, farm_id, code, name) values (?, ?, ?, ?)",
                id, FARM, code, code);
        return id;
    }

    UUID createZone(UUID blockId, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into zones (id, farm_id, block_id, code, name, area_m2, soil_profile_version_id, is_active)"
                        + " values (?, ?, ?, ?, ?, 10000, ?, true)",
                id, FARM, blockId, code, code, soilProfileVersion);
        return id;
    }

    UUID palmEntry(UUID blockId, UUID zoneId, LocalDate date, int bunches, Integer uncollected,
                   UUID correctsId, Boolean voided) {
        UUID id = UUID.randomUUID();
        palm.record(FARM, new PalmHarvestRequest(id, blockId, zoneId, date, bunches, null,
                        null, uncollected, null, null, null,
                        date.atTime(8, 0).atOffset(ZoneOffset.UTC), correctsId, voided),
                correctsId == null ? OPERATOR : SUPERVISOR, null);
        return id;
    }

    void bunchReport(UUID zoneId, LocalDate date, int qty) {
        jdbc.update("insert into harvest_reports (id, farm_id, zone_id, quantity, uom, observed_at, recorded_by)"
                        + " values (?, ?, ?, ?, 'bunch', ?, ?)",
                UUID.randomUUID(), FARM, zoneId, qty,
                date.atTime(10, 0).atOffset(ZoneOffset.UTC), OPERATOR);
    }

    List<Map<String, Object>> counts(UUID zoneId) {
        return jdbc.queryForList("select * from current_harvest_counts where farm_id = ? and zone_id = ?",
                FARM, zoneId);
    }

    int unplaced(UUID blockId) {
        return jdbc.queryForObject("select count(*) from unplaced_palm_harvests where farm_id = ? and block_id = ?",
                Integer.class, FARM, blockId);
    }

    int pendingBlockJobs(UUID zoneId) {
        return jdbc.queryForObject("select count(*) from calc_jobs where farm_id = ? and module_key = 'harvest.block'"
                + " and subject_id = ? and status = 'pending'", Integer.class, FARM, zoneId);
    }
}
