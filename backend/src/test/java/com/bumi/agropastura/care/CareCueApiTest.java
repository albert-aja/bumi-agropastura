package com.bumi.agropastura.care;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** GET /farms/{farmId}/care-cues, with one fake rule per module. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@Import(CareCueApiTest.FakeRules.class)
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class CareCueApiTest {

    @TestConfiguration
    static class FakeRules {
        @Bean
        CueRule fakeLivestockRule() {
            return rule("livestock", "livestock", "test.livestock");
        }

        @Bean
        CueRule fakeCropRule() {
            return rule("crop_plantation", "crop", "test.crop");
        }

        private static CueRule rule(String module, String scope, String code) {
            return new CueRule() {
                @Override public String module() { return module; }
                @Override public String scope() { return scope; }
                @Override public List<CareCueDto> cues(CueContext ctx) {
                    var now = ctx.now().atOffset(ZoneOffset.UTC);
                    return List.of(CareCueDto.of(code, "zone", new UUID(0, 1), "A",
                            now.minusHours(1), now.plusHours(1), Map.of(), ctx.config().placeholder()));
                }
            };
        }
    }

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private UUID farm, operator, cropOnly, outsider;

    @BeforeEach
    void fixtures() {
        UUID org = UUID.randomUUID();
        UUID otherOrg = UUID.randomUUID();
        farm = UUID.randomUUID();
        UUID otherFarm = UUID.randomUUID();
        operator = UUID.randomUUID();
        cropOnly = UUID.randomUUID();
        outsider = UUID.randomUUID();
        for (UUID u : new UUID[]{operator, cropOnly, outsider}) {
            jdbc.update("insert into auth.users (id) values (?)", u);
        }
        jdbc.update("insert into organizations (id, name) values (?, 'Org A'), (?, 'Org B')", org, otherOrg);
        jdbc.update("insert into farms (id, organization_id, code, name, timezone) values"
                + " (?, ?, 'F1', 'Farm 1', 'Asia/Jayapura'), (?, ?, 'F2', 'Farm 2', 'Asia/Jakarta')",
                farm, org, otherFarm, otherOrg);
        for (UUID u : new UUID[]{operator, cropOnly}) {
            jdbc.update("insert into organization_memberships (organization_id, user_id, role)"
                    + " values (?, ?, 'field_operator')", org, u);
        }
        jdbc.update("insert into organization_memberships (organization_id, user_id, role)"
                + " values (?, ?, 'field_operator')", otherOrg, outsider);
        String member = "insert into farm_memberships (farm_id, user_id, role, scopes)"
                + " values (?, ?, 'field_operator', array[?])";
        jdbc.update(member, farm, operator, "all");
        jdbc.update(member, farm, cropOnly, "crop");
        jdbc.update(member, otherFarm, outsider, "all");
    }

    private ResultActions cues(UUID user) throws Exception {
        return mvc.perform(get("/api/v1/farms/{farmId}/care-cues", farm)
                .with(jwt().jwt(j -> j.subject(user.toString()))));
    }

    @Test
    void fieldOperator_canRead() throws Exception {
        cues(operator)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.generatedAt").exists())
                .andExpect(jsonPath("$.recentSprayHours").value(24))
                .andExpect(jsonPath("$.cues[*].code").value(org.hamcrest.Matchers.containsInAnyOrder(
                        "test.livestock", "test.crop")))
                .andExpect(jsonPath("$.cues[0].placeholder").value(true));
    }

    @Test
    void cropScope_seesSprayInformation_andNoRuleFailed() throws Exception {
        cues(cropOnly)
                .andExpect(jsonPath("$.sprayVisible").value(true))
                .andExpect(jsonPath("$.failedFamilies").isEmpty());
    }

    @Test
    void memberWithoutCropScope_isToldSprayInformationIsNotVisible() throws Exception {
        jdbc.update("update farm_memberships set scopes = array['livestock'] where user_id = ?", cropOnly);

        cues(cropOnly)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sprayVisible").value(false))
                .andExpect(jsonPath("$.cues[*].code").value(contains("test.livestock")));
    }

    @Test
    void memberOfOtherFarm_gets403() throws Exception {
        cues(outsider).andExpect(status().isForbidden());
    }

    @Test
    void cropOnlyMember_seesNoLivestockCue() throws Exception {
        cues(cropOnly)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cues[*].code").value(contains("test.crop")));
    }
}
