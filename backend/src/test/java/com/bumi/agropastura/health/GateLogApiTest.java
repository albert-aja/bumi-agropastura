package com.bumi.agropastura.health;

import com.jayway.jsonpath.JsonPath;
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

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class GateLogApiTest {

    private static final String ORG = "a0000000-0000-0000-0000-000000000001";
    private static final String FARM = "c0000000-0000-0000-0000-000000000001";
    private static final String URL = "/api/v1/farms/" + FARM + "/health/gate-logs";
    private static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void moduleOn() {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key = 'health_biosecurity'", ORG);
    }

    private ResultActions send(String url, String key, String body) throws Exception {
        return mvc.perform(post(url).with(jwt().jwt(j -> j.subject(OPERATOR))).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body.replace('\'', '"')));
    }

    private ResultActions list(String user, String query) throws Exception {
        return mvc.perform(get(URL + query).with(jwt().jwt(j -> j.subject(user))));
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private static String body(UUID id, String extra) {
        return "{'id':'" + id + "','visitorCategory':'feed_truck','vehiclePlate':' bk  9901  zz ',"
                + "'sourceClient':'mobile'" + extra + "}";
    }

    private int rows(UUID id) {
        return jdbc.queryForObject("select count(*) from biosecurity_gate_logs where id = ?", Integer.class, id);
    }

    @Test
    void checkInKeepsMissingValuesMissingAndNormalizesThePlate() throws Exception {
        UUID id = UUID.randomUUID();
        send(URL, key(), body(id, "")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.vehiclePlate").value("BK 9901 ZZ"))
                .andExpect(jsonPath("$.wheelDipVerified").value(false))
                .andExpect(jsonPath("$.priorFarmVisited").doesNotExist())
                .andExpect(jsonPath("$.riskFocus").doesNotExist())
                .andExpect(jsonPath("$.checkedOutAt").doesNotExist());
        list(OPERATOR, "?vehiclePlate=9901&category=feed_truck&onSite=true").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(id.toString()))
                .andExpect(jsonPath("$.totalCount").value(1));
        list(OPERATOR, "?vehiclePlate=9901&category=vet").andExpect(jsonPath("$.totalCount").value(0));
    }

    @Test
    void theDateFilterUsesTheCheckInTime() throws Exception {
        UUID id = UUID.randomUUID();
        send(URL, key(), body(id, ",'checkedInAt':'2026-03-10T08:00:00+07:00','riskFocus':['PMK','ASF']"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.riskFocus.length()").value(2));
        list(OPERATOR, "?from=2026-03-10&to=2026-03-10&vehiclePlate=9901")
                .andExpect(jsonPath("$.totalCount").value(1));
        list(OPERATOR, "?from=2026-03-11&vehiclePlate=9901").andExpect(jsonPath("$.totalCount").value(0));
    }

    @Test
    void aReplayedKeyWritesOneRowAndAChangedBodyIsRefused() throws Exception {
        UUID id = UUID.randomUUID();
        String key = key();
        send(URL, key, body(id, "")).andExpect(status().isCreated());
        send(URL, key, body(id, "")).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id.toString()));
        assertEquals(1, rows(id));
        send(URL, key, body(id, ",'notes':'different'")).andExpect(status().is4xxClientError());
    }

    @Test
    void checkOutIsRecordedOnce() throws Exception {
        UUID id = UUID.randomUUID();
        send(URL, key(), body(id, ",'checkedInAt':'" + OffsetDateTime.now().minusHours(2) + "'"))
                .andExpect(status().isCreated());
        String out = URL + "/" + id + "/check-out";
        send(out, key(), "{'checkedOutAt':'" + OffsetDateTime.now().minusHours(3) + "'}")
                .andExpect(status().isBadRequest());
        String key = key();
        send(out, key, "{}").andExpect(status().isCreated()).andExpect(jsonPath("$.checkedOutAt").exists());
        send(out, key, "{}").andExpect(status().isCreated());
        send(out, key(), "{}").andExpect(status().isConflict());
        send(URL + "/" + UUID.randomUUID() + "/check-out", key(), "{}").andExpect(status().isForbidden());
    }

    @Test
    void aRecordNeedsANameOrAPlateAndAKnownCategory() throws Exception {
        send(URL, key(), "{'visitorCategory':'visitor'}").andExpect(status().isBadRequest());
        send(URL, key(), "{'visitorCategory':'spaceship','visitorName':'x'}").andExpect(status().isBadRequest());
        send(URL, key(), "{'visitorCategory':'vet','visitorName':'x','riskFocus':['FLU']}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void theModuleSwitchClosesEveryRoute() throws Exception {
        jdbc.update("update org_module_configs set enabled = false where organization_id = ?::uuid"
                + " and module_key = 'health_biosecurity'", ORG);
        list(OPERATOR, "").andExpect(status().isForbidden());
        send(URL, key(), body(UUID.randomUUID(), "")).andExpect(status().isForbidden());
        send(URL + "/" + UUID.randomUUID() + "/check-out", key(), "{}").andExpect(status().isForbidden());
    }

    @Test
    void anOutsiderSeesAndWritesNothing() throws Exception {
        UUID id = UUID.randomUUID();
        send(URL, key(), body(id, "")).andExpect(status().isCreated());
        String outsider = UUID.randomUUID().toString();
        list(outsider, "").andExpect(status().isForbidden());

        jdbc.execute("set local role bumi_api");
        jdbc.queryForObject("select set_config('request.jwt.claim.sub', ?, true)", String.class, outsider);
        assertEquals(0, rows(id));
        jdbc.queryForObject("select set_config('request.jwt.claim.sub', ?, true)", String.class, OPERATOR);
        assertEquals(1, rows(id));
        jdbc.queryForObject("select set_config('request.jwt.claim.sub', ?, true)", String.class, outsider);
        assertThrows(DataAccessException.class, () -> jdbc.update(
                "insert into biosecurity_gate_logs (id, organization_id, farm_id, visitor_category, visitor_name,"
                        + " checked_in_at, recorded_by, source_client) values (gen_random_uuid(), ?::uuid, ?::uuid,"
                        + " 'visitor', 'x', now(), ?::uuid, 'web')", ORG, FARM, outsider));
    }

    @Test
    void aCheckInCannotBeEdited() throws Exception {
        UUID id = UUID.randomUUID();
        send(URL, key(), body(id, "")).andExpect(status().isCreated());
        DataAccessException error = assertThrows(DataAccessException.class,
                () -> jdbc.update("update biosecurity_gate_logs set notes = 'x' where id = ?", id));
        assertTrue(error.getMostSpecificCause().getMessage().contains("append-only"), error.getMessage());
    }

    @Test
    void aCheckOutCannotBeDeleted() throws Exception {
        UUID id = UUID.randomUUID();
        send(URL, key(), body(id, "")).andExpect(status().isCreated());
        send(URL + "/" + id + "/check-out", key(), "{}").andExpect(status().isCreated());
        assertThrows(DataAccessException.class,
                () -> jdbc.update("delete from biosecurity_gate_checkouts where gate_log_id = ?", id));
    }
}
