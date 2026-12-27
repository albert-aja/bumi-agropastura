package com.bumi.agropastura.aquaculture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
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
class AquacultureProfileTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String BASE = "/api/v1/farms/" + FARM + "/aquaculture";
    static final String OWNER = "b0000000-0000-0000-0000-000000000001";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Jakarta"));
    static final LocalDate START = TODAY.minusDays(10);

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void enable() {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key = 'aquaculture'", ORG);
    }

    static String json(String body) {
        return body.replace('\'', '"');
    }

    static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    String globalProfileId(String code) {
        return jdbc.queryForObject(
                "select id::text from aqua_profiles where code = ? and organization_id is null",
                String.class, code);
    }

    String globalVersionId(String code) {
        return jdbc.queryForObject(
                "select v.id::text from aqua_profile_versions v join aqua_profiles p on p.id = v.aqua_profile_id"
                        + " where p.code = ? and p.organization_id is null order by v.version_no desc limit 1",
                String.class, code);
    }

    ResultActions postAs(String user, String url, String body) throws Exception {
        var req = post(url).with(jwt().jwt(j -> j.subject(user))).contentType(MediaType.APPLICATION_JSON);
        if (body != null) req.content(json(body));
        return mvc.perform(req);
    }

    ResultActions patchAs(String user, String url, String body) throws Exception {
        return mvc.perform(patch(url).with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_JSON).content(json(body)));
    }

    String createUnit(double volumeM3) throws Exception {
        var r = postAs(SUPERVISOR, BASE + "/water-units",
                "{'code':'U-" + suffix() + "','name':'Pond','unitType':'earthen_pond','waterType':'freshwater','volumeM3':"
                        + volumeM3 + "}")
                .andExpect(status().isCreated());
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
    }

    String createCohort(String unitId, String versionId, Long initialCount) throws Exception {
        String countPart = initialCount == null ? "" : ",'initialCount':" + initialCount;
        var r = postAs(SUPERVISOR, BASE + "/cohorts",
                "{'code':'C-" + suffix() + "','waterUnitId':'" + unitId + "','profileVersionId':'" + versionId
                        + "','status':'active','startDate':'" + START + "'" + countPart + "}")
                .andExpect(status().isCreated());
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
    }

    String copyCatfish() throws Exception {
        var r = postAs(OWNER, BASE + "/aqua-profiles/" + globalProfileId("CATFISH") + "/copy", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.organizationId").value(ORG))
                .andExpect(jsonPath("$.code").value("CATFISH"))
                .andExpect(jsonPath("$.versionNo").value(1));
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
    }

    @Test
    void copyThenAddVersion_isSeenOnlyByOwnOrganization() throws Exception {
        String copyId = copyCatfish();
        postAs(OWNER, BASE + "/aqua-profiles/" + copyId + "/versions",
                "{'effectiveFrom':'" + TODAY + "','doMinMgL':4.5,'phMin':6.5,'phMax':8.5}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.versionNo").value(2))
                .andExpect(jsonPath("$.doMinMgL").value(4.5));

        UUID otherOrg = UUID.randomUUID();
        UUID otherFarm = UUID.randomUUID();
        UUID otherOwner = UUID.randomUUID();
        jdbc.update("insert into auth.users (id) values (?)", otherOwner);
        jdbc.update("insert into organizations (id, name) values (?, 'Other Org')", otherOrg);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')",
                otherOrg, otherOwner);
        jdbc.update("insert into farms (id, organization_id, code, name, timezone)"
                        + " values (?, ?, ?, 'Other Farm', 'Asia/Jakarta')",
                otherFarm, otherOrg, "OTHER-" + suffix());
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes)"
                + " values (?, ?, 'manager', array['all'])", otherFarm, otherOwner);
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?"
                + " and module_key = 'aquaculture'", otherOrg);

        mvc.perform(get("/api/v1/farms/" + otherFarm + "/aquaculture/aqua-profiles")
                        .with(jwt().jwt(j -> j.subject(otherOwner.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '" + copyId + "')]").isEmpty());

        mvc.perform(get("/api/v1/farms/" + otherFarm + "/aquaculture/aqua-profiles/" + copyId + "/versions")
                        .with(jwt().jwt(j -> j.subject(otherOwner.toString()))))
                .andExpect(status().isForbidden());
    }

    @Test
    void addVersionToGlobalProfile_isRefused() throws Exception {
        postAs(OWNER, BASE + "/aqua-profiles/" + globalProfileId("CATFISH") + "/versions",
                "{'effectiveFrom':'" + TODAY + "','doMinMgL':4.0}")
                .andExpect(status().isForbidden());
    }

    @Test
    void secondCopyOfSameProfile_isConflict() throws Exception {
        copyCatfish();
        postAs(OWNER, BASE + "/aqua-profiles/" + globalProfileId("CATFISH") + "/copy", null)
                .andExpect(status().isConflict());
    }

    @Test
    void minAboveMax_isBadRequest() throws Exception {
        String copyId = copyCatfish();
        postAs(OWNER, BASE + "/aqua-profiles/" + copyId + "/versions",
                "{'effectiveFrom':'" + TODAY + "','phMin':9,'phMax':7}")
                .andExpect(status().isBadRequest());
        postAs(OWNER, BASE + "/aqua-profiles/" + copyId + "/versions",
                "{'effectiveFrom':'" + TODAY + "','tempMinC':32,'tempMaxC':25}")
                .andExpect(status().isBadRequest());
        postAs(OWNER, BASE + "/aqua-profiles/" + copyId + "/versions",
                "{'effectiveFrom':'" + TODAY + "','salinityMinPsu':30,'salinityMaxPsu':10}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void newVersion_leavesRunningCohortUnchanged() throws Exception {
        String copyId = copyCatfish();
        String v1 = jdbc.queryForObject(
                "select id::text from aqua_profile_versions where aqua_profile_id = ?::uuid and version_no = 1",
                String.class, copyId);
        String cohortId = createCohort(createUnit(100), v1, 1000L);

        postAs(OWNER, BASE + "/aqua-profiles/" + copyId + "/versions",
                "{'effectiveFrom':'" + TODAY + "','doMinMgL':5.0}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.versionNo").value(2));

        String actualVersion = jdbc.queryForObject(
                "select aqua_profile_version_id::text from aqua_cohorts where id = ?::uuid",
                String.class, cohortId);
        assertEquals(v1, actualVersion);
    }

    @Test
    void moveCohort_updatesVersionAndWritesOneChangeRow() throws Exception {
        String copyId = copyCatfish();
        String v1 = jdbc.queryForObject(
                "select id::text from aqua_profile_versions where aqua_profile_id = ?::uuid and version_no = 1",
                String.class, copyId);
        var v2Res = postAs(OWNER, BASE + "/aqua-profiles/" + copyId + "/versions",
                "{'effectiveFrom':'" + TODAY + "','doMinMgL':4.0}")
                .andExpect(status().isCreated());
        String v2 = JsonPath.read(v2Res.andReturn().getResponse().getContentAsString(), "$.versionId");
        String cohortId = createCohort(createUnit(100), v1, 1000L);

        patchAs(SUPERVISOR, BASE + "/cohorts/" + cohortId + "/profile-version",
                "{'profileVersionId':'" + v2 + "','reason':'Apply SNI catfish limits'}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profileVersionId").value(v2))
                .andExpect(jsonPath("$.profileVersionNo").value(2));

        Integer count = jdbc.queryForObject(
                "select count(*) from aqua_cohort_profile_changes where cohort_id = ?::uuid"
                        + " and from_version_id = ?::uuid and to_version_id = ?::uuid",
                Integer.class, cohortId, v1, v2);
        assertEquals(1, count);

        // Append-only trigger prevents updates/deletes on aqua_cohort_profile_changes.
        assertThrows(DataAccessException.class, () ->
                jdbc.update("update aqua_cohort_profile_changes set reason = 'tamper' where cohort_id = ?::uuid",
                        cohortId));
    }

    @Test
    void moveCohortToOtherCommodityGroup_isRefused() throws Exception {
        String cohortId = createCohort(createUnit(100), globalVersionId("CATFISH"), 1000L);
        patchAs(SUPERVISOR, BASE + "/cohorts/" + cohortId + "/profile-version",
                "{'profileVersionId':'" + globalVersionId("VANNAMEI") + "','reason':'Wrong species'}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void supervisorCannotAddVersion() throws Exception {
        String copyId = copyCatfish();
        postAs(SUPERVISOR, BASE + "/aqua-profiles/" + copyId + "/versions",
                "{'effectiveFrom':'" + TODAY + "','doMinMgL':4.0}")
                .andExpect(status().isForbidden());
    }

    @Test
    void densityStatus_isOverAfterMoveToLowerLimit() throws Exception {
        String copyId = copyCatfish();
        String v1 = jdbc.queryForObject(
                "select id::text from aqua_profile_versions where aqua_profile_id = ?::uuid and version_no = 1",
                String.class, copyId);
        var v2Res = postAs(OWNER, BASE + "/aqua-profiles/" + copyId + "/versions",
                "{'effectiveFrom':'" + TODAY + "','stockingUnit':'head_per_m3','maxStockingDensity':100}")
                .andExpect(status().isCreated());
        String v2 = JsonPath.read(v2Res.andReturn().getResponse().getContentAsString(), "$.versionId");

        // 1200 head in 10 m3 = 120 head/m3 > 100 limit.
        String cohortId = createCohort(createUnit(10), v1, 1200L);

        patchAs(SUPERVISOR, BASE + "/cohorts/" + cohortId + "/profile-version",
                "{'profileVersionId':'" + v2 + "','reason':'Set stocking density cap'}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.densityStatus").value("exceeded"))
                .andExpect(jsonPath("$.stockingDensity").value(120.0))
                .andExpect(jsonPath("$.maxStockingDensity").value(100));
    }
}
