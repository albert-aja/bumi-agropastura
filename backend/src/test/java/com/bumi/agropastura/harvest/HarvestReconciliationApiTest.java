package com.bumi.agropastura.harvest;

import com.bumi.agropastura.harvest.HarvestDtos.*;
import com.bumi.agropastura.platform.jobs.JobWorker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class HarvestReconciliationApiTest {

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
    @Autowired JobWorker worker;

    LocalDate today;
    UUID mill;

    @BeforeEach
    void setup() {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key = 'crop_plantation'", ORG);
        today = LocalDate.now(ZoneOffset.UTC);
        jdbc.update("insert into harvest_settings (id, farm_id, start_date, recorded_by) values (?, ?, ?, ?)",
                UUID.randomUUID(), FARM, java.sql.Date.valueOf(today.minusDays(10)), SUPERVISOR);
        mill = UUID.randomUUID();
        jdbc.update("insert into mills (id, farm_id, name, recorded_by) values (?, ?, ?, ?)",
                mill, FARM, "Mill-Rec-" + mill, SUPERVISOR);
    }

    @Test
    void showsTripWithGap_andMissingNumbersAreNull() throws Exception {
        // Trip with bunch weight -> gap
        jdbc.update("insert into bunch_weights (id, farm_id, zone_id, avg_kg, sample_bunches, effective_from, recorded_by)"
                + " values (?, ?, ?, 15, 20, ?, ?)",
                UUID.randomUUID(), FARM, ZONE, java.sql.Date.valueOf(today.minusDays(5)), SUPERVISOR);
        UUID load = UUID.randomUUID();
        OffsetDateTime at = OffsetDateTime.now(ZoneOffset.UTC).minusHours(4);
        records.addLoad(FARM, new TruckLoadRequest(load, "B 99 XX", "Adi",
                List.of(new LoadLine(ZONE, 410)), at, null, false), OPERATOR);
        records.addTicket(FARM, new MillTicketRequest(UUID.randomUUID(), load, mill, "REC-1",
                new BigDecimal("8720"), new BigDecimal("3000"), null, at.plusHours(1), null, false), OPERATOR);
        while (worker.runOnce(20) > 0) { /* drain */ }

        mvc.perform(get(BASE + "/harvest-reconciliation?from=" + today.minusDays(2) + "&to=" + today)
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trips[?(@.rootId=='" + load + "')].comparison", contains("compared")))
                .andExpect(jsonPath("$.trips[?(@.rootId=='" + load + "')].expectedKg", contains(6150.0)))
                .andExpect(jsonPath("$.trips[?(@.rootId=='" + load + "')].gapPct", contains(-6.992)))
                .andExpect(jsonPath("$.trips[?(@.rootId=='" + load + "')].calculating", contains(false)));
    }

    @Test
    void pendingJob_saysCalculating() throws Exception {
        UUID load = UUID.randomUUID();
        OffsetDateTime at = OffsetDateTime.now(ZoneOffset.UTC).minusHours(2);
        records.addLoad(FARM, new TruckLoadRequest(load, "B 12 CC", "Budi",
                List.of(new LoadLine(ZONE, 100)), at, null, false), OPERATOR);

        mvc.perform(get(BASE + "/harvest-reconciliation?from=" + today.minusDays(2) + "&to=" + today)
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trips[?(@.rootId=='" + load + "')].calculating", contains(true)))
                .andExpect(jsonPath("$.trips[?(@.rootId=='" + load + "')].expectedKg", contains(nullValue())));
    }

    @Test
    void photoOfCorrectedTicket_staysVisible_andHistoryListsAllVersions() throws Exception {
        UUID load = UUID.randomUUID();
        OffsetDateTime at = OffsetDateTime.now(ZoneOffset.UTC).minusHours(3);
        records.addLoad(FARM, new TruckLoadRequest(load, "B 33 DD", "Citra",
                List.of(new LoadLine(ZONE, 100)), at, null, false), OPERATOR);
        UUID t1 = UUID.randomUUID();
        records.addTicket(FARM, new MillTicketRequest(t1, load, mill, "PH-1",
                new BigDecimal("8000"), new BigDecimal("3000"), null, at.plusMinutes(30), null, false), OPERATOR);
        UUID att = UUID.randomUUID();
        jdbc.update("insert into attachments (id, client_id, farm_id, subject_type, subject_id, file_name,"
                + " content_type, byte_size, sha256, status, completed_at, uploaded_by)"
                + " values (?, ?, ?, 'mill_ticket', ?, 'orig.jpg', 'image/jpeg', 10, ?, 'complete', now(), ?)",
                att, UUID.randomUUID(), FARM, t1, "b".repeat(64), OPERATOR);
        UUID t2 = UUID.randomUUID();
        records.addTicket(FARM, new MillTicketRequest(t2, load, mill, "PH-1B",
                new BigDecimal("8100"), new BigDecimal("3000"), null, at.plusMinutes(40), t1, false), SUPERVISOR);

        mvc.perform(get(BASE + "/harvest-reconciliation?from=" + today.minusDays(2) + "&to=" + today)
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trips[?(@.rootId=='" + load + "')].ticket.id", contains(t2.toString())))
                .andExpect(jsonPath("$.trips[?(@.rootId=='" + load + "')].ticket.photos[0].id", contains(att.toString())));

        mvc.perform(get(BASE + "/truck-loads/" + load + "/history")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loads.length()").value(1))
                .andExpect(jsonPath("$.tickets.length()").value(2))
                .andExpect(jsonPath("$.tickets[0].id").value(t1.toString()))
                .andExpect(jsonPath("$.tickets[1].id").value(t2.toString()));
    }

    @Test
    void operator_isForbidden_andLongRangeRefused() throws Exception {
        mvc.perform(get(BASE + "/harvest-reconciliation?from=" + today.minusDays(10) + "&to=" + today)
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString()))))
                .andExpect(status().isForbidden());

        mvc.perform(get(BASE + "/truck-loads/" + UUID.randomUUID() + "/history")
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString()))))
                .andExpect(status().isForbidden());

        mvc.perform(get(BASE + "/harvest-reconciliation?from=" + today.minusDays(92) + "&to=" + today)
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR.toString()))))
                .andExpect(status().isBadRequest());
    }
}
