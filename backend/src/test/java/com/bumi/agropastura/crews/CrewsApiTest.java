package com.bumi.agropastura.crews;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class CrewsApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    UUID owner, farmManager, supervisor, operator, stranger, orgId, otherOrgId, farmId, otherFarmId;

    @BeforeEach
    void fixtures() {
        owner = UUID.randomUUID();
        farmManager = UUID.randomUUID();
        supervisor = UUID.randomUUID();
        operator = UUID.randomUUID();
        stranger = UUID.randomUUID();
        for (UUID u : List.of(owner, farmManager, supervisor, operator, stranger)) {
            jdbc.update("insert into auth.users(id) values (?)", u);
        }
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT Crews') returning id", UUID.class);
        otherOrgId = jdbc.queryForObject("insert into organizations (name) values ('PT OtherCrews') returning id", UUID.class);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", orgId, owner);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, farmManager);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, supervisor);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", orgId, operator);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", otherOrgId, stranger);

        farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, 'CR-1', 'Crew Farm', 'Asia/Jakarta') returning id",
                UUID.class, orgId);
        otherFarmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, 'CR-2', 'Other Farm', 'Asia/Jakarta') returning id",
                UUID.class, otherOrgId);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['field_ops'])", farmId, farmManager);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['field_ops'])", farmId, supervisor);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'field_operator', array['field_ops'])", farmId, operator);
    }

    @Test
    void crew_worker_andRateVisibility() throws Exception {
        String cRes = mvc.perform(post("/api/v1/farms/" + farmId + "/crews")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"CRW-A\",\"name\":\"Harvest Team A\",\"foremanName\":\"Pak Budi\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String crewId = json.readTree(cRes).get("id").asText();

        // Supervisor cannot set dailyRateIdr
        mvc.perform(post("/api/v1/farms/" + farmId + "/crews/workers")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"W-1\",\"name\":\"Siti\",\"workerKind\":\"employee\",\"crewId\":\"" + crewId + "\",\"dailyRateIdr\":150000}"))
                .andExpect(status().isForbidden());

        String wRes = mvc.perform(post("/api/v1/farms/" + farmId + "/crews/workers")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"W-1\",\"name\":\"Siti\",\"workerKind\":\"employee\",\"crewId\":\"" + crewId + "\",\"payBasis\":\"daily\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String workerId = json.readTree(wRes).get("id").asText();

        // Manager sets rate; supervisor still sees null
        mvc.perform(patch("/api/v1/farms/" + farmId + "/crews/workers/" + workerId)
                        .with(jwt().jwt(j -> j.subject(farmManager.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dailyRateIdr\":150000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dailyRateIdr").value(150000));

        mvc.perform(get("/api/v1/farms/" + farmId + "/crews/workers")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].dailyRateIdr").doesNotExist());
    }

    @Test
    void attendance_correctionAndVoid_areAppendOnly() throws Exception {
        String wRes = mvc.perform(post("/api/v1/farms/" + farmId + "/crews/workers")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"W-A\",\"name\":\"Andi\",\"workerKind\":\"employee\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String workerId = json.readTree(wRes).get("id").asText();

        UUID a1 = UUID.randomUUID();
        String body1 = "{\"id\":\"" + a1 + "\",\"workerId\":\"" + workerId + "\",\"workDate\":\"2026-12-20\",\"status\":\"present\",\"hoursWorked\":8}";
        mvc.perform(post("/api/v1/farms/" + farmId + "/crews/attendance")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body1))
                .andExpect(status().isCreated());
        // Resend same UUID
        mvc.perform(post("/api/v1/farms/" + farmId + "/crews/attendance")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body1))
                .andExpect(status().isCreated());

        // Correct to half_day
        UUID a2 = UUID.randomUUID();
        mvc.perform(post("/api/v1/farms/" + farmId + "/crews/attendance")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + a2 + "\",\"workerId\":\"" + workerId + "\",\"workDate\":\"2026-12-20\","
                                + "\"status\":\"half_day\",\"hoursWorked\":4,\"correctsId\":\"" + a1 + "\"}"))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/v1/farms/" + farmId + "/crews/attendance")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("half_day"));

        // Void replaces half_day
        UUID a3 = UUID.randomUUID();
        mvc.perform(post("/api/v1/farms/" + farmId + "/crews/attendance")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + a3 + "\",\"workerId\":\"" + workerId + "\",\"workDate\":\"2026-12-20\","
                                + "\"status\":\"absent\",\"correctsId\":\"" + a2 + "\",\"voided\":true}"))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/v1/farms/" + farmId + "/crews/attendance")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        assertEquals(3, jdbc.queryForObject("select count(*) from crew_attendance where farm_id = ?", Integer.class, farmId));
        assertThrows(DataAccessException.class, () ->
                jdbc.update("update crew_attendance set status = 'absent' where id = ?", a1));
    }

    @Test
    void pieceEntries_andEarnings_withCrewRateOverrideAndMissingRate() throws Exception {
        String cRes = mvc.perform(post("/api/v1/farms/" + farmId + "/crews")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"C1\",\"name\":\"Crew 1\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String crewId = json.readTree(cRes).get("id").asText();

        // Worker A: mixed, daily rate 150,000
        String wA = json.readTree(mvc.perform(post("/api/v1/farms/" + farmId + "/crews/workers")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"WA\",\"name\":\"Mixed\",\"workerKind\":\"employee\",\"crewId\":\"" + crewId
                                + "\",\"payBasis\":\"mixed\",\"dailyRateIdr\":150000}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        // Worker B: daily, NO rate
        String wB = json.readTree(mvc.perform(post("/api/v1/farms/" + farmId + "/crews/workers")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"WB\",\"name\":\"NoDailyRate\",\"workerKind\":\"contractor\",\"contractorCompany\":\"CV Mitra\",\"payBasis\":\"daily\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        // Worker C: piece, unrated task
        String wC = json.readTree(mvc.perform(post("/api/v1/farms/" + farmId + "/crews/workers")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"WC\",\"name\":\"NoPieceRate\",\"workerKind\":\"employee\",\"payBasis\":\"piece\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        // Farm-wide rate 2,000 (from Dec 1) + crew override 2,500 (from Dec 15)
        mvc.perform(post("/api/v1/farms/" + farmId + "/crews/piece-rates")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskCode\":\"palm_cut\",\"uomCode\":\"bunch\",\"ratePerUnit\":2000,\"effectiveFrom\":\"2026-12-01\"}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/farms/" + farmId + "/crews/piece-rates")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"crewId\":\"" + crewId + "\",\"taskCode\":\"palm_cut\",\"uomCode\":\"bunch\",\"ratePerUnit\":2500,\"effectiveFrom\":\"2026-12-15\"}"))
                .andExpect(status().isCreated());

        // Attendance + piece output
        mvc.perform(post("/api/v1/farms/" + farmId + "/crews/attendance")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + UUID.randomUUID() + "\",\"workerId\":\"" + wA + "\",\"workDate\":\"2026-12-16\",\"status\":\"present\",\"hoursWorked\":8}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/farms/" + farmId + "/crews/attendance")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + UUID.randomUUID() + "\",\"workerId\":\"" + wA + "\",\"workDate\":\"2026-12-17\",\"status\":\"half_day\",\"hoursWorked\":4}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/farms/" + farmId + "/crews/piece-entries")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + UUID.randomUUID() + "\",\"workerId\":\"" + wA + "\",\"crewId\":\"" + crewId
                                + "\",\"workDate\":\"2026-12-16\",\"taskCode\":\"palm_cut\",\"quantity\":100,\"uomCode\":\"bunch\"}"))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/v1/farms/" + farmId + "/crews/attendance")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + UUID.randomUUID() + "\",\"workerId\":\"" + wB + "\",\"workDate\":\"2026-12-16\",\"status\":\"present\"}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/farms/" + farmId + "/crews/piece-entries")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + UUID.randomUUID() + "\",\"workerId\":\"" + wC
                                + "\",\"workDate\":\"2026-12-16\",\"taskCode\":\"weeding\",\"quantity\":5,\"uomCode\":\"piece\"}"))
                .andExpect(status().isCreated());

        String res = mvc.perform(get("/api/v1/farms/" + farmId + "/crews/earnings?from=2026-12-01&to=2026-12-31")
                        .with(jwt().jwt(j -> j.subject(farmManager.toString()))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode root = json.readTree(res);
        assertEquals(3, root.get("workerCount").asInt());
        assertEquals(2, root.get("incompleteCount").asInt());
        assertEquals(0, root.get("knownTotalPayIdr").decimalValue().compareTo(new java.math.BigDecimal("475000")));

        for (JsonNode w : root.get("workers")) {
            switch (w.get("workerCode").asText()) {
                case "WA" -> {
                    assertFalse(w.get("incomplete").asBoolean());
                    assertEquals(0, w.get("dailyPayIdr").decimalValue().compareTo(new java.math.BigDecimal("225000")));
                    assertEquals(0, w.get("piecePayIdr").decimalValue().compareTo(new java.math.BigDecimal("250000")));
                    assertEquals(0, w.get("totalPayIdr").decimalValue().compareTo(new java.math.BigDecimal("475000")));
                }
                case "WB" -> {
                    assertTrue(w.get("incomplete").asBoolean());
                    assertTrue(w.get("dailyPayIdr").isNull());
                    assertTrue(w.get("totalPayIdr").isNull());
                    assertEquals("MISSING_DAILY_RATE", w.get("missingReasons").get(0).asText());
                }
                case "WC" -> {
                    assertTrue(w.get("incomplete").asBoolean());
                    assertTrue(w.get("piecePayIdr").isNull());
                    assertTrue(w.get("totalPayIdr").isNull());
                    assertEquals("MISSING_PIECE_RATE:weeding:piece", w.get("missingReasons").get(0).asText());
                }
            }
        }
    }

    @Test
    void idempotency_sameKeyReturnsSameId() throws Exception {
        String body = "{\"code\":\"IDEM\",\"name\":\"Idem Crew\"}";
        String r1 = mvc.perform(post("/api/v1/farms/" + farmId + "/crews")
                        .header("Idempotency-Key", "crew-idem-1")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String r2 = mvc.perform(post("/api/v1/farms/" + farmId + "/crews")
                        .header("Idempotency-Key", "crew-idem-1")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        assertEquals(json.readTree(r1).get("id").asText(), json.readTree(r2).get("id").asText());
    }

    @Test
    void crossFarm_role_andScopeRefusals() throws Exception {
        mvc.perform(get("/api/v1/farms/" + farmId + "/crews").with(jwt().jwt(j -> j.subject(stranger.toString()))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/farms/" + farmId + "/crews").with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/farms/" + farmId + "/crews/earnings?from=2026-12-01&to=2026-12-31")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/farms/" + farmId + "/crews/piece-rates")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isForbidden());

        // Foreign crewId refused
        UUID foreignCrew = jdbc.queryForObject(
                "insert into crews (farm_id, code, name) values (?, 'FC', 'Foreign Crew') returning id",
                UUID.class, otherFarmId);
        mvc.perform(post("/api/v1/farms/" + farmId + "/crews/workers")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"WX\",\"name\":\"X\",\"workerKind\":\"employee\",\"crewId\":\"" + foreignCrew + "\"}"))
                .andExpect(status().isForbidden());

        // Scope refusal-then-grant
        jdbc.update("update farm_memberships set scopes = array['crop'] where farm_id = ? and user_id = ?", farmId, farmManager);
        mvc.perform(get("/api/v1/farms/" + farmId + "/crews/earnings?from=2026-12-01&to=2026-12-31")
                        .with(jwt().jwt(j -> j.subject(farmManager.toString()))))
                .andExpect(status().isForbidden());
        jdbc.update("update farm_memberships set scopes = array['field_ops'] where farm_id = ? and user_id = ?", farmId, farmManager);
        mvc.perform(get("/api/v1/farms/" + farmId + "/crews/earnings?from=2026-12-01&to=2026-12-31")
                        .with(jwt().jwt(j -> j.subject(farmManager.toString()))))
                .andExpect(status().isOk());
    }
}
