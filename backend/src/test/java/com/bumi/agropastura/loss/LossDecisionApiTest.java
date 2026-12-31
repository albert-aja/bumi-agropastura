package com.bumi.agropastura.loss;

import com.bumi.agropastura.audit.AuditLogService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Sign-off and reversal. The harvest rejection is in {@code HarvestReviewTest}, which can run the calculations. */
class LossDecisionApiTest extends LossApiSupport {

    static final String REJECT = "{'decision':'rejected','note':'counted twice'}";
    static final String APPROVE_NO_PHOTO = "{'decision':'approved','noPhotoReason':'camera broken'}";

    @Autowired AuditLogService audit;

    @BeforeEach
    void rules() {
        rule("cattle_death", 1, null);
        rule("pond_mortality", 1, null);
        rule("cold_spoilage", null, 1);
    }

    // ------------------------------------------------------------------ who and how

    @Test
    void fieldOperatorCannotDecide() throws Exception {
        String herd = herdWithDeath(2);
        decide(OPERATOR, review(herd), APPROVE_NO_PHOTO).andExpect(status().isForbidden());
        assertEquals(0, decisions(herd));
    }

    @Test
    void supervisorWithoutTheRecordsScopeCannotDecide() throws Exception {
        String herd = herdWithDeath(2);
        String review = review(herd);
        jdbc.update("update farm_memberships set scopes = array['field_ops'] where user_id = ?::uuid", SUPERVISOR);
        decide(SUPERVISOR, review, REJECT).andExpect(status().isForbidden());
        list(SUPERVISOR, "pending").andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.lossType == 'cattle_death')]", hasSize(0)));
    }

    @Test
    void unknownReviewIsRefused() throws Exception {
        decide(SUPERVISOR, UUID.randomUUID().toString(), REJECT).andExpect(status().isForbidden());
    }

    @Test
    void reviewOfAnotherFarmIsRefused() throws Exception {
        String herd = herdWithDeath(2);
        String other = "c0000000-0000-0000-0000-000000000002";
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?::uuid, ?::uuid,"
                + " 'supervisor', array['all']) on conflict (farm_id, user_id) do update set role = excluded.role,"
                + " scopes = excluded.scopes", other, SUPERVISOR);
        String url = "/api/v1/farms/" + other + "/loss-reviews";
        // the caller is a supervisor there, so only the review's own farm can be the reason
        mvc.perform(get(url).with(jwt().jwt(j -> j.subject(SUPERVISOR)))).andExpect(status().isOk());
        send(SUPERVISOR, url + "/" + review(herd) + "/decision", REJECT).andExpect(status().isForbidden());
        assertEquals(0, decisions(herd));
        assertEquals(8, heads(herd));
    }

    @Test
    void approveWithoutPhotoNeedsReason() throws Exception {
        String herd = herdWithDeath(2);
        String review = review(herd);
        decide(SUPERVISOR, review, "{'decision':'approved'}").andExpect(status().isBadRequest());
        decide(SUPERVISOR, review, "{'decision':'approved','noPhotoReason':'  '}").andExpect(status().isBadRequest());
        photo(review, "pending");
        decide(SUPERVISOR, review, "{'decision':'approved'}").andExpect(status().isBadRequest());
        photo(review, "complete");
        decide(SUPERVISOR, review, "{'decision':'approved'}").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("approved"))
                .andExpect(jsonPath("$.photos", hasSize(1)));
        assertEquals(8, heads(herd));
    }

    @Test
    void rejectNeedsNote() throws Exception {
        String herd = herdWithDeath(2);
        decide(SUPERVISOR, review(herd), "{'decision':'rejected','note':' '}").andExpect(status().isBadRequest());
        decide(SUPERVISOR, review(herd), "{'decision':'maybe','note':'x'}").andExpect(status().isBadRequest());
        assertEquals(8, heads(herd));
    }

    @Test
    void secondDecisionIsConflict() throws Exception {
        String herd = herdWithDeath(2);
        String review = review(herd);
        decide(SUPERVISOR, review, REJECT).andExpect(status().isOk());
        decide(SUPERVISOR, review, REJECT).andExpect(status().isConflict());
        decide(SUPERVISOR, review, APPROVE_NO_PHOTO).andExpect(status().isConflict());
        assertEquals(1, decisions(herd));
        assertEquals(10, heads(herd));
    }

    @Test
    void retriedDecisionIsReplayed() throws Exception {
        String herd = herdWithDeath(2);
        String review = review(herd);
        String key = UUID.randomUUID().toString();
        for (int i = 0; i < 2; i++) {
            decide(SUPERVISOR, review, REJECT, key).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("rejected"));
        }
        assertEquals(1, decisions(herd));
        assertEquals(10, heads(herd));
    }

    @Test
    void selfSignIsRecorded() throws Exception {
        String own = group("cattle", 10);
        send(SUPERVISOR, FARM_API + "/livestock/head-events", "{'groupId':'" + own
                + "','eventType':'death','heads':1,'eventDate':'" + TODAY + "'}").andExpect(status().isCreated());
        decide(SUPERVISOR, review(own), APPROVE_NO_PHOTO).andExpect(status().isOk())
                .andExpect(jsonPath("$.selfSigned").value(true));
        decide(SUPERVISOR, review(herdWithDeath(1)), APPROVE_NO_PHOTO).andExpect(status().isOk())
                .andExpect(jsonPath("$.selfSigned").value(false));
    }

    @Test
    void listFiltersByStatus() throws Exception {
        String herd = herdWithDeath(2);
        String review = review(herd);
        String mine = "$[?(@.id == '" + review + "')]";
        list(SUPERVISOR, "pending").andExpect(status().isOk()).andExpect(jsonPath(mine, hasSize(1)))
                .andExpect(jsonPath(mine + ".subjectLabel", hasSize(1)));
        list(SUPERVISOR, "rejected").andExpect(jsonPath(mine, hasSize(0)));
        decide(SUPERVISOR, review, REJECT).andExpect(status().isOk());
        list(SUPERVISOR, "pending").andExpect(jsonPath(mine, hasSize(0)));
        list(SUPERVISOR, "rejected").andExpect(jsonPath(mine + ".decision.note").value("counted twice"));
        list(SUPERVISOR, "nonsense").andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ cattle

    @Test
    void rejectCattleRestoresHeadAndAnimal() throws Exception {
        String herd = group("cattle", 10);
        String animal = animal(herd);
        String event = animalDeath(herd, animal, OffsetDateTime.now().minusDays(2));
        assertEquals("dead", animalStatus(animal));
        decide(SUPERVISOR, review(herd), REJECT).andExpect(status().isOk());

        assertEquals(10, heads(herd));
        assertEquals("active", animalStatus(animal));
        // on the day of the death, so no day in between is left with a missing head
        assertEquals(1, jdbc.queryForObject("select count(*) from livestock_events a join livestock_events d"
                + " on d.id = a.reference_id join loss_decisions x on x.reversal_id = a.id"
                + " where a.event_type = 'adjustment' and a.head = 1 and d.id = ?::uuid"
                + " and a.observed_at = d.observed_at", Integer.class, event));
    }

    @Test
    void revivedAnimalCanDieAgainAndStaysDead() throws Exception {
        String herd = group("cattle", 10);
        String animal = animal(herd);
        animalDeath(herd, animal, OffsetDateTime.now().minusHours(2));
        decide(SUPERVISOR, review(herd), REJECT).andExpect(status().isOk());
        animalDeath(herd, animal, OffsetDateTime.now().minusMinutes(1));
        assertEquals("dead", animalStatus(animal));
        assertEquals(9, heads(herd));
        // the old rejection does not open the way back for the new death
        assertThrows(DataAccessException.class,
                () -> jdbc.update("update lvs_animals set status = 'active' where id = ?::uuid", animal));
    }

    @Test
    void rejectAfterAnimalLeftDoesNotReviveIt() throws Exception {
        String herd = group("cattle", 10);
        String animal = animal(herd);
        animalDeath(herd, animal, OffsetDateTime.now().minusHours(2));
        jdbc.execute("set local session_replication_role = replica");
        jdbc.update("update lvs_animals set status = 'sold' where id = ?::uuid", animal);
        jdbc.execute("set local session_replication_role = origin");
        decide(SUPERVISOR, review(herd), REJECT).andExpect(status().isOk());
        assertEquals("sold", animalStatus(animal));
        assertEquals(10, heads(herd));
    }

    @Test
    void rejectIsRefusedWhenTheTagIsUsedAgain() throws Exception {
        String herd = group("cattle", 10);
        String animal = animal(herd);
        animalDeath(herd, animal, OffsetDateTime.now().minusHours(2));
        String tag = jdbc.queryForObject("select tag from lvs_animals where id = ?::uuid", String.class, animal);
        registerAnimal(herd, tag);
        decide(SUPERVISOR, review(herd), REJECT).andExpect(status().isConflict());
        assertEquals("dead", animalStatus(animal));
    }

    @Test
    void rejectAfterTheRestWasRemovedLeavesOneHead() throws Exception {
        String herd = group("cattle", 3);
        death(herd, 1);
        String review = review(herd);
        send(SUPERVISOR, FARM_API + "/livestock/head-events", "{'groupId':'" + herd
                + "','eventType':'cull','heads':2,'eventDate':'" + TODAY + "'}").andExpect(status().isCreated());
        assertEquals(0, heads(herd));
        decide(SUPERVISOR, review, REJECT).andExpect(status().isOk());
        assertEquals(1, heads(herd));
    }

    @Test
    void rejectedDeathIsNotInForecastMortality() throws Exception {
        String herd = herdWithDeath(4);
        assertTrue(mortalitySpike(herd));
        decide(SUPERVISOR, review(herd), REJECT).andExpect(status().isOk());
        assertFalse(mortalitySpike(herd));
    }

    @Test
    void rejectedDeathDoesNotCountTowardTheDayTotal() throws Exception {
        rule("cattle_death", 3, null);
        String herd = group("cattle", 20);
        death(herd, 3);
        decide(SUPERVISOR, review(herd), REJECT).andExpect(status().isOk());
        death(herd, 1);
        assertEquals(1, reviews(herd));
    }

    @Test
    void rejectedDeathStaysInTheHerdForAVaccinationOfThatDay() throws Exception {
        String herd = group("cattle", 10);
        String animal = animal(herd);
        OffsetDateTime day = OffsetDateTime.now().minusDays(2);
        animalDeath(herd, animal, day);
        death(herd, UUID.randomUUID(), 2, day);
        for (String review : jdbc.queryForList("select id::text from loss_reviews where subject_id = ?::uuid",
                String.class, herd)) {
            decide(SUPERVISOR, review, REJECT).andExpect(status().isOk());
        }
        vaccinate(herd, animal, 10, day).andExpect(status().isConflict());
        vaccinate(herd, animal, 9, day).andExpect(status().is2xxSuccessful());
        // two days after its rejected death the animal is still there
        vaccinate(herd, animal, 9, OffsetDateTime.now().minusMinutes(1)).andExpect(status().is2xxSuccessful());
    }

    @Test
    void passportsLeaveOutRejectedDeaths() throws Exception {
        String herd = group("cattle", 10);
        String animal = animal(herd);
        animalDeath(herd, animal, OffsetDateTime.now().minusHours(1));
        String cohort = stockedCohort();
        pondDeath(cohort, now(), "'countQty':250");
        String unit = jdbc.queryForObject("select water_unit_id::text from aqua_cohorts where id = ?::uuid",
                String.class, cohort);
        List<String> passports = List.of("herd/" + herd, "animal/" + animal, "water_unit/" + unit);
        for (String p : passports) assertTrue(passport(p).contains("mortality"), p);
        decide(SUPERVISOR, review(herd), REJECT).andExpect(status().isOk());
        decide(SUPERVISOR, review(cohort), REJECT).andExpect(status().isOk());
        for (String p : passports) {
            String events = passport(p);
            assertFalse(events.contains("mortality") || events.contains("adjustment")
                    || events.contains("counted twice"), events);
        }
    }

    @Test
    void decisionIsInTheAuditLog() throws Exception {
        String herd = herdWithDeath(2);
        decide(SUPERVISOR, review(herd), REJECT).andExpect(status().isOk());
        var page = audit.list(UUID.fromString(FARM), null, null, UUID.fromString(SUPERVISOR), "loss_decision",
                "rejected", 10, 0);
        assertTrue(page.items().stream().anyMatch(e -> "counted twice".equals(e.reason())
                && "cattle_death".equals(e.detail())));
    }

    // ------------------------------------------------------------------ pond

    @Test
    void rejectPondRestoresSurvival() throws Exception {
        String cohort = stockedCohort();
        String death = pondDeath(cohort, now(), "'countQty':250");
        performance(cohort).andExpect(jsonPath("$.survivalPct").value(75.0));
        decide(SUPERVISOR, review(cohort), REJECT).andExpect(status().isOk());

        performance(cohort).andExpect(jsonPath("$.aliveCount").value(1000))
                .andExpect(jsonPath("$.survivalPct").value(100.0));
        list(SUPERVISOR, "rejected").andExpect(jsonPath("$[?(@.recordId == '" + death + "')]", hasSize(1)));
        // neither the rejected death nor the entry that cancels it can be corrected back in
        String voided = jdbc.queryForObject("select id::text from aqua_cohort_events where corrects_event_id = ?::uuid"
                + " and voided", String.class, death);
        for (String target : List.of(death, voided)) {
            send(OPERATOR, AQUA + "/cohorts/" + cohort + "/events", "{'eventType':'mortality','eventAt':'" + now()
                    + "','countQty':5,'correctsEventId':'" + target + "'}").andExpect(status().isConflict());
        }
    }

    @Test
    void correctedPondDeathLeavesTheListAndCannotBeDecided() throws Exception {
        String cohort = stockedCohort();
        String first = pondDeath(cohort, now(), "'countQty':250");
        String review = review(cohort);
        String second = pondDeath(cohort, now(), "'countQty':40,'correctsEventId':'" + first + "'");
        list(SUPERVISOR, "pending").andExpect(jsonPath("$[?(@.recordId == '" + first + "')]", hasSize(0)))
                .andExpect(jsonPath("$[?(@.recordId == '" + second + "')]", hasSize(1)));
        decide(SUPERVISOR, review, REJECT).andExpect(status().isConflict());
        assertEquals(0, decisions(cohort));
        performance(cohort).andExpect(jsonPath("$.aliveCount").value(960));
    }

    // ------------------------------------------------------------------ cold room

    @Test
    void rejectColdRestoresKg() throws Exception {
        String lot = lot();
        String movement = spoil(lot, 12);
        decide(SUPERVISOR, review(lot), REJECT).andExpect(status().isOk());
        assertEquals(0, balance(lot));
        assertEquals(1, jdbc.queryForObject("select count(*) from cold_lot_movements r join cold_lot_movements s"
                + " on s.id = r.reverses_movement_id where r.movement_type = 'REVERSAL' and r.quantity_kg = 12"
                + " and s.id = ?::uuid and r.moved_at = s.moved_at"
                + " and r.cold_room_id is not distinct from s.cold_room_id", Integer.class, movement));
    }

    @Test
    void rejectColdDoesNotRestoreTwice() throws Exception {
        String lot = lot();
        String movement = spoil(lot, 12);
        reverse(lot, movement, 12);
        decide(SUPERVISOR, review(lot), REJECT).andExpect(status().isOk())
                .andExpect(jsonPath("$.decision.reversalId").isEmpty());
        assertEquals(0, balance(lot));

        String partly = lot();
        reverse(partly, spoil(partly, 12), 5);
        decide(SUPERVISOR, review(partly), REJECT).andExpect(status().isOk());
        assertEquals(0, balance(partly));
    }

    @Test
    void manualReversalAfterARejectionIsRefused() throws Exception {
        String lot = lot();
        String movement = spoil(lot, 12);
        decide(SUPERVISOR, review(lot), REJECT).andExpect(status().isOk());
        reversal(lot, movement, 12).andExpect(status().isConflict());
        assertEquals(0, balance(lot));
    }

    @Test
    void spoilageIsNotReversedTwice() throws Exception {
        String lot = lot();
        String movement = spoil(lot, 12);
        reverse(lot, movement, 5);
        reversal(lot, movement, 8).andExpect(status().isConflict());
        reverse(lot, movement, 7);
        reversal(lot, movement, 12).andExpect(status().isConflict());
        assertEquals(0, balance(lot));
    }

    @Test
    void reversalOfAnotherLotsMovementIsRefused() throws Exception {
        String lot = lot();
        String movement = spoil(lot, 12);
        reversal(lot(), movement, 12).andExpect(status().isBadRequest());
        decide(SUPERVISOR, review(lot), REJECT).andExpect(status().isOk());
        assertEquals(0, balance(lot));
    }

    @Test
    void onlyAFullReversalTakesASpoilageOutOfTheDayTotal() throws Exception {
        rule("cold_spoilage", null, 10);
        String lot = lot();
        reverse(lot, spoil(lot, 6), 1);
        spoil(lot, 5);
        assertEquals(2, reviews(lot));

        String full = lot();
        reverse(full, spoil(full, 6), 6);
        spoil(full, 5);
        assertEquals(0, reviews(full));
    }

    // ------------------------------------------------------------------ helpers

    String herdWithDeath(int head) throws Exception {
        String herd = group("cattle", 10);
        death(herd, head);
        return herd;
    }

    String review(String subject) {
        return jdbc.queryForObject("select id::text from loss_reviews where subject_id = ?::uuid"
                + " order by created_at limit 1", String.class, subject);
    }

    int decisions(String subject) {
        return jdbc.queryForObject("select count(*) from loss_decisions d join loss_reviews r on r.id = d.review_id"
                + " where r.subject_id = ?::uuid", Integer.class, subject);
    }

    ResultActions decide(String user, String review, String body) throws Exception {
        return decide(user, review, body, UUID.randomUUID().toString());
    }

    ResultActions decide(String user, String review, String body, String key) throws Exception {
        return mvc.perform(post(FARM_API + "/loss-reviews/" + review + "/decision")
                .with(jwt().jwt(j -> j.subject(user))).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body.replace('\'', '"')));
    }

    ResultActions list(String user, String status) throws Exception {
        return mvc.perform(get(FARM_API + "/loss-reviews").param("status", status)
                .with(jwt().jwt(j -> j.subject(user))));
    }

    @Test
    void eventListsSayTheStateOfALoss() throws Exception {
        String herd = group("cattle", 10);
        String death = animalDeath(herd, animal(herd), OffsetDateTime.now().minusDays(2));
        herdEvents(herd).andExpect(jsonPath("$[?(@.id == '" + death + "')].lossStatus", contains("pending")));
        decide(SUPERVISOR, review(herd), REJECT).andExpect(status().isOk());
        herdEvents(herd).andExpect(jsonPath("$[?(@.id == '" + death + "')].lossStatus", contains("rejected")))
                .andExpect(jsonPath("$[?(@.type == 'adjustment')].lossStatus", contains("rejected")));

        String cohort = stockedCohort();
        String dead = pondDeath(cohort, now(), "'countQty':250");
        cohortEvents(cohort).andExpect(jsonPath("$[?(@.id == '" + dead + "')].lossStatus", contains("pending")))
                .andExpect(jsonPath("$[?(@.eventType == 'stocking')].lossStatus", contains(nullValue())));
    }

    ResultActions herdEvents(String herd) throws Exception {
        return mvc.perform(get(FARM_API + "/animal-groups/" + herd + "/events")
                .with(jwt().jwt(j -> j.subject(SUPERVISOR)))).andExpect(status().isOk());
    }

    ResultActions cohortEvents(String cohort) throws Exception {
        return mvc.perform(get(AQUA + "/cohorts/" + cohort + "/events")
                .with(jwt().jwt(j -> j.subject(SUPERVISOR)))).andExpect(status().isOk());
    }

    void photo(String review, String status) {
        jdbc.update("insert into attachments (client_id, farm_id, subject_type, subject_id, file_name, content_type,"
                + " byte_size, sha256, status, uploaded_by) select gen_random_uuid(), farm_id, 'livestock_event',"
                + " record_id, 'a.jpg', 'image/jpeg', 1, repeat('a', 64), ?, recorded_by from loss_reviews"
                + " where id = ?::uuid", status, review);
    }

    String animal(String herd) throws Exception {
        return registerAnimal(herd, "T-" + suffix());
    }

    String registerAnimal(String herd, String tag) throws Exception {
        return idOf(send(SUPERVISOR, FARM_API + "/livestock/animals", "{'groupId':'" + herd + "','tag':'" + tag
                + "','sex':'female'}"));
    }

    String animalStatus(String animal) {
        return jdbc.queryForObject("select status from lvs_animals where id = ?::uuid", String.class, animal);
    }

    String animalDeath(String herd, String animal, OffsetDateTime at) throws Exception {
        String id = UUID.randomUUID().toString();
        send(OPERATOR, FARM_API + "/animal-groups/" + herd + "/events", "{'id':'" + id
                + "','type':'mortality','head':1,'animalId':'" + animal + "','observedAt':'" + at + "'}")
                .andExpect(status().is2xxSuccessful());
        return id;
    }

    String passport(String asset) throws Exception {
        String body = mvc.perform(get(FARM_API + "/passport/" + asset).with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.recentEvents").toString();
    }

    ResultActions vaccinate(String herd, String animal, int untagged, OffsetDateTime at) throws Exception {
        return send(SUPERVISOR, FARM_API + "/livestock/vaccinations", "{'id':'" + UUID.randomUUID() + "','groupId':'" + herd
                + "','disease':'PMK','dose':'repeat','vaccine':'Aftopor','givenAt':'" + at + "','withdrawalDays':0,"
                + "'elsewhere':false,'animalIds':['" + animal + "'],'untaggedHeads':" + untagged + "}");
    }

    boolean mortalitySpike(String herd) throws Exception {
        String code = jdbc.queryForObject("select code from animal_groups where id = ?::uuid", String.class, herd);
        String body = mvc.perform(get(FARM_API + "/forecasts/summary").with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<Object> flags = JsonPath.read(body, "$..[?(@.code == 'MORTALITY_SPIKE')]");
        return flags.toString().contains(code);
    }

    String stockedCohort() throws Exception {
        String cohort = cohort();
        idOf(send(OPERATOR, AQUA + "/cohorts/" + cohort + "/events", "{'eventType':'stocking','eventAt':'"
                + OffsetDateTime.now().minusDays(20) + "','countQty':1000}"));
        return cohort;
    }

    ResultActions performance(String cohort) throws Exception {
        return mvc.perform(get(AQUA + "/cohorts/" + cohort + "/performance")
                .with(jwt().jwt(j -> j.subject(SUPERVISOR)))).andExpect(status().isOk());
    }

    String spoil(String lot, int kg) throws Exception {
        return idOf(send(OPERATOR, COLD + "/lots/" + lot + "/movements", spoilage(-kg, ",'reason':'power cut'")));
    }

    void reverse(String lot, String movement, int kg) throws Exception {
        reversal(lot, movement, kg).andExpect(status().isCreated());
    }

    ResultActions reversal(String lot, String movement, int kg) throws Exception {
        return send(OPERATOR, COLD + "/lots/" + lot + "/movements", "{'id':'" + UUID.randomUUID()
                + "','movementType':'REVERSAL','movedAt':'" + now() + "','quantityKg':" + kg
                + ",'reversesMovementId':'" + movement + "'}");
    }

    int balance(String lot) {
        return jdbc.queryForObject("select sum(quantity_kg) from cold_lot_movements where lot_id = ?::uuid",
                Integer.class, lot);
    }
}
