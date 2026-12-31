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
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class SprayRulesTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    private static final Instant AT_EIGHT = Instant.parse("2027-01-10T08:00:00Z");

    @Autowired SprayRules rules;
    @Autowired JdbcTemplate jdbc;

    private UUID farm, zone;

    @BeforeEach
    void fixtures() {
        UUID org = UUID.randomUUID();
        farm = UUID.randomUUID();
        zone = UUID.randomUUID();
        jdbc.update("insert into organizations (id, name) values (?, 'Org')", org);
        jdbc.update("insert into farms (id, organization_id, code, name, timezone)"
                + " values (?, ?, 'F1', 'Farm 1', 'Asia/Jakarta')", farm, org);
        jdbc.update("insert into zones (id, farm_id, code, name, area_m2, soil_profile_version_id)"
                + " values (?, ?, 'Z1', 'Zone 1', 1000, (select id from soil_profile_versions limit 1))", zone, farm);
    }

    private void spray(Instant appliedAt, Integer reiHours) {
        jdbc.update("insert into crop_treatments (farm_id, zone_id, applied_at, applied_date, product_name,"
                        + " phi_days, phi_until_date, rei_hours, reentry_allowed_at)"
                        + " values (?, ?, ?, '2027-01-10', ?, 0, '2027-01-10', ?, ?)",
                farm, zone, Timestamp.from(appliedAt), "Spray " + reiHours,
                reiHours == null ? null : BigDecimal.valueOf(reiHours),
                reiHours == null || reiHours == 0 ? null : Timestamp.from(appliedAt.plusSeconds(reiHours * 3600L)));
    }

    private List<CareCueDto> cues(Integer recentSprayHours) {
        Map<String, Object> config = recentSprayHours == null
                ? Map.of() : Map.of("recent_spray_hours", recentSprayHours);
        return rules.cues(new CueContext(farm, ZoneId.of("Asia/Jakarta"), AT_EIGHT.plusSeconds(7200),
                CareCueConfig.from(config)));
    }

    @Test
    void sprayWithInterval_cautionsUntilReentry() {
        spray(AT_EIGHT, 24);

        CareCueDto cue = cues(24).get(0);
        assertEquals("REENTRY_CAUTION", cue.code());
        assertEquals("zone", cue.subjectType());
        assertEquals(zone, cue.subjectId());
        assertEquals(AT_EIGHT, cue.showFrom().toInstant());
        assertEquals(AT_EIGHT.plusSeconds(86400), cue.showUntil().toInstant());
        assertEquals("Spray 24", cue.params().get("product"));
    }

    @Test
    void twoSprays_giveOneCueWithTheLaterEnd() {
        spray(AT_EIGHT, 48);
        spray(AT_EIGHT.plusSeconds(3600), 4);

        List<CareCueDto> cues = cues(24);
        assertEquals(1, cues.size());
        assertEquals(AT_EIGHT, cues.get(0).showFrom().toInstant());
        assertEquals(AT_EIGHT.plusSeconds(48 * 3600), cues.get(0).showUntil().toInstant());
        assertEquals("Spray 48", cues.get(0).params().get("product"));
    }

    @Test
    void sprayWithoutInterval_isRecentForTheConfiguredHours() {
        spray(AT_EIGHT, null);

        CareCueDto cue = cues(24).get(0);
        assertEquals("RECENT_SPRAY_NO_REENTRY", cue.code());
        assertEquals(AT_EIGHT.plusSeconds(86400), cue.showUntil().toInstant());
        assertEquals(true, cue.placeholder());
    }

    @Test
    void zeroInterval_givesNoCue() {
        spray(AT_EIGHT, 0);

        assertEquals(List.of(), cues(24));
    }

    @Test
    void noConfiguredHours_givesNoCueForAnUntimedSpray() {
        spray(AT_EIGHT, null);

        assertEquals(List.of(), cues(null));
    }

    @Test
    void agronomist_readsSpraysAsTheApiRole() {
        UUID agronomist = UUID.randomUUID();
        jdbc.update("insert into auth.users (id) values (?)", agronomist);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role)"
                + " select organization_id, ?, 'field_operator' from farms where id = ?", agronomist, farm);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes)"
                + " values (?, ?, 'agronomist', array['crop'])", farm, agronomist);
        spray(AT_EIGHT, 24);

        jdbc.execute("set local role bumi_api");
        jdbc.execute("set local \"request.jwt.claim.sub\" = '" + agronomist + "'");

        assertEquals(1, cues(24).size());
    }
}
