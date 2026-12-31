package com.bumi.agropastura.care.rules;

import com.bumi.agropastura.care.CareCueConfig;
import com.bumi.agropastura.care.CareCueDto;
import com.bumi.agropastura.care.CueContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class HarvestAgeRulesTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    private static final Instant NOW = Instant.parse("2027-01-01T05:00:00Z"); // 12:00 in Jakarta
    private static final ZoneId ZONE = ZoneId.of("Asia/Jakarta");

    @Autowired PalmHarvestAgeRule palm;
    @Autowired CarcassAgeRule carcass;
    @Autowired JdbcTemplate jdbc;

    private UUID org;
    private UUID farm;
    private UUID block;
    private UUID zone;

    @BeforeEach
    void fixtures() {
        org = UUID.randomUUID();
        farm = UUID.randomUUID();
        block = UUID.randomUUID();
        zone = UUID.randomUUID();
        jdbc.update("insert into organizations (id, name) values (?, 'Org')", org);
        jdbc.update("insert into farms (id, organization_id, code, name, timezone)"
                + " values (?, ?, 'F1', 'Farm 1', 'Asia/Jakarta')", farm, org);
        jdbc.update("insert into blocks (id, farm_id, code, name) values (?, ?, 'B1', 'Block')", block, farm);
        jdbc.update("insert into zones (id, farm_id, block_id, code, name, area_m2, soil_profile_version_id)"
                + " select ?, ?, ?, 'Z1', 'Zone', 100, id from soil_profile_versions limit 1", zone, farm, block);
    }

    private void harvest(String at) {
        jdbc.update("insert into palm_harvest_entries (id, farm_id, block_id, harvest_date, bunch_count, observed_at,"
                        + " recorded_by) values (?, ?, ?, '2027-01-01', 10, ?, ?)",
                UUID.randomUUID(), farm, block, Timestamp.from(Instant.parse(at)), UUID.randomUUID());
    }

    private void load(String at, boolean voided) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into truck_loads (id, farm_id, root_id, plate, driver_name, loaded_at, voided, recorded_by)"
                        + " values (?, ?, ?, 'BK 1', 'Budi', ?, ?, ?)",
                id, farm, id, Timestamp.from(Instant.parse(at)), voided, UUID.randomUUID());
        jdbc.update("insert into truck_load_lines (load_id, farm_id, zone_id, bunches, recorded_by)"
                + " values (?, ?, ?, 10, ?)", id, farm, zone, UUID.randomUUID());
    }

    private CueContext ctx(Map<String, Object> config) {
        return new CueContext(farm, ZONE, NOW, CareCueConfig.from(config));
    }

    private List<CareCueDto> palmCues() {
        return palm.cues(ctx(Map.of("harvest_lookback_hours", 72)));
    }

    @Test
    void theOldestUnloadedHarvestIsUsed_andHasNoTargetUnlessSet() {
        harvest("2026-12-31T23:00:00Z"); // 06:00 on the farm
        harvest("2027-01-01T02:00:00Z"); // 09:00

        CareCueDto cue = palmCues().get(0);

        assertEquals("2026-12-31T23:00Z", cue.params().get("harvestedAt"));
        assertEquals("palm_ffb", cue.params().get("commodity"));
        assertNull(cue.params().get("targetHours"));
    }

    @Test
    void aLaterLoadEndsTheCue_butAVoidedOneDoesNot() {
        harvest("2026-12-31T23:00:00Z");
        load("2027-01-01T03:00:00Z", true);
        assertEquals(1, palmCues().size());

        load("2027-01-01T03:00:00Z", false);
        assertEquals(List.of(), palmCues());
    }

    @Test
    void aHarvestOlderThanTheLookbackGivesNone() {
        harvest("2026-12-28T23:00:00Z");

        assertEquals(List.of(), palmCues());
    }

    @Test
    void aCarcassLotCarriesADateOnly() {
        UUID lot = UUID.randomUUID();
        jdbc.update("insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind, origin_domain,"
                + " quantity, uom_code, status, created_by) values (?, ?, ?, 'C-1', 'livestock_output',"
                + " 'cold_chain', 10, 'kg', 'active', ?)", lot, org, farm, UUID.randomUUID());
        jdbc.update("insert into cold_chain_lots (id, farm_id, trace_lot_id, product_profile_version_id,"
                + " slaughtered_or_packed_on, created_by) select ?, ?, ?, v.id, '2026-12-31', ?"
                + " from product_profile_versions v join product_profiles p on p.id = v.product_profile_id"
                + " where p.code = 'BEEF_CARCASS' limit 1", UUID.randomUUID(), farm, lot, UUID.randomUUID());

        CareCueDto cue = carcass.cues(ctx(Map.of("harvest_lookback_hours", 72))).get(0);

        assertEquals("2026-12-31", cue.params().get("harvestedOn"));
        assertNull(cue.params().get("harvestedAt"));
    }
}
