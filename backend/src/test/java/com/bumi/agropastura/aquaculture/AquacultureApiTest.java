package com.bumi.agropastura.aquaculture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.time.OffsetDateTime;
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

/**
 * Aquaculture foundation. Each request shares the test transaction, so every test makes its refused call last,
 * or one that is refused before it writes.
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class AquacultureApiTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String BASE = "/api/v1/farms/" + FARM + "/aquaculture";
    static final String MODULES = "/api/v1/organizations/" + ORG + "/modules/aquaculture";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Jakarta"));
    static final LocalDate START = TODAY.minusDays(30);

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

    // ------------------------------------------------------------------ helpers

    static String json(String body) {
        return body.replace('\'', '"');
    }

    ResultActions send(String user, String url, String body, String key) throws Exception {
        var request = post(url).with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_JSON).content(json(body));
        if (key != null) request.header("Idempotency-Key", key);
        return mvc.perform(request);
    }

    ResultActions read(String url) throws Exception {
        return mvc.perform(get(url).with(jwt().jwt(j -> j.subject(OPERATOR))));
    }

    static String idOf(ResultActions r) throws Exception {
        r.andExpect(status().isCreated());
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
    }

    static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    String unit() throws Exception {
        return idOf(send(SUPERVISOR, BASE + "/water-units", "{'code':'U-" + suffix()
                + "','name':'Pond','unitType':'earthen_pond','waterType':'brackish','volumeM3':100}", null));
    }

    String version(String code) {
        return jdbc.queryForObject("select v.id::text from aqua_profile_versions v join aqua_profiles p"
                + " on p.id = v.aqua_profile_id where p.code = ? and p.organization_id is null"
                + " order by v.version_no desc limit 1", String.class, code);
    }

    ResultActions cohort(String unit, String code, String extra) throws Exception {
        return send(SUPERVISOR, BASE + "/cohorts", "{'code':'C-" + suffix() + "','waterUnitId':'" + unit
                + "','profileVersionId':'" + version(code) + "'," + extra + "}", null);
    }

    String active(String code) throws Exception {
        return idOf(cohort(unit(), code, "'status':'active','startDate':'" + START + "'"));
    }

    ResultActions event(String cohort, String type, LocalDate on, String rest) throws Exception {
        String at = on.equals(TODAY) ? OffsetDateTime.now().minusMinutes(1).toString() : on + "T05:00:00Z";
        return send(OPERATOR, BASE + "/cohorts/" + cohort + "/events", "{'eventType':'" + type + "','eventAt':'"
                + at + "'," + rest + "}", UUID.randomUUID().toString());
    }

    String cohortField(String cohort, String column) {
        return jdbc.queryForObject("select " + column + "::text from aqua_cohorts where id = ?::uuid",
                String.class, cohort);
    }

    // ------------------------------------------------------------------ access

    @Test
    void moduleOffIsRefused() throws Exception {
        jdbc.update("update org_module_configs set enabled = false where organization_id = ?::uuid"
                + " and module_key = 'aquaculture'", ORG);
        read(BASE + "/water-units").andExpect(status().isForbidden());
    }

    @Test
    void wrongScopeIsRefused() throws Exception {
        jdbc.update("update farm_memberships set scopes = array['crop'] where user_id = ?::uuid", OPERATOR);
        read(BASE + "/water-units").andExpect(status().isForbidden());
    }

    @Test
    void aquacultureScopeIsEnough() throws Exception {
        jdbc.update("update farm_memberships set scopes = array['aquaculture'] where user_id = ?::uuid", OPERATOR);
        read(BASE + "/water-units").andExpect(status().isOk());
    }

    @Test
    void operatorCannotCreateAUnit() throws Exception {
        send(OPERATOR, BASE + "/water-units",
                "{'code':'X','name':'X','unitType':'ras_tank','waterType':'marine'}", null)
                .andExpect(status().isForbidden());
    }

    @Test
    void onlyAnOwnerSwitchesAModule() throws Exception {
        String owner = jdbc.queryForObject("select user_id::text from organization_memberships"
                + " where organization_id = ?::uuid and role = 'owner' limit 1", String.class, ORG);
        mvc.perform(put(MODULES).with(jwt().jwt(j -> j.subject(owner))).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'enabled':false}"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.moduleKey").value("aquaculture"))
                .andExpect(jsonPath("$.enabled").value(false));
        mvc.perform(put(MODULES).with(jwt().jwt(j -> j.subject(SUPERVISOR))).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'enabled':true}"))).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ cohorts

    ResultActions plannedHarvest(String user, String cohort, String value) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .patch(BASE + "/cohorts/" + cohort + "/planned-harvest").with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_JSON).content(json("{'plannedHarvestOn':" + value + "}")));
    }

    @Test
    void plannedHarvestBeforeStart_is400() throws Exception {
        plannedHarvest(SUPERVISOR, active("CATFISH"), "'" + START.minusDays(1) + "'").andExpect(status().isBadRequest());
    }

    @Test
    void fieldOperator_is403() throws Exception {
        plannedHarvest(OPERATOR, active("CATFISH"), "'" + TODAY + "'").andExpect(status().isForbidden());
    }

    @Test
    void null_clearsTheDate() throws Exception {
        String cohort = active("CATFISH");
        plannedHarvest(SUPERVISOR, cohort, "'" + TODAY + "'").andExpect(status().isOk())
                .andExpect(jsonPath("$.plannedHarvestOn").value(TODAY.toString()));
        plannedHarvest(SUPERVISOR, cohort, "null").andExpect(status().isOk())
                .andExpect(jsonPath("$.plannedHarvestOn").doesNotExist());
    }

    @Test
    void monocultureRefusesASecondCohort() throws Exception {
        String unit = unit();
        idOf(cohort(unit, "CATFISH", "'startDate':'" + START + "'"));
        cohort(unit, "BANDENG", "'startDate':'" + TODAY + "'").andExpect(status().isConflict());
    }

    @Test
    void polycultureTakesDistinctSlotsOnly() throws Exception {
        String unit = unit();
        String extra = "'cultureMode':'polyculture','startDate':'" + START + "','subSlotKey':";
        idOf(cohort(unit, "BANDENG", extra + "'fish'"));
        idOf(cohort(unit, "VANNAMEI", extra + "'shrimp'"));
        cohort(unit, "BANDENG", extra + "'fish'").andExpect(status().isConflict());
    }

    @Test
    void monocultureAndPolycultureNeverShareAUnit() throws Exception {
        String unit = unit();
        idOf(cohort(unit, "CATFISH", "'startDate':'" + START + "'"));
        cohort(unit, "COTTONII", "'cultureMode':'polyculture','subSlotKey':'rack-1','startDate':'" + START + "'")
                .andExpect(status().isConflict());
    }

    @Test
    void endDayIsFreeForTheNextCohort() throws Exception {
        String unit = unit();
        LocalDate end = TODAY.plusDays(10);
        idOf(cohort(unit, "CATFISH", "'startDate':'" + TODAY + "','endDate':'" + end + "'"));
        idOf(cohort(unit, "CATFISH", "'startDate':'" + end + "'"));
        cohort(unit, "CATFISH", "'startDate':'" + end.minusDays(1) + "','endDate':'" + end + "'")
                .andExpect(status().isConflict());
    }

    @Test
    void overdueLiveCohortStillHoldsTheUnit() throws Exception {
        String unit = unit();
        idOf(cohort(unit, "CATFISH", "'status':'active','startDate':'" + START + "','endDate':'"
                + TODAY.minusDays(5) + "'"));
        cohort(unit, "CATFISH", "'startDate':'" + TODAY + "'").andExpect(status().isConflict());
    }

    @Test
    void anotherFarmsUnitIsRefused() throws Exception {
        String unit = unit();
        String other = jdbc.queryForObject("select id::text from farms where id <> ?::uuid limit 1",
                String.class, FARM);
        assertThrows(DataAccessException.class, () -> jdbc.update("insert into aqua_cohorts (farm_id,"
                + " water_unit_id, aqua_profile_version_id, code, start_date) values (?::uuid, ?::uuid, ?::uuid,"
                + " 'X', current_date)", other, unit, version("CATFISH")));
    }

    @Test
    void feedFlagFollowsTheCommodityGroup() {
        assertThrows(DataAccessException.class, () -> jdbc.update("insert into aqua_profiles (code, name,"
                + " commodity_group, uses_feed) values ('BAD', 'Bad', 'macroalgae', true)"));
    }

    @Test
    void densityOverTheLimitWarnsAndDoesNotBlock() throws Exception {
        String profile = jdbc.queryForObject("insert into aqua_profiles (organization_id, code, name,"
                + " commodity_group, uses_feed) values (?::uuid, 'DENSE', 'Dense', 'crustacean', true)"
                + " returning id::text", String.class, ORG);
        String version = jdbc.queryForObject("insert into aqua_profile_versions (aqua_profile_id, version_no,"
                + " effective_from, stocking_unit, max_stocking_density) values (?::uuid, 1, date '2020-01-01',"
                + " 'head_per_m3', 10) returning id::text", String.class, profile);
        send(SUPERVISOR, BASE + "/cohorts", "{'code':'D-" + suffix() + "','waterUnitId':'" + unit()
                + "','profileVersionId':'" + version + "','startDate':'" + TODAY + "','initialCount':5000}", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.densityStatus").value("exceeded"))
                .andExpect(jsonPath("$.stockingDensity").value(50.0));
    }

    // ------------------------------------------------------------------ events

    @Test
    void fedCommoditiesTakeFeeding() throws Exception {
        idOf(event(active("CATFISH"), "feeding", TODAY, "'weightKg':2"));
        idOf(event(active("VANNAMEI"), "feeding", TODAY, "'weightKg':2"));
    }

    @Test
    void musselAndSeaweedRefuseFeeding() throws Exception {
        String mussel = active("GREEN_MUSSEL");
        String seaweed = active("COTTONII");
        event(mussel, "feeding", TODAY, "'weightKg':2").andExpect(status().isBadRequest());
        event(seaweed, "feeding", TODAY, "'weightKg':2").andExpect(status().isBadRequest());
    }

    @Test
    void oysterRefusesFeeding() throws Exception {
        String oyster = active("OYSTER");
        event(oyster, "feeding", TODAY, "'weightKg':2").andExpect(status().isBadRequest());
    }

    @Test
    void dryingYieldIsOnlyForSeaweed() throws Exception {
        idOf(event(active("GRACILARIA"), "drying_yield", TODAY, "'weightKg':8,'moisturePct':35"));
        event(active("CATFISH"), "drying_yield", TODAY, "'weightKg':8,'moisturePct':35")
                .andExpect(status().isBadRequest());
    }

    @Test
    void fullHarvestClosesTheCohort() throws Exception {
        String cohort = active("CATFISH");
        idOf(event(cohort, "full_harvest", TODAY, "'weightKg':120"));
        assertEquals("harvested", cohortField(cohort, "status"));
        assertEquals(TODAY.toString(), cohortField(cohort, "end_date"));
        event(cohort, "feeding", TODAY, "'weightKg':1").andExpect(status().isConflict());
    }

    @Test
    void withdrawalHoldsTheHarvest() throws Exception {
        String cohort = active("VANNAMEI");
        idOf(event(cohort, "treatment", TODAY.minusDays(2), "'withdrawalDays':5,'notes':'antibiotic'"));
        assertEquals(TODAY.plusDays(3).toString(), cohortField(cohort, "withdrawal_until_date"));
        event(cohort, "full_harvest", TODAY, "'weightKg':10").andExpect(status().isConflict());
    }

    @Test
    void withdrawalAlsoHoldsAStatusClose() throws Exception {
        String cohort = active("VANNAMEI");
        idOf(event(cohort, "treatment", TODAY, "'withdrawalDays':5,'notes':'antibiotic'"));
        mvc.perform(patch(BASE + "/cohorts/" + cohort + "/status").with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                .contentType(MediaType.APPLICATION_JSON).content(json("{'status':'harvested'}")))
                .andExpect(status().isConflict());
    }

    @Test
    void correctingATreatmentMovesTheHold() throws Exception {
        String cohort = active("VANNAMEI");
        String treatment = idOf(event(cohort, "treatment", TODAY.minusDays(2),
                "'withdrawalDays':30,'notes':'typo'"));
        idOf(event(cohort, "treatment", TODAY.minusDays(2),
                "'withdrawalDays':1,'notes':'fixed','correctsEventId':'" + treatment + "'"));
        idOf(event(cohort, "full_harvest", TODAY, "'weightKg':10"));
        read(BASE + "/cohorts/" + cohort + "/events")
                .andExpect(jsonPath("$[?(@.id=='" + treatment + "')].superseded").value(true));
    }

    @Test
    void sameKeyReplaysAndAChangedBodyConflicts() throws Exception {
        String url = BASE + "/cohorts/" + active("CATFISH") + "/events";
        String body = "{'eventType':'feeding','eventAt':'" + TODAY.minusDays(1) + "T05:00:00Z','weightKg':2}";
        String first = idOf(send(OPERATOR, url, body, "k-1"));
        assertEquals(first, idOf(send(OPERATOR, url, body, "k-1")));
        send(OPERATOR, url, body.replace(":2}", ":3}"), "k-1").andExpect(status().isConflict());
    }

    @Test
    void writesNeedAKey() throws Exception {
        String cohort = active("CATFISH");
        send(OPERATOR, BASE + "/cohorts/" + cohort + "/events",
                "{'eventType':'feeding','eventAt':'" + TODAY.minusDays(1) + "T05:00:00Z','weightKg':2}", null)
                .andExpect(status().isBadRequest());
        send(OPERATOR, BASE + "/water-units/" + unit() + "/water-quality",
                "{'readingAt':'" + TODAY.minusDays(1) + "T05:00:00Z','source':'manual'}", "  ")
                .andExpect(status().isBadRequest());
    }

    @Test
    void readingsKeepGapsAsNullAndRevise() throws Exception {
        String url = BASE + "/water-units/" + unit() + "/water-quality";
        String at = "'readingAt':'" + TODAY.minusDays(1) + "T05:00:00Z','source':'manual'";
        send(OPERATOR, url, "{" + at + "}", "r-1").andExpect(status().isCreated())
                .andExpect(jsonPath("$.quality").value("missing"))
                .andExpect(jsonPath("$.doMgL").isEmpty());
        send(OPERATOR, url, "{" + at + ",'doMgL':4.2}", "r-2").andExpect(status().isCreated())
                .andExpect(jsonPath("$.revision").value(2))
                .andExpect(jsonPath("$.quality").value("measured"));
        read(url).andExpect(jsonPath("$.length()").value(1));
        assertThrows(DataAccessException.class,
                () -> jdbc.update("update water_quality_readings set do_mg_l = 9 where revision = 1"));
    }

    @Test
    void pondPrepLogsAreAppendOnlyAndScoped() throws Exception {
        String unitId = unit();
        String url = BASE + "/water-units/" + unitId + "/prep-logs";
        String body = "{'activityType':'liming','performedAt':'" + TODAY.minusDays(2)
                + "T05:00:00Z','quantity':25.5,'uom':'kg','notes':'lime broadcast'}";
        String id = idOf(send(OPERATOR, url, body, "prep-1"));
        assertEquals(id, idOf(send(OPERATOR, url, body, "prep-1")));
        send(OPERATOR, url, "{'activityType':'drying','performedAt':'" + TODAY.minusDays(1)
                + "T05:00:00Z'}", "prep-2")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quantity").isEmpty())
                .andExpect(jsonPath("$.waterExchangePct").isEmpty());
        read(url).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        send(OPERATOR, url, "{'activityType':'water_exchange','performedAt':'" + TODAY.minusDays(1)
                + "T06:00:00Z','waterExchangePct':150}", "prep-bad")
                .andExpect(status().isBadRequest());
        assertThrows(DataAccessException.class,
                () -> jdbc.update("update aqua_pond_prep_logs set notes = 'tampered' where id = ?::uuid", id));
    }
}
