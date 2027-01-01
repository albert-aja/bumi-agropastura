package com.bumi.agropastura.cycles;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
class CycleTargetApiTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String MANAGER = "b0000000-0000-0000-0000-000000000002";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";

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
                + " and module_key in ('aquaculture', 'crop_plantation', 'livestock', 'ag_business')", ORG);
    }

    @Test
    void newestTargetWins() throws Exception {
        UUID pond = pond("active");
        save(SUPERVISOR, "aqua_cohort", pond, "{'yieldKg':900}").andExpect(status().isOk());
        save(SUPERVISOR, "aqua_cohort", pond, "{'yieldKg':1000,'survivalPct':90,'fcr':1.2,'endOn':'2026-04-30'}")
                .andExpect(status().isOk());

        read(OPERATOR, "aqua_cohort", pond).andExpect(status().isOk())
                .andExpect(jsonPath("$.current.yieldKg").value(1000.0))
                .andExpect(jsonPath("$.current.survivalPct").value(90.0))
                .andExpect(jsonPath("$.current.fcr").value(1.2))
                .andExpect(jsonPath("$.current.endOn").value("2026-04-30"))
                .andExpect(jsonPath("$.locked").value(false));
    }

    @Test
    void pondSuggestsProfileFcr() throws Exception {
        UUID version = UUID.randomUUID();
        jdbc.update("insert into aqua_profile_versions (id, aqua_profile_id, version_no, effective_from, target_fcr)"
                + " select ?, id, 999, date '2026-01-01', 1.35 from aqua_profiles"
                + " where code = 'CATFISH' and organization_id is null", version);
        UUID pond = pond("active");
        jdbc.update("update aqua_cohorts set aqua_profile_version_id = ? where id = ?", version, pond);

        read(OPERATOR, "aqua_cohort", pond).andExpect(status().isOk())
                .andExpect(jsonPath("$.suggested.fcr").value(1.35))
                .andExpect(jsonPath("$.current.fcr").doesNotExist());
    }

    @Test
    void broilerSuggestsPlacedOnPlusCullingDays() throws Exception {
        UUID flock = herd("poultry", "2026-06-01", null);
        jdbc.update("insert into herd_profile_assignments (id, farm_id, group_id, species_profile_version_id,"
                        + " effective_from, created_by) select ?, ?::uuid, ?, v.id, date '2026-06-01', ?::uuid"
                        + " from species_profile_versions v join species_profiles p on p.id = v.species_profile_id"
                        + " where p.code = 'POULTRY_BROILER' and p.organization_id is null"
                        + " order by v.version desc limit 1",
                UUID.randomUUID(), FARM, flock, MANAGER);

        // 35 days including the placement day
        read(OPERATOR, "herd", flock).andExpect(status().isOk())
                .andExpect(jsonPath("$.suggested.endOn").value("2026-07-05"));
    }

    @Test
    void closedCycleRefusesTargets() throws Exception {
        UUID pond = pond("harvested");
        UUID batch = batch("closed");
        UUID flock = herd("goat", null, "2026-03-01");

        save(SUPERVISOR, "aqua_cohort", pond, "{'yieldKg':1}").andExpect(status().isConflict());
        save(SUPERVISOR, "batch", batch, "{'yieldKg':1}").andExpect(status().isConflict());
        save(SUPERVISOR, "herd", flock, "{'yieldKg':1}").andExpect(status().isConflict());
        read(OPERATOR, "batch", batch).andExpect(jsonPath("$.locked").value(true));
    }

    @Test
    void endBeforeStartIsRefused() throws Exception {
        save(SUPERVISOR, "batch", batch("active"), "{'endOn':'2026-01-09'}").andExpect(status().isBadRequest());
        save(SUPERVISOR, "batch", batch("active"), "{'endOn':'2026-01-10'}").andExpect(status().isOk());
    }

    @Test
    void survivalOnACropIsRefused() throws Exception {
        UUID batch = batch("active");
        save(SUPERVISOR, "batch", batch, "{'survivalPct':90}").andExpect(status().isBadRequest());
        save(SUPERVISOR, "batch", batch, "{'fcr':1.2}").andExpect(status().isBadRequest());
    }

    @Test
    void impossibleNumbersAreRefused() throws Exception {
        UUID pond = pond("active");
        save(SUPERVISOR, "aqua_cohort", pond, "{'yieldKg':0}").andExpect(status().isBadRequest());
        save(SUPERVISOR, "aqua_cohort", pond, "{'survivalPct':101}").andExpect(status().isBadRequest());
        save(SUPERVISOR, "aqua_cohort", pond, "{'fcr':1000000}").andExpect(status().isBadRequest());
        save(SUPERVISOR, "nothing", pond, "{}").andExpect(status().isBadRequest());
    }

    @Test
    void fieldOperatorCannotSave() throws Exception {
        save(OPERATOR, "batch", batch("active"), "{'yieldKg':1}").andExpect(status().isForbidden());
    }

    @Test
    void supervisorDoesNotSeeOrSetCost() throws Exception {
        UUID pond = pond("active");
        save(MANAGER, "aqua_cohort", pond, "{'unitCostIdr':18000}").andExpect(status().isOk())
                .andExpect(jsonPath("$.current.unitCostIdr").value(18000.0));

        save(SUPERVISOR, "aqua_cohort", pond, "{'unitCostIdr':1}").andExpect(status().isForbidden());
        save(SUPERVISOR, "aqua_cohort", pond, "{'yieldKg':1000}").andExpect(status().isOk())
                .andExpect(jsonPath("$.current.unitCostIdr").doesNotExist());
        read(SUPERVISOR, "aqua_cohort", pond)
                .andExpect(jsonPath("$.current.unitCostIdr").doesNotExist());
        // the supervisor's save kept the manager's cost target
        read(MANAGER, "aqua_cohort", pond)
                .andExpect(jsonPath("$.current.unitCostIdr").value(18000.0))
                .andExpect(jsonPath("$.current.yieldKg").value(1000.0));
    }

    @Test
    void costNeedsTheBusinessModule() throws Exception {
        UUID pond = pond("active");
        save(MANAGER, "aqua_cohort", pond, "{'unitCostIdr':18000}").andExpect(status().isOk());
        jdbc.update("update org_module_configs set enabled = false where organization_id = ?::uuid"
                + " and module_key = 'ag_business'", ORG);

        read(MANAGER, "aqua_cohort", pond).andExpect(jsonPath("$.current.unitCostIdr").doesNotExist());
        save(MANAGER, "aqua_cohort", pond, "{'unitCostIdr':1}").andExpect(status().isForbidden());
    }

    @Test
    void otherFarmIsRefused() throws Exception {
        UUID other = UUID.randomUUID();
        jdbc.update("insert into farms (id, organization_id, code, name) values (?, ?::uuid, ?, 'Other')",
                other, ORG, "X-" + suffix());

        // the manager may use both farms, but the cycle belongs to only one
        UUID batch = batch("active");
        mvc.perform(get("/api/v1/farms/" + other + "/cycles/batch/" + batch + "/targets")
                        .with(jwt().jwt(j -> j.subject(MANAGER))))
                .andExpect(status().isForbidden());
        save(OPERATOR.replace('4', '9'), "batch", batch, "{'yieldKg':1}").andExpect(status().isForbidden());
    }

    @Test
    void rowsCannotBeChanged() throws Exception {
        UUID pond = pond("active");
        save(SUPERVISOR, "aqua_cohort", pond, "{'yieldKg':1}").andExpect(status().isOk());

        assertThrows(DataAccessException.class,
                () -> jdbc.update("update cycle_targets set target_yield_kg = 2 where subject_id = ?", pond));
    }

    private ResultActions read(String user, String type, UUID subject) throws Exception {
        return mvc.perform(get(url(type, subject)).with(jwt().jwt(j -> j.subject(user))));
    }

    private ResultActions save(String user, String type, UUID subject, String body) throws Exception {
        return mvc.perform(put(url(type, subject)).with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_JSON).content(body.replace('\'', '"')));
    }

    private static String url(String type, UUID subject) {
        return "/api/v1/farms/" + FARM + "/cycles/" + type + "/" + subject + "/targets";
    }

    private static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private UUID pond(String status) {
        UUID unit = UUID.randomUUID();
        jdbc.update("insert into water_units (id, farm_id, code, name, unit_type, water_type)"
                + " values (?,?::uuid,?,'Pond','earthen_pond','freshwater')", unit, FARM, "U-" + suffix());
        UUID id = UUID.randomUUID();
        jdbc.update("insert into aqua_cohorts (id, farm_id, water_unit_id, aqua_profile_version_id, code, status,"
                        + " start_date, end_date) select ?,?::uuid,?, v.id, ?, ?, date '2026-01-10', ?::date"
                        + " from aqua_profile_versions v join aqua_profiles p on p.id = v.aqua_profile_id"
                        + " where p.code = 'CATFISH' and p.organization_id is null order by v.version_no desc limit 1",
                id, FARM, unit, "C-" + suffix(), status, "harvested".equals(status) ? "2026-03-01" : null);
        return id;
    }

    private UUID batch(String status) {
        UUID zone = UUID.randomUUID();
        jdbc.update("insert into zones (id, farm_id, block_id, code, name, zone_type, area_m2,"
                + " soil_profile_version_id) select ?, farm_id, block_id, ?, 'Zone', zone_type, area_m2,"
                + " soil_profile_version_id from zones where farm_id = ?::uuid limit 1", zone, "Z-" + suffix(), FARM);
        UUID id = UUID.randomUUID();
        jdbc.update("insert into batches (id, farm_id, zone_id, crop_profile_version_id, status, start_date,"
                        + " end_date, stage) select ?,?::uuid,?, v.id, ?, date '2026-01-10', ?::date, 'initial'"
                        + " from crop_profile_versions v limit 1",
                id, FARM, zone, status, "closed".equals(status) ? "2026-03-01" : null);
        return id;
    }

    private UUID herd(String species, String placedOn, String closedOn) {
        UUID pen = UUID.randomUUID();
        jdbc.update("insert into livestock_pens (id, farm_id, code, name) values (?,?::uuid,?,'Pen')",
                pen, FARM, "P-" + suffix());
        UUID id = UUID.randomUUID();
        jdbc.update("insert into animal_groups (id, farm_id, code, name, species, pen_id, initial_head, placed_on,"
                        + " closed_on) values (?,?::uuid,?,'Flock',?,?,100,?::date,?::date)",
                id, FARM, "H-" + suffix(), species, pen, placedOn, closedOn);
        return id;
    }
}
