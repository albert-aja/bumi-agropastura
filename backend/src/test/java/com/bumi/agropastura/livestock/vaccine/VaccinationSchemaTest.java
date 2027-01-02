package com.bumi.agropastura.livestock.vaccine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Migration 039: vaccination shot, schedule and postponement tables, their guards and read access. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class VaccinationSchemaTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String OTHER_FARM = "c0000000-0000-0000-0000-000000000002";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired VaccinationService vaccinations;

    private String group;
    private String animal;

    @Test
    void vaccinationReadsRequireLivestockScope() throws Exception {
        jdbc.update("update farm_memberships set scopes = array['inventory'] where farm_id = ?::uuid"
                + " and user_id = ?::uuid", FARM, OPERATOR);
        mvc.perform(get("/api/v1/farms/{farmId}/livestock/vaccinations/unnamed", FARM)
                        .with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isForbidden());
    }

    @BeforeEach
    void herd() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String pen = insert("insert into livestock_pens (farm_id, code, name) values (?::uuid, ?, 'Barn')",
                FARM, "P-" + suffix);
        group = insert("insert into animal_groups (farm_id, code, name, species, pen_id, initial_head)"
                + " values (?::uuid, ?, 'Herd', 'cattle', ?::uuid, 5)", FARM, "G-" + suffix, pen);
        animal = insert("insert into lvs_animals (organization_id, farm_id, group_id, tag, sex, created_by)"
                + " values (?::uuid, ?::uuid, ?::uuid, ?, 'female', ?::uuid)", ORG, FARM, group, "T-" + suffix,
                OPERATOR);
    }

    // ------------------------------------------------------------------ helpers

    private String insert(String sql, Object... args) {
        return jdbc.queryForObject(sql + " returning id", String.class, args);
    }

    private String event() {
        String id = UUID.randomUUID().toString();
        jdbc.update("insert into livestock_events (id, farm_id, group_id, event_type, head, observed_at, recorded_by)"
                + " values (?::uuid, ?::uuid, ?::uuid, 'vaccination', 5, now(), ?::uuid)", id, FARM, group, OPERATOR);
        return id;
    }

    private String shot(String event) {
        return insert("insert into lvs_vaccinations (event_id, farm_id, group_id, disease, dose, vaccine, given_on,"
                + " elsewhere, untagged_heads, untagged_total, created_by) values (?::uuid, ?::uuid, ?::uuid,"
                + " 'PMK', 'first', 'Aftopor', current_date, false, 4, 4, ?::uuid)", event, FARM, group, OPERATOR);
    }

    private String schedule() {
        return insert("insert into lvs_vaccine_schedules (farm_id, disease, active, species, first_age_days,"
                + " first_age_dam_days, dose2_gap_days, repeat_days, vet_name, confirmed_on, valid_from, created_by)"
                + " values (?::uuid, 'PMK', true, array['cattle'], 90, 90, 28, 180, 'drh. Sari', current_date,"
                + " current_date, ?::uuid)", FARM, OPERATOR);
    }

    private void voidShot(String shot) {
        assertEquals(1, jdbc.update("update lvs_vaccinations set voided_at = now(), voided_by = ?::uuid,"
                + " void_reason = 'wrong herd' where id = ?::uuid", OPERATOR, shot));
    }

    /** A savepoint keeps the test transaction usable after Postgres refuses a statement. */
    private void refused(String why, Runnable statement) {
        jdbc.execute("savepoint refused");
        DataAccessException e = assertThrows(DataAccessException.class, statement::run);
        jdbc.execute("rollback to savepoint refused");
        String message = e.getMostSpecificCause().getMessage();
        assertEquals(true, message.contains(why), message);
    }

    private void expectVisibleRows(String user, int rows) {
        jdbc.queryForObject("select set_config('request.jwt.claim.sub', ?, true)", String.class, user);
        jdbc.execute("set local role authenticated");
        for (String table : new String[] {"lvs_vaccine_schedules", "lvs_vaccinations", "lvs_vaccination_animals",
                "lvs_vaccine_postponements"}) {
            assertEquals(rows, jdbc.queryForObject("select count(*) from " + table, Integer.class), table);
        }
        jdbc.execute("reset role");
    }

    // ------------------------------------------------------------------ tests

    @Test
    void detailCanOnlyBeVoidedOnce() {
        String shot = shot(event());
        refused("vaccination facts are immutable",
                () -> jdbc.update("update lvs_vaccinations set dose = 'repeat' where id = ?::uuid", shot));
        voidShot(shot);
        refused("vaccination facts are immutable", () -> voidShot(shot));
    }

    @Test
    void oneLiveDetailPerEvent() {
        String event = event();
        String first = shot(event);
        refused("ux_lvs_vaccinations_event", () -> shot(event));
        voidShot(first);
        shot(event);
    }

    @Test
    void schedulesAreAppendOnly() {
        String schedule = schedule();
        refused("append-only", () -> jdbc.update(
                "update lvs_vaccine_schedules set repeat_days = 365 where id = ?::uuid", schedule));
        refused("append-only", () -> jdbc.update(
                "delete from lvs_vaccine_schedules where id = ?::uuid", schedule));
    }

    @Test
    void otherFarmCannotReadShots() {
        schedule();
        String shot = shot(event());
        jdbc.update("insert into lvs_vaccination_animals (vaccination_id, animal_id, from_untagged)"
                + " values (?::uuid, ?::uuid, false)", shot, animal);
        jdbc.update("insert into lvs_vaccine_postponements (farm_id, disease, animal_id, until_on, reason,"
                + " created_by) values (?::uuid, 'PMK', ?::uuid, current_date + 7, 'sick', ?::uuid)",
                FARM, animal, OPERATOR);
        String outsider = UUID.randomUUID().toString();
        jdbc.update("insert into auth.users (id) values (?::uuid)", outsider);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role)"
                + " values (?::uuid, ?::uuid, 'field_operator')", ORG, outsider);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role)"
                + " values (?::uuid, ?::uuid, 'field_operator')", OTHER_FARM, outsider);

        expectVisibleRows(OPERATOR, 1);
        expectVisibleRows(outsider, 0);
    }

    @Test
    void demandForecastReadsLedgerQuantityWhenScheduleLinksInventoryItem() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String uom = jdbc.queryForObject("select code from uom_definitions limit 1", String.class);
        String wh = insert("insert into inv_warehouses (organization_id, farm_id, code, name, created_by)"
                + " values (?::uuid, ?::uuid, ?, 'Vet Store', ?::uuid)", ORG, FARM, "WH-" + suffix, OPERATOR);
        String bin = insert("insert into inv_bins (warehouse_id, farm_id, code, created_by)"
                + " values (?::uuid, ?::uuid, ?, ?::uuid)", wh, FARM, "BIN-" + suffix, OPERATOR);
        String item = insert("insert into inv_items (organization_id, code, name, category, uom_code, created_by)"
                + " values (?::uuid, ?, 'PMK Vaccine', 'veterinary', ?, ?::uuid)", ORG, "VAC-" + suffix, uom, OPERATOR);
        String lot = insert("insert into inv_lots (organization_id, farm_id, item_id, lot_code, created_by)"
                + " values (?::uuid, ?::uuid, ?::uuid, ?, ?::uuid)", ORG, FARM, item, "LOT-" + suffix, OPERATOR);
        jdbc.update("insert into inv_ledger (farm_id, item_id, lot_id, bin_id, movement_type, quantity,"
                + " reference_type, recorded_by) values (?::uuid, ?::uuid, ?::uuid, ?::uuid, 'receipt', 12,"
                + " 'manual', ?::uuid)", FARM, item, lot, bin, OPERATOR);
        jdbc.update("insert into lvs_vaccine_schedules (farm_id, disease, active, species, first_age_days,"
                + " first_age_dam_days, dose2_gap_days, repeat_days, vet_name, confirmed_on, valid_from,"
                + " inv_item_id, created_by) values (?::uuid, 'PMK', true, array['cattle'], 90, 90, 28, 180,"
                + " 'drh. Sari', current_date, current_date, ?::uuid, ?::uuid)", FARM, item, OPERATOR);

        VaccinationDtos.VaccinationDemandForecastDto forecast =
                vaccinations.demandForecast(UUID.fromString(FARM), 30);
        assertEquals(30, forecast.horizonDays());
        for (VaccinationDtos.VaccinationDemandItemDto row : forecast.items()) {
            if ("PMK".equals(row.disease())) {
                assertEquals(UUID.fromString(item), row.invItemId());
                assertEquals(0, BigDecimal.valueOf(12).compareTo(row.availableDoses()));
            }
        }
    }
}
