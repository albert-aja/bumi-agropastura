package com.bumi.agropastura.cycles;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class ProfileHistoryApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private final UUID org = UUID.randomUUID();
    private final UUID farm = UUID.randomUUID();
    private final UUID block = UUID.randomUUID();
    private final UUID manager = UUID.randomUUID();
    private final UUID supervisor = UUID.randomUUID();
    private final UUID operator = UUID.randomUUID();
    private UUID cropVersion;
    private LocalDate today;

    @BeforeEach
    void fixtures() {
        for (UUID u : new UUID[] {manager, supervisor, operator}) {
            jdbc.update("insert into auth.users (id) values (?)", u);
        }
        jdbc.update("insert into organizations (id, name) values (?, 'History Org')", org);
        jdbc.update("insert into farms (id, organization_id, code, name) values (?, ?, 'FH', 'History Farm')", farm, org);
        jdbc.update("insert into blocks (id, farm_id, code, name) values (?, ?, 'B1', 'Block 1')", block, farm);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'manager')",
                org, manager);
        for (UUID u : new UUID[] {supervisor, operator}) {
            String role = u.equals(supervisor) ? "supervisor" : "field_operator";
            jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, ?)",
                    org, u, role);
            jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, ?, array['crop'])",
                    farm, u, role);
        }
        cropVersion = jdbc.queryForObject("select v.id from crop_profile_versions v join crop_profiles p"
                + " on p.id = v.crop_profile_id where p.organization_id is null and p.code = 'CORN'"
                + " order by v.version desc limit 1", UUID.class);
        String tz = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farm);
        today = LocalDate.now(ZoneId.of(tz));
    }

    @Test
    void onlyLatestRevisionOfEachCycle() throws Exception {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        card(first, cropVersion, 1, day(-100), 40);
        card(first, cropVersion, 2, day(-100), 45);
        card(second, cropVersion, 1, day(-10), 50);

        history(operator, "crop").andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].subjectId").value(second.toString()))
                .andExpect(jsonPath("$[1].metrics[?(@.key=='duration_days')].actual").value(45));
    }

    @Test
    void cyclesOfOlderVersionsAreIncludedAndLabelled() throws Exception {
        UUID older = jdbc.queryForObject("insert into crop_profile_versions (crop_profile_id, version, params)"
                + " select crop_profile_id, 900, params from crop_profile_versions where id = ? returning id",
                UUID.class, cropVersion);
        card(UUID.randomUUID(), cropVersion, 1, day(-100), 40);
        card(UUID.randomUUID(), older, 1, day(-10), 50);

        history(operator, "crop").andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].profileVersion").value(900))
                .andExpect(jsonPath("$[1].profileVersionId").value(cropVersion.toString()));
    }

    @Test
    void scopeOfOtherModulesIsRefused() throws Exception {
        history(operator, "species").andExpect(status().isForbidden());
    }

    @Test
    void costHiddenBelowManager() throws Exception {
        card(UUID.randomUUID(), cropVersion, 1, day(-10), 50);

        history(supervisor, "crop").andExpect(jsonPath("$[0].metrics.length()").value(1));
        history(manager, "crop").andExpect(jsonPath("$[0].metrics.length()").value(2));
    }

    private void card(UUID subject, UUID version, int revision, LocalDate ended, int days) {
        jdbc.update("insert into cycle_scorecards (farm_id, subject_type, subject_id, subject_label, profile_kind,"
                        + " profile_id, profile_version_id, revision, reason, started_on, ended_on, metrics, cost)"
                        + " values (?, 'batch', ?, 'CORN', 'crop', ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb)",
                farm, subject, cropProfile(), version, revision, revision == 1 ? null : "late harvest",
                ended.minusDays(days), ended,
                "[{\"key\":\"duration_days\",\"actual\":" + days + ",\"missing\":[]}]",
                "{\"metric\":{\"key\":\"unit_cost_idr\",\"actual\":1000,\"missing\":[]},\"breakdown\":{}}");
    }

    private UUID cropProfile() {
        return jdbc.queryForObject("select crop_profile_id from crop_profile_versions where id = ?", UUID.class,
                cropVersion);
    }

    private ResultActions history(UUID user, String kind) throws Exception {
        return mvc.perform(get("/api/v1/farms/{f}/cycle-history", farm).param("profileKind", kind)
                .param("profileId", cropProfile().toString()).with(jwt().jwt(j -> j.subject(user.toString()))));
    }

    private LocalDate day(int offset) {
        return today.plusDays(offset);
    }

}
