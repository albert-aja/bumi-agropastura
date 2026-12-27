package com.bumi.agropastura.livestock;

import com.bumi.agropastura.dto.CoreOpsDtos.GroupRequest;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.CalculationEngine;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.*;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import com.bumi.agropastura.livestock.HerdProfileService.AssignProfileRequest;
import com.bumi.agropastura.service.FaunaRationService;
import com.bumi.agropastura.service.HerdEventService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** PR 5 tests for dated herd profiles, FCR skipping for non-terminal herds, provenance refs, and fish herd refusal. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false",
        "bumi.jobs.enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class HerdProfileTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired HerdProfileService profiles;
    @Autowired HerdEventService herds;
    @Autowired FaunaRationService rations;
    @Autowired JdbcTemplate jdbc;

    private record Env(UUID orgId, UUID farmId, UUID userId, UUID penId, UUID poultryGroupId,
                       UUID broilerV, UUID layerV, UUID beefV) {}

    private Env setupEnv() {
        UUID userId = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values (?)", userId);
        UUID orgId = jdbc.queryForObject("insert into organizations (name) values (?) returning id",
                UUID.class, "Org Prof " + UUID.randomUUID().toString().substring(0, 6));
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", orgId, userId);
        UUID farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Prof Farm', 'UTC') returning id",
                UUID.class, orgId, "PF-" + UUID.randomUUID().toString().substring(0, 6));
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['all'])", farmId, userId);
        UUID penId = jdbc.queryForObject(
                "insert into livestock_pens (farm_id, code, name, area_m2) values (?, 'P1', 'Pen 1', 100) returning id",
                UUID.class, farmId);
        UUID groupId = jdbc.queryForObject(
                "insert into animal_groups (farm_id, pen_id, code, name, species, initial_head) values (?, ?, 'G1', 'Flock 1', 'poultry', 50) returning id",
                UUID.class, farmId, penId);
        UUID broilerV = versionOf("POULTRY_BROILER");
        UUID layerV = versionOf("POULTRY_LAYER");
        UUID beefV = versionOf("CATTLE_BEEF");
        return new Env(orgId, farmId, userId, penId, groupId, broilerV, layerV, beefV);
    }

    private UUID versionOf(String code) {
        return jdbc.queryForObject("""
                select v.id from species_profile_versions v
                  join species_profiles p on p.id = v.species_profile_id
                 where p.code = ? and p.organization_id is null
                 order by v.version desc limit 1
                """, UUID.class, code);
    }

    private static RationInput sampleRation(String species, Map<String, Double> maxFcr,
                                            String thresholdKey, String harvestMode) {
        LocalDate d = LocalDate.of(2026, 6, 15);
        RationConfig cfg = new RationConfig(3, 2, 0.8, 0.9, 0.8, 7, 3, 30, 7, maxFcr);
        List<DayInput> window = List.of(
                new DayInput(d.minusDays(2), 50, 0.1, Heat.NORMAL, 5.0, null),
                new DayInput(d.minusDays(1), 50, 0.1, Heat.NORMAL, 5.0, null),
                new DayInput(d, 50, 0.1, Heat.NORMAL, 5.0, null));
        List<Item> items = List.of(new Item("i1", "FEED", 0.1));
        List<Stock> stock = List.of(new Stock("i1", "FEED", 50.0, 5.0));
        Gain gain = new Gain(d.minusDays(10), d, 1.0, 1.1, 50.0, 50.0, true);
        return new RationInput(species, 50, true, window, items, stock, null, gain, cfg, thresholdKey, harvestMode);
    }

    @Test
    void noProfile_omitsThresholdKeyFromOutput() {
        FaunaRationModule m = new FaunaRationModule(sampleRation("poultry", Map.of("poultry", 2.0), null, null));
        CalculationContext ctx = new CalculationEngine().run(m, m.newContext());
        TelemetryResult res = m.resultOf(ctx);
        assertThat(res.outputs()).doesNotContainKey("thresholdKey");
        assertThat(res.outputs().get("fcr")).isNotNull();
    }

    @Test
    void layerKeyInConfig_winsOverPoultry() {
        FaunaRationModule m = new FaunaRationModule(sampleRation("poultry",
                Map.of("poultry", 50.0, "POULTRY_LAYER", 2.0), "POULTRY_LAYER", "terminal"));
        CalculationContext ctx = new CalculationEngine().run(m, m.newContext());
        TelemetryResult res = m.resultOf(ctx);
        assertThat(res.outputs().get("thresholdKey")).isEqualTo("POULTRY_LAYER");
        assertThat(ctx.alerts()).extracting(a -> a.code()).contains(FaunaRationModule.FCR);
    }

    @Test
    void layerKeyMissing_fallsBackToPoultry() {
        FaunaRationModule m = new FaunaRationModule(sampleRation("poultry",
                Map.of("poultry", 50.0), null, "terminal"));
        CalculationContext ctx = new CalculationEngine().run(m, m.newContext());
        TelemetryResult res = m.resultOf(ctx);
        assertThat(res.outputs()).doesNotContainKey("thresholdKey");
        assertThat(res.outputs().get("fcr")).isNotNull();
    }

    @Test
    void layerHerd_skipsWeightGainFcr() {
        FaunaRationModule m = new FaunaRationModule(sampleRation("poultry",
                Map.of("poultry", 1.5, "POULTRY_LAYER", 1.5), "POULTRY_LAYER", "recurring"));
        CalculationContext ctx = new CalculationEngine().run(m, m.newContext());
        TelemetryResult res = m.resultOf(ctx);
        assertThat(ctx.alerts()).extracting(a -> a.code()).doesNotContain(FaunaRationModule.FCR);
        assertThat(res.outputs().get("fcr")).isNull();
        assertThat(res.outputs().get("runwayDays")).isEqualTo(10.0);
        assertThat(ctx.traceV2().stream().anyMatch(t ->
                "fcr".equals(t.step())
                        && t.note() != null
                        && t.note().contains("weight-gain feed conversion does not fit this herd's purpose")))
                .isTrue();
    }

    @Test
    @Transactional
    void profileChange_keepsEarlierDays() {
        Env e = setupEnv();
        profiles.assign(e.farmId(), e.orgId(), e.userId(), e.poultryGroupId(),
                new AssignProfileRequest(e.broilerV(), LocalDate.of(2026, 5, 1)));
        profiles.assign(e.farmId(), e.orgId(), e.userId(), e.poultryGroupId(),
                new AssignProfileRequest(e.layerV(), LocalDate.of(2026, 6, 1)));

        assertThat(profiles.profileOn(e.farmId(), e.poultryGroupId(), LocalDate.of(2026, 5, 31)))
                .get().extracting(HerdProfileService.HerdProfile::code).isEqualTo("POULTRY_BROILER");
        assertThat(profiles.profileOn(e.farmId(), e.poultryGroupId(), LocalDate.of(2026, 6, 1)))
                .get().extracting(HerdProfileService.HerdProfile::code).isEqualTo("POULTRY_LAYER");
    }

    @Test
    @Transactional
    void profileOfAnotherSpecies_isRefused() {
        Env e = setupEnv();
        assertThatThrownBy(() -> profiles.assign(e.farmId(), e.orgId(), e.userId(), e.poultryGroupId(),
                new AssignProfileRequest(e.beefV(), LocalDate.of(2026, 6, 1))))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> jdbc.update("""
                insert into herd_profile_assignments (farm_id, group_id, species_profile_version_id, effective_from, created_by)
                values (?, ?, ?, '2026-06-01', ?)
                """, e.farmId(), e.poultryGroupId(), e.beefV(), e.userId()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @Transactional
    void profileOfAnotherOrganization_isRefused() {
        Env e = setupEnv();
        UUID otherOrg = jdbc.queryForObject("insert into organizations (name) values ('Other Org') returning id", UUID.class);
        UUID privP = jdbc.queryForObject(
                "insert into species_profiles (code, name, category, species_key, organization_id) values (?, 'Priv', 'poultry', 'poultry', ?) returning id",
                UUID.class, "PRIV-" + UUID.randomUUID().toString().substring(0, 5), otherOrg);
        UUID privV = jdbc.queryForObject(
                "insert into species_profile_versions (species_profile_id, version, params) values (?, 1, '{}'::jsonb) returning id",
                UUID.class, privP);

        assertThatThrownBy(() -> profiles.assign(e.farmId(), e.orgId(), e.userId(), e.poultryGroupId(),
                new AssignProfileRequest(privV, LocalDate.of(2026, 6, 1))))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @Transactional
    void newFishHerd_isRefused() {
        Env e = setupEnv();
        assertThatThrownBy(() -> herds.createGroup(e.farmId(),
                new GroupRequest("FISH1", "Fish Pond", "fish", e.penId(), 100)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rse.getReason()).contains("aquaculture");
                });
    }
}
