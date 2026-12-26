package com.bumi.agropastura.harvest;

import com.bumi.agropastura.harvest.HarvestDtos.*;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class TicketGradingTest {

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID ZONE = UUID.fromString("e0000000-0000-0000-0000-000000000002");
    static final UUID SUPERVISOR = UUID.fromString("b0000000-0000-0000-0000-000000000003");
    static final UUID OPERATOR = UUID.fromString("b0000000-0000-0000-0000-000000000004");
    static final String BASE = "/api/v1/farms/" + FARM;

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired HarvestRecordService records;

    UUID mill;
    UUID load;
    LocalDate today;
    OffsetDateTime at;

    @BeforeEach
    void setup() {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key = 'crop_plantation'", ORG);
        today = LocalDate.now(ZoneOffset.UTC);
        at = OffsetDateTime.now(ZoneOffset.UTC).minusHours(2);
        mill = UUID.randomUUID();
        jdbc.update("insert into mills (id, farm_id, name, recorded_by) values (?, ?, ?, ?)",
                mill, FARM, "Mill-G-" + mill, SUPERVISOR);
        load = UUID.randomUUID();
        records.addLoad(FARM, new TruckLoadRequest(load, "BK 10 G", "Budi",
                List.of(new LoadLine(ZONE, 200)), at, null, false), OPERATOR);
    }

    String ticketJson(UUID id, String no, String deduction, String gradingJson, UUID corrects) {
        return ("{\"id\":\"%s\",\"loadId\":\"%s\",\"millId\":\"%s\",\"ticketNo\":\"%s\","
                + "\"grossKg\":8000,\"tareKg\":3000,%s\"weighedAt\":\"%s\"%s%s}")
                .formatted(id, load, mill, no,
                        deduction == null ? "" : "\"deductionKg\":" + deduction + ",",
                        at.plusMinutes(20),
                        corrects == null ? "" : ",\"correctsId\":\"" + corrects + "\"",
                        gradingJson == null ? "" : ",\"grading\":" + gradingJson);
    }

    @Test
    void savesRows() throws Exception {
        UUID t = UUID.randomUUID();
        mvc.perform(post(BASE + "/mill-tickets")
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ticketJson(t, "G-1", "150",
                                "[{\"reason\":\"unripe\",\"kg\":100,\"percent\":2},{\"reason\":\"dirt\",\"kg\":50}]", null)))
                .andExpect(status().isCreated());

        mvc.perform(get(BASE + "/harvest-reconciliation?from=" + today.minusDays(1) + "&to=" + today.plusDays(1))
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trips[?(@.rootId=='" + load + "')].ticket.grading[0].reason", contains("dirt")))
                .andExpect(jsonPath("$.trips[?(@.rootId=='" + load + "')].ticket.grading[0].percent", contains(nullValue())))
                .andExpect(jsonPath("$.trips[?(@.rootId=='" + load + "')].ticket.grading[1].reason", contains("unripe")))
                .andExpect(jsonPath("$.trips[?(@.rootId=='" + load + "')].ticket.grading[1].percent", contains(2.0)));
    }

    @Test
    void rowsMustAddUp_andDecimalEqualPasses() throws Exception {
        mvc.perform(post(BASE + "/mill-tickets")
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ticketJson(UUID.randomUUID(), "G-2", "150",
                                "[{\"reason\":\"unripe\",\"kg\":149.5}]", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("grading rows must add up to the deduction"));

        mvc.perform(post(BASE + "/mill-tickets")
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ticketJson(UUID.randomUUID(), "G-2B", "150.000",
                                "[{\"reason\":\"unripe\",\"kg\":150}]", null)))
                .andExpect(status().isCreated());
    }

    @Test
    void rowsNeedADeduction() throws Exception {
        mvc.perform(post(BASE + "/mill-tickets")
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ticketJson(UUID.randomUUID(), "G-3", null,
                                "[{\"reason\":\"water\",\"kg\":10}]", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("grading rows must add up to the deduction"));
    }

    @Test
    void sameReasonTwice_isRefused() throws Exception {
        mvc.perform(post(BASE + "/mill-tickets")
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ticketJson(UUID.randomUUID(), "G-4", "100",
                                "[{\"reason\":\"dirt\",\"kg\":60},{\"reason\":\"dirt\",\"kg\":40}]", null)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deductionWithoutRows_andNoDeduction_areFine() throws Exception {
        UUID t1 = UUID.randomUUID();
        mvc.perform(post(BASE + "/mill-tickets")
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ticketJson(t1, "G-5", "100", null, null)))
                .andExpect(status().isCreated());

        UUID load2 = UUID.randomUUID();
        records.addLoad(FARM, new TruckLoadRequest(load2, "BK 11 G", "Budi",
                List.of(new LoadLine(ZONE, 100)), at, null, false), OPERATOR);
        mvc.perform(post(BASE + "/mill-tickets")
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(("{\"id\":\"%s\",\"loadId\":\"%s\",\"millId\":\"%s\",\"ticketNo\":\"G-5B\","
                                + "\"grossKg\":8000,\"tareKg\":3000,\"weighedAt\":\"%s\"}")
                                .formatted(UUID.randomUUID(), load2, mill, at.plusMinutes(20))))
                .andExpect(status().isCreated());
    }

    @Test
    void correctionReplacesRows_andResendIsOneRecord() throws Exception {
        UUID t1 = UUID.randomUUID();
        String body1 = ticketJson(t1, "G-6", "100", "[{\"reason\":\"unripe\",\"kg\":100}]", null);
        mvc.perform(post(BASE + "/mill-tickets").with(jwt().jwt(j -> j.subject(OPERATOR.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(body1)).andExpect(status().isCreated());
        mvc.perform(post(BASE + "/mill-tickets").with(jwt().jwt(j -> j.subject(OPERATOR.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(body1)).andExpect(status().isCreated());
        assertEquals(1, jdbc.queryForObject("select count(*) from mill_ticket_gradings where ticket_id = ?",
                Integer.class, t1));

        UUID t2 = UUID.randomUUID();
        mvc.perform(post(BASE + "/mill-tickets").with(jwt().jwt(j -> j.subject(SUPERVISOR.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ticketJson(t2, "G-6", "80", "[{\"reason\":\"rotten\",\"kg\":80}]", t1)))
                .andExpect(status().isCreated());

        mvc.perform(get(BASE + "/harvest-reconciliation?from=" + today.minusDays(1) + "&to=" + today.plusDays(1))
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trips[?(@.rootId=='" + load + "')].ticket.grading[0].reason", contains("rotten")));

        mvc.perform(get(BASE + "/truck-loads/" + load + "/history")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tickets[0].values.grading[0].reason").value("unripe"))
                .andExpect(jsonPath("$.tickets[1].values.grading[0].reason").value("rotten"));
    }

    @Test
    void operatorCannotRead_underRls() throws Exception {
        UUID t1 = UUID.randomUUID();
        records.addTicket(FARM, new MillTicketRequest(t1, load, mill, "G-7",
                new BigDecimal("8000"), new BigDecimal("3000"), new BigDecimal("50"),
                at.plusMinutes(20), null, false,
                List.of(new GradingLine("dirt", new BigDecimal("50"), null))), OPERATOR);

        jdbc.queryForList("select set_config('request.jwt.claim.sub', ?, true)", OPERATOR.toString());
        jdbc.execute("set local role authenticated");
        assertEquals(0, jdbc.queryForObject("select count(*) from mill_ticket_gradings where ticket_id = ?",
                Integer.class, t1));

        jdbc.queryForList("select set_config('request.jwt.claim.sub', ?, true)", SUPERVISOR.toString());
        assertEquals(1, jdbc.queryForObject("select count(*) from mill_ticket_gradings where ticket_id = ?",
                Integer.class, t1));
    }
}
