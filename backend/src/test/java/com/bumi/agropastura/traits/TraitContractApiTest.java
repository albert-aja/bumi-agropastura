package com.bumi.agropastura.traits;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** One read shape for the traits of all four engines. A trait an engine does not declare is null, never guessed. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class TraitContractApiTest {

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private final String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();

    @Test
    void aSpeciesVersionWithoutTraitsReportsThemAllMissing() throws Exception {
        enable("livestock");
        speciesVersion(ORG, "BARE-" + tag, null);

        Map<String, Object> p = profile("livestock", "BARE-" + tag, "");

        assertThat(p.get("source")).isEqualTo("org");
        assertThat(p.get("category")).isEqualTo("poultry");
        for (String trait : List.of("trackingMode", "trackingUnit", "capacityBasis", "usesFeed", "feedMode",
                "harvestMode", "outputTypes", "enabledCalcModules", "purpose")) {
            assertThat(p).as(trait).containsEntry(trait, null);
        }
        assertThat(strings(p, "missingTraits")).contains("trackingMode", "usesFeed", "enabledCalcModules");
    }

    @Test
    void anotherOrganizationsProfileIsNotListed() throws Exception {
        enable("livestock");
        UUID other = jdbc.queryForObject("insert into organizations (name) values (?) returning id",
                UUID.class, "Other " + tag);
        speciesVersion(other, "THEIRS-" + tag, null);

        assertThat(body("livestock", "")).doesNotContain("THEIRS-" + tag).contains("\"source\":\"global\"");
    }

    @Test
    void calcModuleKeysResolveToTheVersionInForceForTheOrganization() throws Exception {
        enable("livestock");
        speciesVersion(ORG, "CALC-" + tag, "{fauna.thi,no.such}");
        jdbc.update("insert into calc_config_versions (module, version, module_version, effective_from,"
                + " organization_id, config) values ('fauna.thi', 900, 7, date '2030-01-01', ?, '{}'::jsonb)", ORG);

        assertThat(modules(profile("livestock", "CALC-" + tag, "?asOf=2029-12-31")))
                .containsExactly("fauna.thi=1", "no.such=null");
        assertThat(modules(profile("livestock", "CALC-" + tag, "?asOf=2030-01-01")))
                .containsExactly("fauna.thi=7", "no.such=null");
    }

    @Test
    void aCropDeclaresNoSharedTraits() throws Exception {
        enable("crop_plantation");
        Map<String, Object> p = JsonPath.<List<Map<String, Object>>>read(body("crop_plantation", ""), "$").get(0);

        assertThat(p.get("category")).isNotNull();
        assertThat(p).containsEntry("trackingMode", null).containsEntry("usesFeed", null)
                .containsEntry("harvestMode", null).containsEntry("outputTypes", null);
    }

    @Test
    void anAquaProfileTakesTheVersionInForceAndItsCapacityBasis() throws Exception {
        enable("aquaculture");
        UUID profile = jdbc.queryForObject("insert into aqua_profiles (organization_id, code, name, commodity_group,"
                + " uses_feed) values (?, ?, 'Own mussel', 'bivalve', false) returning id", UUID.class,
                ORG, "AQ-" + tag);
        jdbc.update("insert into aqua_profile_versions (aqua_profile_id, version_no, effective_from, stocking_unit)"
                + " values (?, 1, date '2026-01-01', null), (?, 2, date '2030-01-01', 'kg_per_line_m')",
                profile, profile);

        Map<String, Object> now = profile("aquaculture", "AQ-" + tag, "?asOf=2029-01-01");
        assertThat(now).containsEntry("version", 1).containsEntry("capacityBasis", null)
                .containsEntry("usesFeed", false).containsEntry("feedMode", null);
        assertThat(profile("aquaculture", "AQ-" + tag, "?asOf=2030-01-01"))
                .containsEntry("version", 2).containsEntry("capacityBasis", "kg_per_line_m");
        assertThat(profile("aquaculture", "AQ-" + tag, "?asOf=2025-01-01"))
                .containsEntry("versionId", null).containsEntry("version", null).containsEntry("usesFeed", false);
    }

    @Test
    void aBioconversionProfileReportsItsOutputsAndDeclaresNoFeeding() throws Exception {
        enable("bioconversion_substrate");
        Map<String, Object> p = profile("bioconversion_substrate", "BSF_MAGGOT", "");

        assertThat(p.get("trackingUnit")).isNotNull();
        assertThat(p.get("harvestMode")).isNotNull();
        assertThat(strings(p, "outputTypes")).hasSizeGreaterThan(1);
        assertThat(p).containsEntry("usesFeed", null).containsEntry("feedMode", null);
    }

    @Test
    void unknownEngineDisabledModuleAndOutsiderAreRefused() throws Exception {
        enable("livestock");
        assertThat(call("mushrooms", "", SUPERVISOR).getResponse().getStatus()).isEqualTo(404);
        assertThat(call("livestock", "", UUID.randomUUID().toString()).getResponse().getStatus()).isEqualTo(403);
        jdbc.update("update org_module_configs set enabled = false where organization_id = ? and module_key = 'aquaculture'", ORG);
        jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, 'aquaculture', false)"
                + " on conflict (organization_id, module_key) do nothing", ORG);
        assertThat(call("aquaculture", "", SUPERVISOR).getResponse().getStatus()).isEqualTo(403);
    }

    private void enable(String module) {
        jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, ?, true)"
                + " on conflict (organization_id, module_key) do update set enabled = true", ORG, module);
    }

    private void speciesVersion(UUID org, String code, String calcModules) {
        UUID id = jdbc.queryForObject("insert into species_profiles (organization_id, code, name, category, species_key)"
                + " values (?, ?, ?, 'poultry', 'poultry') returning id", UUID.class, org, code, code);
        jdbc.update("insert into species_profile_versions (species_profile_id, version, params, enabled_calc_modules)"
                + " values (?, 1, '{}'::jsonb, ?::text[])", id, calcModules);
    }

    private MvcResult call(String engine, String query, String user) throws Exception {
        return mvc.perform(get("/api/v1/farms/" + FARM + "/trait-profiles/" + engine + query)
                .with(jwt().jwt(j -> j.subject(user)))).andReturn();
    }

    private String body(String engine, String query) throws Exception {
        MvcResult r = call(engine, query, SUPERVISOR);
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return r.getResponse().getContentAsString();
    }

    private Map<String, Object> profile(String engine, String code, String query) throws Exception {
        List<Map<String, Object>> found = JsonPath.read(body(engine, query), "$[?(@.code == '" + code + "')]");
        assertThat(found).hasSize(1);
        return found.get(0);
    }

    @SuppressWarnings("unchecked")
    private static List<String> strings(Map<String, Object> p, String field) {
        return (List<String>) p.get(field);
    }

    @SuppressWarnings("unchecked")
    private static List<String> modules(Map<String, Object> p) {
        return ((List<Map<String, Object>>) p.get("enabledCalcModules")).stream()
                .map(m -> m.get("key") + "=" + m.get("moduleVersion")).toList();
    }
}
