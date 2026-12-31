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

/** Veterinary follow-up due list (PostGIS). */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class VetFollowUpApiTest {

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
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT Follow') returning id", UUID.class);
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

    @Autowired VetFollowUpService followUps;

    /** A visit seen {@code seen} days from today, asking for a follow-up {@code due} days from today (or none). */
    private UUID visit(UUID animal, UUID herd, int seen, Integer due) {
        UUID id = UUID.randomUUID();
        LocalDate day = LocalDate.now(ZoneOffset.UTC).plusDays(seen);
        jdbc.update("insert into vet_visits (id, farm_id, group_id, animal_id, visit_date, observed_at, vet_name,"
                        + " reason, follow_up_date, recorded_by) values (?,?,?,?,?,?,'drh. Sari','Check',?,?)",
                id, farmId, herd, animal, java.sql.Date.valueOf(day),
                java.sql.Timestamp.from(day.atStartOfDay(ZoneOffset.UTC).toInstant()),
                due == null ? null : java.sql.Date.valueOf(LocalDate.now(ZoneOffset.UTC).plusDays(due)), supervisor);
        return id;
    }

    private List<UUID> open() {
        return followUps.open(farmId, LocalDate.now(ZoneOffset.UTC), 14).stream()
                .map(HealthDtos.VetFollowUpDto::visitId).toList();
    }

    private org.springframework.test.web.servlet.ResultActions close(UUID user, UUID visit, String note)
            throws Exception {
        return mvc.perform(post("/api/v1/farms/{farmId}/health/vet-follow-ups/{visitId}/complete", farmId, visit)
                .with(jwt().jwt(j -> j.subject(user.toString())))
                .header("Idempotency-Key", "close-" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":\"" + UUID.randomUUID() + "\",\"note\":\"" + note + "\"}"));
    }

    @Test
    void listsOverdueAndNextFourteenDaysOldestFirst() {
        UUID later = visit(animalId, herdId, -20, 14);
        UUID overdue = visit(null, herdId, -20, -3);
        visit(null, null, -20, 15);
        assertThat(open()).containsExactly(overdue, later);
        assertThat(followUps.open(farmId, LocalDate.now(ZoneOffset.UTC), 14).get(0).daysOverdue()).isEqualTo(3);
    }

    @Test
    void laterVisitNearTheDueDateClosesIt() {
        visit(animalId, herdId, -20, -5);
        visit(animalId, herdId, -8, null);
        assertThat(open()).isEmpty();
    }

    @Test
    void laterVisitLongBeforeTheDueDateDoesNotCloseIt() {
        UUID due = visit(animalId, herdId, -20, -5);
        visit(animalId, herdId, -9, null);
        assertThat(open()).containsExactly(due);
    }

    @Test
    void earlierVisitWithItsOwnFollowUpReplacesIt() {
        visit(animalId, herdId, -20, -5);
        UUID newer = visit(animalId, herdId, -19, 3);
        assertThat(open()).containsExactly(newer);
    }

    @Test
    void visitToAnotherAnimalOfTheHerdDoesNotCloseIt() {
        UUID due = visit(animalId, herdId, -20, -1);
        visit(null, herdId, 0, null);
        assertThat(open()).containsExactly(due);
    }

    @Test
    void voidedVisitIsGoneAndACorrectedDateCounts() {
        UUID first = visit(animalId, herdId, -20, -5);
        UUID corrected = UUID.randomUUID();
        jdbc.update("insert into vet_visits (id, farm_id, group_id, animal_id, visit_date, observed_at, vet_name,"
                + " reason, follow_up_date, recorded_by, corrects_id) select ?, farm_id, group_id, animal_id,"
                + " visit_date, observed_at, vet_name, reason, current_date + 30, recorded_by, id from vet_visits"
                + " where id = ?", corrected, first);
        assertThat(open()).isEmpty();
        UUID second = visit(null, herdId, -20, -5);
        jdbc.update("insert into vet_visits (id, farm_id, group_id, animal_id, visit_date, observed_at, vet_name,"
                + " reason, recorded_by, corrects_id, voided) select ?, farm_id, group_id, animal_id, visit_date,"
                + " observed_at, vet_name, reason, recorded_by, id, true from vet_visits where id = ?",
                UUID.randomUUID(), second);
        assertThat(open()).isEmpty();
    }

    private UUID correct(UUID visit, int due, String vetName) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into vet_visits (id, farm_id, group_id, animal_id, visit_date, observed_at, vet_name,"
                + " reason, follow_up_date, recorded_by, corrects_id) select ?, farm_id, group_id, animal_id,"
                + " visit_date, observed_at, ?, reason, ?, recorded_by, id from vet_visits where id = ?",
                id, vetName, java.sql.Date.valueOf(LocalDate.now(ZoneOffset.UTC).plusDays(due)), visit);
        return id;
    }

    @Test
    void aCorrectionWithANewDateReopensAClosedFollowUp() throws Exception {
        UUID first = visit(animalId, herdId, -20, -1);
        close(supervisor, first, "done").andExpect(status().isCreated());
        UUID corrected = correct(first, 10, "drh. Sari");
        assertThat(open()).containsExactly(corrected);
    }

    @Test
    void correctingACorrectionKeepsItClosed() throws Exception {
        UUID first = visit(animalId, herdId, -20, -1);
        close(supervisor, first, "done").andExpect(status().isCreated());
        correct(correct(first, -1, "drh. Sri"), -1, "drh. Sari W");
        assertThat(open()).isEmpty();
    }

    @Test
    void aVetCanCloseUnderTheApiRole() {
        UUID due = visit(animalId, herdId, -20, -1);
        UUID vet = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values (?)", vet);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role)"
                + " values (?, ?, 'field_operator')", orgId, vet);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes)"
                + " values (?, ?, 'vet', array['livestock'])", farmId, vet);
        jdbc.queryForObject("select set_config('request.jwt.claim.sub', ?, true)", String.class, vet.toString());
        jdbc.execute("set local role bumi_api");

        followUps.close(farmId, due, new HealthDtos.VetFollowUpCloseRequest(UUID.randomUUID(), "seen"), vet);

        assertThat(open()).isEmpty();
    }

    @Test
    void soldAnimalIsLeftOut() {
        visit(animalId, herdId, -20, -1);
        jdbc.update("update lvs_animals set status = 'sold' where id = ?", animalId);
        assertThat(open()).isEmpty();
    }

    @Test
    void closingNeedsANoteAndIsRefusedTwice() throws Exception {
        UUID due = visit(animalId, herdId, -20, -1);
        close(supervisor, due, "  ").andExpect(status().isBadRequest());
        close(supervisor, due, "Checked by phone").andExpect(status().isCreated());
        assertThat(open()).isEmpty();
        close(supervisor, due, "Again").andExpect(status().isConflict());
    }

    @Test
    void fieldOperatorCanReadButNotClose() throws Exception {
        UUID due = visit(animalId, herdId, -20, -1);
        mvc.perform(get("/api/v1/farms/{farmId}/health/vet-follow-ups", farmId)
                        .with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].animalTag").value("TAG-CARE-01"))
                .andExpect(jsonPath("$[0].daysOverdue").value(1));
        close(operator, due, "no").andExpect(status().isForbidden());
    }

    @Test
    void visitOfAnotherFarmCannotBeClosed() throws Exception {
        UUID foreign = UUID.randomUUID();
        jdbc.update("insert into vet_visits (id, farm_id, visit_date, observed_at, vet_name, reason,"
                + " follow_up_date, recorded_by) values (?, ?, current_date, now(), 'x', 'y', current_date, ?)",
                foreign, otherFarmId, stranger);
        close(supervisor, foreign, "no").andExpect(status().isForbidden());
    }

    @Test
    void dueDateFollowsTheFarmTimeZone() {
        jdbc.update("update farms set timezone = 'Asia/Jayapura' where id = ?", farmId);
        VetFollowUpService atLateUtc = new VetFollowUpService(jdbc,
                Clock.fixed(Instant.parse("2026-12-31T15:30:00Z"), ZoneId.of("UTC")));
        assertThat(atLateUtc.today(farmId)).isEqualTo(LocalDate.of(2027, 1, 1));
    }
}
