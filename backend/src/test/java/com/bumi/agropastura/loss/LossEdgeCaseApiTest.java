package com.bumi.agropastura.loss;

import com.bumi.agropastura.events.DomainEvent;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Manual adjustments, cold reversals, recalculation, trip deaths and culls, and reused tags. */
class LossEdgeCaseApiTest extends LossApiSupport {

    static final String OTHER_FARM = "c0000000-0000-0000-0000-000000000002";
    static final String REJECT = "{'decision':'rejected','note':'not dead'}";

    @Autowired TripLossHandler trips;

    @BeforeEach
    void rules() {
        rule("cattle_death", 1, null);
        rule("cold_spoilage", null, 1);
    }

    @Test
    void manualAdjustmentNeedsConfirmationBeforeADeathIsRejected() throws Exception {
        String herd = group("cattle", 10);
        death(herd, 2);
        adjust(herd, 2);
        String review = review(herd);
        row(review).andExpect(jsonPath(mine(review) + ".manualHeadsAdded").value(2));

        decide(review, REJECT).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MANUAL_ADJUSTMENT_SINCE_LOSS"));
        assertEquals(10, heads(herd));

        decide(review, "{'decision':'rejected','note':'not dead','confirmManualAdjustment':true}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.manualHeadsAdded").value(0));
        assertEquals(12, heads(herd));
    }

    @Test
    void unlinkedReversalCannotGiveBackMoreThanWasTaken() throws Exception {
        String lot = lot();
        intake(lot, 100);
        spoil(lot, -12);
        unlinked(lot, 20).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COLD_REVERSAL_EXCEEDS_REMOVED"));
        unlinked(lot, 5).andExpect(status().isCreated());
        // the rejection gives back only the 7 kg still missing
        decide(review(lot), REJECT).andExpect(status().isOk());
        assertEquals(100, balance(lot));
        unlinked(lot, 1).andExpect(status().isConflict());
        assertEquals(100, balance(lot));
    }

    @Test
    void rejectionAfterAFullUnlinkedReversalAppendsNothing() throws Exception {
        String lot = lot();
        intake(lot, 100);
        spoil(lot, -12);
        unlinked(lot, 12).andExpect(status().isCreated());
        decide(review(lot), REJECT).andExpect(status().isOk())
                .andExpect(jsonPath("$.decision.reversalId").doesNotExist());
        assertEquals(100, balance(lot));
    }

    @Test
    void rejectionQueuesResultsAlreadyCalculatedSinceTheLoss() throws Exception {
        String herd = group("cattle", 10);
        death(herd, 1);
        // a running job stands for a result calculated from the old ledger
        running("costing.batch", "herd", herd);
        decide(review(herd), REJECT).andExpect(status().isOk());
        assertEquals(1, pending("costing.batch", herd));
    }

    @Test
    void coldRejectionQueuesTheRoomAndTheLot() throws Exception {
        String lot = lot();
        String room = jdbc.queryForObject("insert into cold_rooms (farm_id, code, name) values (?::uuid, ?, 'Room')"
                + " returning id::text", String.class, FARM, "R-" + suffix());
        send(OPERATOR, COLD + "/lots/" + lot + "/movements", "{'id':'" + UUID.randomUUID() + "','coldRoomId':'" + room
                + "','movementType':'CHILL_IN','movedAt':'" + now() + "','quantityKg':100}")
                .andExpect(status().isCreated());
        spoil(lot, -12);
        String traceLot = jdbc.queryForObject("select trace_lot_id::text from cold_chain_lots where id = ?::uuid",
                String.class, lot);
        running("cold.storage", "cold_room", room);
        running("cold.unit_cost", "cold_room", room);
        running("costing.batch", "lot", traceLot);
        decide(review(lot), REJECT).andExpect(status().isOk());
        assertEquals(1, pending("cold.storage", room));
        assertEquals(1, pending("cold.unit_cost", room));
        assertEquals(1, pending("costing.batch", traceLot));
    }

    @Test
    void cullIsFlaggedAndItsRejectionBringsTheAnimalBack() throws Exception {
        String herd = group("cattle", 10);
        String animal = register(herd, "T-" + suffix());
        send(SUPERVISOR, FARM_API + "/livestock/head-events", "{'groupId':'" + herd + "','eventType':'cull','heads':1,"
                + "'animalId':'" + animal + "','eventDate':'" + TODAY + "'}").andExpect(status().isCreated());
        String review = review(herd);
        row(review).andExpect(jsonPath(mine(review) + ".eventKind").value("cull"));
        assertEquals(9, heads(herd));

        decide(review, REJECT).andExpect(status().isOk());
        assertEquals(10, heads(herd));
        assertEquals("active", jdbc.queryForObject("select status from lvs_animals where previous_id = ?::uuid",
                String.class, animal));
    }

    @Test
    void cullWithoutARuleIsNotFlagged() throws Exception {
        jdbc.update("delete from loss_rules where organization_id = ?::uuid", ORG);
        String herd = group("cattle", 10);
        send(SUPERVISOR, FARM_API + "/livestock/head-events", "{'groupId':'" + herd
                + "','eventType':'cull','heads':3,'eventDate':'" + TODAY + "'}").andExpect(status().isCreated());
        assertEquals(0, reviews(herd));
    }

    @Test
    void tripDeathsAreFlaggedAndCanBeRejected() throws Exception {
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?::uuid, ?::uuid,"
                + " 'supervisor', array['all']) on conflict (farm_id, user_id) do update set role = excluded.role,"
                + " scopes = excluded.scopes", OTHER_FARM, SUPERVISOR);
        String herd = group("cattle", 10);
        String animal = register(herd, "T-" + suffix());
        String there = herdOn(OTHER_FARM);
        String trip = UUID.randomUUID().toString();
        String base = FARM_API + "/livestock/trips";
        send(SUPERVISOR, base, "{'id':'" + trip + "','purpose':'own_farm','route':'" + route()
                + "','destFarmId':'" + OTHER_FARM + "','animalIds':['" + animal + "'],'untagged':[{'groupId':'"
                + herd + "','heads':3}]}").andExpect(status().is2xxSuccessful());
        leave(base, trip);
        send(SUPERVISOR, "/api/v1/farms/" + OTHER_FARM + "/livestock/trips/" + trip + "/arrive", "{'on':'" + TODAY
                + "','toGroupId':'" + there + "','animals':[{'animalId':'" + animal
                + "','outcome':'died','reason':'heat'}],'untagged':[{'fromGroupId':'" + herd
                + "','arrived':1,'reason':'fell'}]}").andExpect(status().isOk());
        assertEquals(1, jdbc.queryForObject("select count(*) from domain_events_outbox where aggregate_id = ?::uuid"
                + " and event_type = 'TRIP_ARRIVED'", Integer.class, trip));

        DomainEvent arrived = new DomainEvent(UUID.randomUUID(), UUID.fromString(ORG), UUID.fromString(OTHER_FARM),
                "TRIP_ARRIVED", "livestock_trip", UUID.fromString(trip), Map.of());
        trips.handle(arrived);
        trips.handle(arrived);
        assertEquals(2, reviews(herd));
        assertEquals(6, heads(herd));

        for (String review : jdbc.queryForList("select id::text from loss_reviews where subject_id = ?::uuid",
                String.class, herd)) {
            row(review).andExpect(jsonPath(mine(review) + ".eventKind").value("trip"));
            decide(review, REJECT).andExpect(status().isOk());
        }
        // one tagged head and two untagged ones are back; the one that arrived stays at the other farm
        assertEquals(9, heads(herd));
        assertEquals("active", jdbc.queryForObject("select status from lvs_animals where previous_id = ?::uuid",
                String.class, animal));
    }

    @Test
    void reusedTagNeedsAReplacementToRejectADeath() throws Exception {
        String herd = group("cattle", 10);
        String tag = "T-" + suffix();
        String animal = register(herd, tag);
        send(OPERATOR, FARM_API + "/animal-groups/" + herd + "/events", "{'id':'" + UUID.randomUUID()
                + "','type':'mortality','head':1,'animalId':'" + animal + "','observedAt':'"
                + OffsetDateTime.now().minusMinutes(1) + "'}").andExpect(status().is2xxSuccessful());
        register(herd, tag);
        String review = review(herd);
        row(review).andExpect(jsonPath(mine(review) + ".tagInUse").value(true));

        decide(review, REJECT).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ANIMAL_TAG_IN_USE"));
        decide(review, "{'decision':'rejected','note':'not dead','replacementTag':'" + tag + "'}")
                .andExpect(status().isConflict());
        int before = heads(herd);

        String replacement = "R-" + suffix();
        decide(review, "{'decision':'rejected','note':'not dead','replacementTag':'" + replacement + "'}")
                .andExpect(status().isOk());
        assertEquals(before + 1, heads(herd));
        assertEquals(replacement, jdbc.queryForObject("select tag from lvs_animals where previous_id = ?::uuid"
                + " and status = 'active'", String.class, animal));
        assertEquals("dead", jdbc.queryForObject("select status from lvs_animals where id = ?::uuid",
                String.class, animal));
    }

    // ------------------------------------------------------------------ helpers

    private String route() {
        return com.bumi.agropastura.livestock.trip.TripDtos.ROUTE.split("\\|")[0].replaceAll("[^a-z_]", "");
    }

    private void leave(String base, String trip) throws Exception {
        String body = mvc.perform(get(base + "/" + trip).param("on", TODAY.toString())
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andReturn().getResponse().getContentAsString();
        List<String> warnings = JsonPath.read(body, "$.checks.warnings[*].code");
        String confirmed = warnings.stream().distinct().map(c -> "'" + c + "'")
                .reduce((a, b) -> a + "," + b).orElse("");
        send(SUPERVISOR, base + "/" + trip + "/leave", "{'on':'" + TODAY + "','confirmedWarnings':[" + confirmed
                + "]}").andExpect(status().isOk());
    }

    private String herdOn(String farm) throws Exception {
        String api = "/api/v1/farms/" + farm;
        String pen = idOf(send(SUPERVISOR, api + "/pens", "{'code':'P-" + suffix()
                + "','name':'Barn','quarantine':false}"));
        return idOf(send(SUPERVISOR, api + "/animal-groups", "{'code':'G-" + suffix() + "','name':'Herd',"
                + "'species':'cattle','penId':'" + pen + "','initialHead':1}"));
    }

    private String register(String herd, String tag) throws Exception {
        return idOf(send(SUPERVISOR, FARM_API + "/livestock/animals", "{'groupId':'" + herd + "','tag':'" + tag
                + "','sex':'female'}"));
    }

    private void adjust(String herd, int heads) throws Exception {
        send(SUPERVISOR, FARM_API + "/livestock/head-events", "{'groupId':'" + herd + "','eventType':'adjustment',"
                + "'heads':" + heads + ",'reason':'recount','eventDate':'" + TODAY + "'}")
                .andExpect(status().isCreated());
    }

    private void intake(String lot, int kg) throws Exception {
        send(OPERATOR, COLD + "/lots/" + lot + "/movements", "{'id':'" + UUID.randomUUID()
                + "','movementType':'CHILL_IN','movedAt':'" + now() + "','quantityKg':" + kg + "}")
                .andExpect(status().isCreated());
    }

    private void spoil(String lot, int kg) throws Exception {
        send(OPERATOR, COLD + "/lots/" + lot + "/movements", spoilage(kg, ",'reason':'warm'"))
                .andExpect(status().isCreated());
    }

    private ResultActions unlinked(String lot, int kg) throws Exception {
        return send(OPERATOR, COLD + "/lots/" + lot + "/movements", "{'id':'" + UUID.randomUUID()
                + "','movementType':'REVERSAL','movedAt':'" + now() + "','quantityKg':" + kg + "}");
    }

    private int balance(String lot) {
        return jdbc.queryForObject("select sum(quantity_kg) from cold_lot_movements where lot_id = ?::uuid",
                Integer.class, lot);
    }

    private void running(String module, String subjectType, String subject) {
        jdbc.update("insert into calc_jobs (farm_id, module_key, subject_type, subject_id, period_date, origin_date,"
                + " reason, status) values (?::uuid, ?, ?, ?::uuid, ?, ?, 'manual', 'running')",
                FARM, module, subjectType, subject, TODAY, TODAY);
    }

    private int pending(String module, String subject) {
        return jdbc.queryForObject("select count(*) from calc_jobs where module_key = ? and subject_id = ?::uuid"
                + " and status = 'pending' and period_date = ? and reason = 'late_data'", Integer.class,
                module, subject, TODAY);
    }

    private String review(String subject) {
        return jdbc.queryForObject("select id::text from loss_reviews where subject_id = ?::uuid"
                + " order by created_at limit 1", String.class, subject);
    }

    private static String mine(String review) {
        return "$[?(@.id == '" + review + "')]";
    }

    private ResultActions row(String review) throws Exception {
        return mvc.perform(get(FARM_API + "/loss-reviews").with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().isOk());
    }

    private ResultActions decide(String review, String body) throws Exception {
        return mvc.perform(post(FARM_API + "/loss-reviews/" + review + "/decision")
                .with(jwt().jwt(j -> j.subject(SUPERVISOR))).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body.replace('\'', '"')));
    }
}
