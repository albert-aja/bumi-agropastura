package com.bumi.agropastura;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Mobile Phase 3: crop observations and harvest, livestock ledger, quarantine and withdrawal locks. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class CoreOpsApiTest {

    static final String ALPHA = "/api/v1/farms/c0000000-0000-0000-0000-000000000001";
    static final String BRAVO = "/api/v1/farms/c0000000-0000-0000-0000-000000000002";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final String ZONE = "e0000000-0000-0000-0000-000000000002";
    static final String GROUP = "/animal-groups/00000000-0000-0000-0012-000000000101";
    static final String BARN_2 = "00000000-0000-0000-0012-000000000003";
    static final String QUARANTINE_PEN = "00000000-0000-0000-0012-000000000002";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    ResultActions send(String user, String url, String body) throws Exception {
        return mvc.perform(post(url).with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    ResultActions event(String type, String day, String extra) throws Exception {
        return send(OPERATOR, ALPHA + GROUP + "/events",
                "{\"id\":\"%s\",\"type\":\"%s\",\"observedAt\":\"2026-04-%sT08:00:00Z\"%s}"
                        .formatted(UUID.randomUUID(), type, day, extra));
    }

    static final String MILK = ",\"product\":\"milk\",\"quantity\":12,\"uom\":\"l\"";

    @Test
    void cropRecords_areIdempotent_andBlankStaysMissing() throws Exception {
        String id = UUID.randomUUID().toString();
        String observation = """
                {"id":"%s","zoneId":"%s","ph":6.1,"observedAt":"2026-04-01T08:00:00Z"}""".formatted(id, ZONE);
        send(OPERATOR, ALPHA + "/crop-observations", observation).andExpect(status().isCreated());
        send(OPERATOR, ALPHA + "/crop-observations", observation).andExpect(status().isCreated());
        send(SUPERVISOR, ALPHA + "/crop-observations", observation).andExpect(status().isConflict());
        send(OPERATOR, ALPHA + "/crop-observations", """
                {"id":"%s","zoneId":"%s","observedAt":"2026-04-01T08:00:00Z"}"""
                .formatted(UUID.randomUUID(), ZONE)).andExpect(status().isBadRequest());
        String harvestId = UUID.randomUUID().toString();
        String harvest = """
                {"id":"%s","zoneId":"%s","quantity":0,"uom":"kg","observedAt":"2026-04-01T08:00:00Z"}"""
                .formatted(harvestId, ZONE);
        send(OPERATOR, ALPHA + "/harvest-reports", harvest).andExpect(status().isCreated());
        send(OPERATOR, ALPHA + "/harvest-reports", harvest).andExpect(status().isCreated());
        org.junit.jupiter.api.Assertions.assertEquals(1, jdbc.queryForObject("select count(*) from domain_events_outbox "
                + "where event_type = 'HARVEST_RECORDED' and aggregate_id = ?::uuid and payload->>'zoneId' = ?",
                Integer.class, harvestId, ZONE));
        send(OPERATOR, BRAVO + "/crop-observations", observation).andExpect(status().isForbidden());
    }

    @Test
    void withdrawalBlocksOutput_onlyDuringThePeriod() throws Exception {
        event("treatment", "02", ",\"item\":\"Antibiotic X\",\"withdrawalDays\":5").andExpect(status().isCreated());
        event("output", "01", MILK).andExpect(status().isCreated());
        event("output", "04", MILK).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("withdrawal period after treatment: Antibiotic X"));
        event("output", "08", MILK).andExpect(status().isCreated());
    }

    @Test
    void quarantineBlocksOutputAndMovementOut_untilReleased() throws Exception {
        String hold = "{\"reason\":\"FMD suspicion\",\"at\":\"2026-04-02T00:00:00Z\"}";
        send(OPERATOR, ALPHA + GROUP + "/quarantine", hold).andExpect(status().isForbidden());
        send(SUPERVISOR, ALPHA + GROUP + "/quarantine", hold).andExpect(status().isOk());
        event("output", "03", MILK).andExpect(status().isConflict());
        event("movement", "03", ",\"toPenId\":\"" + BARN_2 + "\"").andExpect(status().isConflict());
        event("movement", "03", ",\"toPenId\":\"" + QUARANTINE_PEN + "\"").andExpect(status().isCreated());
        send(SUPERVISOR, ALPHA + GROUP + "/quarantine/release", "{\"at\":\"2026-04-05T00:00:00Z\"}")
                .andExpect(status().isOk());
        event("movement", "06", ",\"toPenId\":\"" + BARN_2 + "\"").andExpect(status().isCreated());
    }

    @Test
    void headCountIsDerived_andCannotGoNegative() throws Exception {
        event("birth", "01", ",\"head\":2").andExpect(status().isCreated());
        event("mortality", "02", ",\"head\":13").andExpect(status().isConflict());
        event("output", "02", ",\"product\":\"live_animal\",\"head\":3").andExpect(status().isConflict());
        event("mortality", "02", ",\"head\":3").andExpect(status().isCreated());
        event("feeding", "02", ",\"quantity\":5").andExpect(status().isBadRequest());
        mvc.perform(get(ALPHA + "/animal-groups").with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("DAIRY-A"))
                .andExpect(jsonPath("$[0].headCount").value(9));
    }

    ResultActions read(String url) throws Exception {
        return mvc.perform(get(url).with(jwt().jwt(j -> j.subject(OPERATOR))));
    }

    @Test
    void pen_capacityIsOptional_andNeverZero() throws Exception {
        send(SUPERVISOR, ALPHA + "/pens", "{\"code\":\"P8\",\"name\":\"Eight\"}").andExpect(status().isCreated());
        send(SUPERVISOR, ALPHA + "/pens", "{\"code\":\"P9\",\"name\":\"Nine\",\"capacity\":40}")
                .andExpect(status().isCreated());
        send(SUPERVISOR, ALPHA + "/pens", "{\"code\":\"P0\",\"name\":\"Zero\",\"capacity\":0}")
                .andExpect(status().isBadRequest());
        read(ALPHA + "/pens")
                .andExpect(jsonPath("$[?(@.code=='P8')].capacity").value(org.hamcrest.Matchers.contains((Object) null)))
                .andExpect(jsonPath("$[?(@.code=='P9')].capacity").value(40));
    }

    @Test
    void group_requiresHeadCount() throws Exception {
        String group = "{\"code\":\"%s\",\"name\":\"G\",\"species\":\"goat\",\"penId\":\"" + BARN_2 + "\"%s}";
        send(SUPERVISOR, ALPHA + "/animal-groups", group.formatted("G8", "")).andExpect(status().isBadRequest());
        send(SUPERVISOR, ALPHA + "/animal-groups", group.formatted("G9", ",\"initialHead\":0"))
                .andExpect(status().isCreated());
    }

    @Test
    void events_andHolds_areReadable() throws Exception {
        event("health", "02", ",\"note\":\"limping\"").andExpect(status().isCreated());
        event("health", "01", ",\"note\":\"earlier\"").andExpect(status().isCreated());
        send(SUPERVISOR, ALPHA + GROUP + "/quarantine", "{\"reason\":\"FMD\",\"at\":\"2026-04-02T00:00:00Z\"}")
                .andExpect(status().isOk());
        send(SUPERVISOR, ALPHA + GROUP + "/quarantine/release", "{\"at\":\"2026-04-05T00:00:00Z\"}")
                .andExpect(status().isOk());
        read(ALPHA + GROUP + "/events").andExpect(status().isOk())
                .andExpect(jsonPath("$[0].note").value("earlier"))
                .andExpect(jsonPath("$[1].type").value("health"))
                .andExpect(jsonPath("$[1].note").value("limping"));
        read(ALPHA + GROUP + "/quarantine").andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reason").value("FMD"))
                .andExpect(jsonPath("$[0].releasedAt").isNotEmpty());
    }

    @Test
    void history_isFarmScoped() throws Exception {
        read(BRAVO + GROUP + "/events").andExpect(status().isForbidden());
        read(BRAVO + GROUP + "/quarantine").andExpect(status().isForbidden());
    }
}
