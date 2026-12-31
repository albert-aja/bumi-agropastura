package com.bumi.agropastura.health;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Alerts for due veterinary follow-ups (PostGIS). */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class VetFollowUpAlertsApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    UUID supervisor, operator, stranger, orgId, otherOrgId, farmId, otherFarmId;
    UUID penId, herdId, animalId, otherAnimalId;

    @BeforeEach
    void fixtures() {
        supervisor = UUID.randomUUID();
        operator = UUID.randomUUID();
        stranger = UUID.randomUUID();
        for (UUID u : List.of(supervisor, operator, stranger)) {
            jdbc.update("insert into auth.users(id) values (?)", u);
        }
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT Alerts') returning id", UUID.class);
        otherOrgId = jdbc.queryForObject("insert into organizations (name) values ('PT OtherCare') returning id", UUID.class);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, supervisor);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", orgId, operator);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", otherOrgId, stranger);

        farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Farm Care', 'UTC') returning id",
                UUID.class, orgId, "FC-" + UUID.randomUUID().toString().substring(0, 6));
        otherFarmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Other Farm', 'UTC') returning id",
                UUID.class, otherOrgId, "FO-" + UUID.randomUUID().toString().substring(0, 6));

        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['livestock'])", farmId, supervisor);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'field_operator', array['livestock'])", farmId, operator);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['all'])", otherFarmId, stranger);

        penId = jdbc.queryForObject("insert into livestock_pens (farm_id, code, name, is_quarantine) values (?, 'P1', 'Pen 1', false) returning id", UUID.class, farmId);
        UUID otherPenId = jdbc.queryForObject("insert into livestock_pens (farm_id, code, name, is_quarantine) values (?, 'OP1', 'Other Pen', false) returning id", UUID.class, otherFarmId);
        herdId = jdbc.queryForObject("insert into animal_groups (farm_id, code, name, species, pen_id, initial_head) values (?, 'H1', 'Herd 1', 'cattle', ?, 10) returning id", UUID.class, farmId, penId);
        UUID otherHerdId = jdbc.queryForObject("insert into animal_groups (farm_id, code, name, species, pen_id, initial_head) values (?, 'OH1', 'Other Herd', 'cattle', ?, 5) returning id", UUID.class, otherFarmId, otherPenId);

        animalId = jdbc.queryForObject(
                "insert into lvs_animals (organization_id, farm_id, group_id, tag, sex, created_by)"
                        + " values (?, ?, ?, 'TAG-CARE-01', 'female', ?) returning id",
                UUID.class, orgId, farmId, herdId, supervisor);
        otherAnimalId = jdbc.queryForObject(
                "insert into lvs_animals (organization_id, farm_id, group_id, tag, sex, created_by)"
                        + " values (?, ?, ?, 'TAG-OTHER-01', 'male', ?) returning id",
                UUID.class, otherOrgId, otherFarmId, otherHerdId, stranger);
    }

    @Autowired VetFollowUpAlerts vetAlerts;

    private UUID visit(int due) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into vet_visits (id, farm_id, group_id, animal_id, visit_date, observed_at, vet_name,"
                + " reason, follow_up_date, recorded_by) values (?,?,?,?, current_date - 20, now() - interval '20 days',"
                + " 'drh. Sari', 'Lameness', (now() at time zone 'UTC')::date + ?, ?)",
                id, farmId, herdId, animalId, due, supervisor);
        return id;
    }

    private List<String> statuses() {
        return jdbc.queryForList("select status from anomaly_alerts where farm_id = ? and code = 'VET_FOLLOW_UP_DUE'",
                String.class, farmId);
    }

    @Test
    void raisesOneWarningOnTheDueDateAndNotBefore() {
        visit(1);
        vetAlerts.sweep();
        assertThat(statuses()).isEmpty();
        jdbc.update("delete from anomaly_alerts where farm_id = ?", farmId);
        visit(0);
        vetAlerts.sweep();
        assertThat(statuses()).containsExactly("OPEN");
        assertThat(jdbc.queryForObject("select severity || ' ' || message from anomaly_alerts where farm_id = ?",
                String.class, farmId)).startsWith("WARNING Follow-up for TAG-CARE-01 was due on ");
    }

    @Test
    void runningTwiceKeepsOneAlert() {
        visit(-1);
        vetAlerts.sweep();
        vetAlerts.sweep();
        assertThat(statuses()).containsExactly("OPEN");
    }

    @Test
    void resolvesWhenTheFollowUpIsClosed() {
        UUID due = visit(-1);
        vetAlerts.sweep();
        jdbc.update("insert into vet_follow_up_closures (id, farm_id, visit_id, note, closed_by)"
                + " values (?, ?, ?, 'done', ?)", UUID.randomUUID(), farmId, due, supervisor);
        vetAlerts.sweep();
        assertThat(statuses()).containsExactly("RESOLVED");
    }

    @Test
    void resolvesWhenTheModuleIsTurnedOff() {
        visit(-1);
        vetAlerts.sweep();
        jdbc.update("insert into org_module_configs (organization_id, module_key, enabled)"
                + " values (?, 'health_biosecurity', false)"
                + " on conflict (organization_id, module_key) do update set enabled = false", orgId);
        vetAlerts.sweep();
        assertThat(statuses()).containsExactly("RESOLVED");
    }
}
