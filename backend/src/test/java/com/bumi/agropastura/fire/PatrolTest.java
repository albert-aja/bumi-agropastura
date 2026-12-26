package com.bumi.agropastura.fire;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class PatrolTest extends FireTestBase {

    private static final Instant T = Instant.parse("2026-09-10T01:00:00Z");

    private String base() {
        return "/api/v1/farms/" + farm.getId() + "/fire/patrols";
    }

    private ResultActions post(String url, String body, UUID user) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.post(url)
                .with(jwt().jwt(j -> j.subject(user.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions start(UUID patrol, UUID user) throws Exception {
        return post(base(), "{\"id\":\"" + patrol + "\",\"startedAt\":\"" + T + "\"}", user);
    }

    private ResultActions stop(UUID patrol, UUID stop, Instant at, String answers, String note, int photos,
                               UUID user) throws Exception {
        return post(base() + "/" + patrol + "/stops", "{\"id\":\"" + stop + "\",\"at\":\"" + at
                + "\",\"lat\":1.5,\"lon\":102.1,\"accuracyM\":8,\"answers\":" + answers
                + (note == null ? "" : ",\"note\":\"" + note + "\"") + ",\"photoCount\":" + photos + "}", user);
    }

    private ResultActions finish(UUID patrol, Instant at, UUID user) throws Exception {
        return post(base() + "/" + patrol + "/finish", "{\"at\":\"" + at + "\"}", user);
    }

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table + " where farm_id = ?", Integer.class,
                farm.getId());
    }

    @Test
    void resendingEverythingAddsNothing() throws Exception {
        UUID op = user("field_operator"), patrol = UUID.randomUUID(), s = UUID.randomUUID();
        for (int i = 0; i < 2; i++) {
            start(patrol, op).andExpect(status().isNoContent());
            stop(patrol, s, T.plusSeconds(60), "{\"dry_fuel\":true}", null, 0, op).andExpect(status().isNoContent());
            finish(patrol, T.plusSeconds(600), op).andExpect(status().isNoContent());
        }
        assertEquals(1, count("fire_patrols"));
        assertEquals(1, count("fire_patrol_stops"));
        assertEquals(T.plusSeconds(600), jdbc.queryForObject("select finished_at from fire_patrols where id = ?",
                java.time.OffsetDateTime.class, patrol).toInstant());
    }

    @Test
    void stopMadeBeforeFinishIsAcceptedLater() throws Exception {
        UUID op = user("field_operator"), patrol = UUID.randomUUID();
        start(patrol, op);
        finish(patrol, T.plusSeconds(600), op);
        stop(patrol, UUID.randomUUID(), T.plusSeconds(300), "{}", null, 0, op).andExpect(status().isNoContent());
        stop(patrol, UUID.randomUUID(), T.plusSeconds(900), "{}", null, 0, op).andExpect(status().isConflict());
    }

    @Test
    void smokeNeedsAPhotoOrANote() throws Exception {
        UUID op = user("field_operator"), patrol = UUID.randomUUID();
        start(patrol, op);
        stop(patrol, UUID.randomUUID(), T, "{\"smoke_or_fire\":true}", null, 0, op)
                .andExpect(status().isBadRequest());
        stop(patrol, UUID.randomUUID(), T, "{\"smoke_or_fire\":true}", null, 1, op)
                .andExpect(status().isNoContent());
    }

    @Test
    void smokeRaisesOneCriticalAlertEvenWhenResent() throws Exception {
        UUID op = user("field_operator"), patrol = UUID.randomUUID(), s = UUID.randomUUID();
        start(patrol, op);
        stop(patrol, s, T, "{\"smoke_or_fire\":true}", "east ridge", 0, op).andExpect(status().isNoContent());
        stop(patrol, s, T, "{\"smoke_or_fire\":true}", "east ridge", 0, op).andExpect(status().isNoContent());
        var raised = alerts(farm, PatrolService.SMOKE_CODE);
        assertEquals(1, raised.size());
        assertEquals("CRITICAL", raised.get(0).get("severity"));
    }

    @Test
    void anotherOperatorMayNotAddButASupervisorMay() throws Exception {
        UUID op = user("field_operator"), other = user("field_operator"), sup = user("supervisor");
        UUID patrol = UUID.randomUUID();
        start(patrol, op);
        stop(patrol, UUID.randomUUID(), T, "{}", null, 0, other).andExpect(status().isForbidden());
        stop(patrol, UUID.randomUUID(), T, "{}", null, 0, sup).andExpect(status().isNoContent());
    }

    @Test
    void unknownQuestionIsRefused() throws Exception {
        UUID op = user("field_operator"), patrol = UUID.randomUUID();
        start(patrol, op);
        stop(patrol, UUID.randomUUID(), T, "{\"is_raining\":true}", null, 0, op).andExpect(status().isBadRequest());
    }
}
