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
class DeliveryApiTest {

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID OTHER_FARM = UUID.fromString("c0000000-0000-0000-0000-000000000002");
    static final UUID ZONE = UUID.fromString("e0000000-0000-0000-0000-000000000002");
    static final UUID SUPERVISOR = UUID.fromString("b0000000-0000-0000-0000-000000000003");
    static final UUID OPERATOR = UUID.fromString("b0000000-0000-0000-0000-000000000004");
    static final UUID CROP_ONLY_SUP = UUID.fromString("b0000000-0000-0000-0000-000000000099");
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
    LocalDate today;
    OffsetDateTime at;

    @BeforeEach
    void setup() {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key = 'crop_plantation'", ORG);
        jdbc.update("update org_module_configs set enabled = false where organization_id = ?::uuid"
                + " and module_key = 'commerce_b2b'", ORG);
        // Ensure SUPERVISOR has commerce + crop scopes
        jdbc.update("update farm_memberships set scopes = array['all'] where user_id = ? and farm_id = ?",
                SUPERVISOR, FARM);
        // Crop-only supervisor user
        jdbc.update("insert into auth.users (id) values (?) on conflict do nothing", CROP_ONLY_SUP);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['crop'])"
                + " on conflict (farm_id, user_id) do update set role = 'supervisor', scopes = array['crop']",
                FARM, CROP_ONLY_SUP);

        today = LocalDate.now(ZoneOffset.UTC);
        at = OffsetDateTime.now(ZoneOffset.UTC).minusHours(3);
        mill = UUID.randomUUID();
        jdbc.update("insert into mills (id, farm_id, name, recorded_by) values (?, ?, ?, ?)",
                mill, FARM, "Mill-D-" + mill, SUPERVISOR);
    }

    UUID loadWithTicket(String no, String gross, String tare, String deduction) {
        UUID load = UUID.randomUUID();
        records.addLoad(FARM, new TruckLoadRequest(load, "B 10 D", "D",
                List.of(new LoadLine(ZONE, 100)), at, null, false), OPERATOR);
        UUID t = UUID.randomUUID();
        records.addTicket(FARM, new MillTicketRequest(t, load, mill, no,
                new BigDecimal(gross), new BigDecimal(tare),
                deduction == null ? null : new BigDecimal(deduction),
                at.plusMinutes(30), null, false), OPERATOR);
        return t;
    }

    String priceJson(UUID id, UUID ticketId, String price, LocalDate pricedOn, UUID corrects, Boolean voided) {
        return ("{\"id\":\"%s\",\"ticketId\":\"%s\",\"pricePerKg\":%s,\"pricedOn\":\"%s\"%s%s}")
                .formatted(id, ticketId, price, pricedOn,
                        corrects == null ? "" : ",\"correctsId\":\"" + corrects + "\"",
                        voided == null ? "" : ",\"voided\":" + voided);
    }

    @Test
    void priceRules() throws Exception {
        UUID t = loadWithTicket("P-1", "8720", "3000", "150");
        UUID p1 = UUID.randomUUID();
        String b1 = priceJson(p1, t, "2500", today, null, null);
        mvc.perform(post(BASE + "/ticket-prices").with(jwt().jwt(j -> j.subject(SUPERVISOR.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(b1)).andExpect(status().isCreated());
        // resend same id -> 201, one row
        mvc.perform(post(BASE + "/ticket-prices").with(jwt().jwt(j -> j.subject(SUPERVISOR.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(b1)).andExpect(status().isCreated());
        assertEquals(1, jdbc.queryForObject("select count(*) from ticket_prices where ticket_root_id = ?",
                Integer.class, t));
        // second current price -> 409
        mvc.perform(post(BASE + "/ticket-prices").with(jwt().jwt(j -> j.subject(SUPERVISOR.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(priceJson(UUID.randomUUID(), t, "2600", today, null, null)))
                .andExpect(status().isConflict());
        // correct -> 201
        UUID p2 = UUID.randomUUID();
        mvc.perform(post(BASE + "/ticket-prices").with(jwt().jwt(j -> j.subject(SUPERVISOR.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(priceJson(p2, t, "2600", today, p1, null)))
                .andExpect(status().isCreated());
        // correct same row twice -> 409
        mvc.perform(post(BASE + "/ticket-prices").with(jwt().jwt(j -> j.subject(SUPERVISOR.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(priceJson(UUID.randomUUID(), t, "2700", today, p1, null)))
                .andExpect(status().isConflict());
        // void without correctsId -> 400
        mvc.perform(post(BASE + "/ticket-prices").with(jwt().jwt(j -> j.subject(SUPERVISOR.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(priceJson(UUID.randomUUID(), t, "2500", today, null, true)))
                .andExpect(status().isBadRequest());
        // price 0 -> 400
        mvc.perform(post(BASE + "/ticket-prices").with(jwt().jwt(j -> j.subject(SUPERVISOR.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(priceJson(UUID.randomUUID(), t, "0", today, null, null)))
                .andExpect(status().isBadRequest());
        // future pricedOn -> 400
        mvc.perform(post(BASE + "/ticket-prices").with(jwt().jwt(j -> j.subject(SUPERVISOR.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(priceJson(UUID.randomUUID(), t, "2500", today.plusDays(1), null, null)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void priceFollowsCorrectedTicket_andCancelledTicketLosesPrice() throws Exception {
        UUID load = UUID.randomUUID();
        records.addLoad(FARM, new TruckLoadRequest(load, "B 11 D", "D",
                List.of(new LoadLine(ZONE, 100)), at, null, false), OPERATOR);
        UUID t1 = UUID.randomUUID();
        records.addTicket(FARM, new MillTicketRequest(t1, load, mill, "P-2",
                new BigDecimal("8720"), new BigDecimal("3000"), new BigDecimal("150"),
                at.plusMinutes(20), null, false), OPERATOR);
        UUID p1 = UUID.randomUUID();
        mvc.perform(post(BASE + "/ticket-prices").with(jwt().jwt(j -> j.subject(SUPERVISOR.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(priceJson(p1, t1, "2500", today, null, null)))
                .andExpect(status().isCreated());

        // Correct ticket net weight (8620 - 3000 = 5620, cut 150 -> payable 5470 -> 13675000.00)
        UUID t2 = UUID.randomUUID();
        records.addTicket(FARM, new MillTicketRequest(t2, load, mill, "P-2",
                new BigDecimal("8620"), new BigDecimal("3000"), new BigDecimal("150"),
                at.plusMinutes(25), t1, false), SUPERVISOR);

        mvc.perform(get(BASE + "/fruit-deliveries?from=" + today.minusDays(1) + "&to=" + today.plusDays(1))
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trips[?(@.loadRootId=='" + load + "')].amount", contains(13675000.0)))
                .andExpect(jsonPath("$.trips[?(@.loadRootId=='" + load + "')].changedSincePriced", contains(true)));

        // Re-price clears changedSincePriced
        mvc.perform(post(BASE + "/ticket-prices").with(jwt().jwt(j -> j.subject(SUPERVISOR.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(priceJson(UUID.randomUUID(), t2, "2500", today, p1, null)))
                .andExpect(status().isCreated());

        mvc.perform(get(BASE + "/fruit-deliveries?from=" + today.minusDays(1) + "&to=" + today.plusDays(1))
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trips[?(@.loadRootId=='" + load + "')].changedSincePriced", contains(false)));

        // Cancel ticket and enter a brand new one -> no_price
        records.addTicket(FARM, new MillTicketRequest(UUID.randomUUID(), load, mill, "P-2",
                new BigDecimal("8620"), new BigDecimal("3000"), new BigDecimal("150"),
                at.plusMinutes(25), t2, true), SUPERVISOR);
        records.addTicket(FARM, new MillTicketRequest(UUID.randomUUID(), load, mill, "P-2NEW",
                new BigDecimal("8620"), new BigDecimal("3000"), new BigDecimal("150"),
                at.plusMinutes(30), null, false), SUPERVISOR);

        mvc.perform(get(BASE + "/fruit-deliveries?from=" + today.minusDays(1) + "&to=" + today.plusDays(1))
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trips[?(@.loadRootId=='" + load + "')].status", contains("no_price")));
    }

    @Test
    void access_andNoPriceInReconciliationOrLoads() throws Exception {
        UUID t = loadWithTicket("P-3", "8000", "3000", "0");
        mvc.perform(post(BASE + "/ticket-prices").with(jwt().jwt(j -> j.subject(SUPERVISOR.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(priceJson(UUID.randomUUID(), t, "2000", today, null, null)))
                .andExpect(status().isCreated());

        String range = "?from=" + today.minusDays(1) + "&to=" + today.plusDays(1);
        mvc.perform(get(BASE + "/fruit-deliveries" + range).with(jwt().jwt(j -> j.subject(OPERATOR.toString()))))
                .andExpect(status().isForbidden());
        mvc.perform(get(BASE + "/fruit-deliveries" + range).with(jwt().jwt(j -> j.subject(CROP_ONLY_SUP.toString()))))
                .andExpect(status().isForbidden());
        // commerce_b2b is OFF, still 200 for supervisor with crop+commerce
        mvc.perform(get(BASE + "/fruit-deliveries" + range).with(jwt().jwt(j -> j.subject(SUPERVISOR.toString()))))
                .andExpect(status().isOk());

        // No price or amount leaks in /harvest-reconciliation or /truck-loads
        String recBody = mvc.perform(get(BASE + "/harvest-reconciliation" + range)
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR.toString()))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertFalse(recBody.contains("pricePerKg"));
        assertFalse(recBody.contains("\"amount\""));

        String loadBody = mvc.perform(get(BASE + "/truck-loads")
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString()))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertFalse(loadBody.contains("pricePerKg"));
        assertFalse(loadBody.contains("\"amount\""));

        // RLS checks
        jdbc.queryForList("select set_config('request.jwt.claim.sub', ?, true)", CROP_ONLY_SUP.toString());
        jdbc.execute("set local role authenticated");
        assertEquals(0, jdbc.queryForObject("select count(*) from ticket_prices where ticket_root_id = ?",
                Integer.class, t));
        jdbc.queryForList("select set_config('request.jwt.claim.sub', ?, true)", SUPERVISOR.toString());
        assertEquals(1, jdbc.queryForObject("select count(*) from ticket_prices where ticket_root_id = ?",
                Integer.class, t));
    }

    @Test
    void totalsSkipUnknowns_andEmptyRangeHasNullTotals() throws Exception {
        // Empty range first
        mvc.perform(get(BASE + "/fruit-deliveries?from=2020-01-01&to=2020-01-05")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.trips").value(0))
                .andExpect(jsonPath("$.totals.amount").value(nullValue()))
                .andExpect(jsonPath("$.totals.netKg").value(nullValue()));

        // 1 priced trip (net 5720, cut 150, price 2500)
        UUID t1 = loadWithTicket("P-T1", "8720", "3000", "150");
        mvc.perform(post(BASE + "/ticket-prices").with(jwt().jwt(j -> j.subject(SUPERVISOR.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(priceJson(UUID.randomUUID(), t1, "2500", today, null, null)))
                .andExpect(status().isCreated());
        // 1 trip with blank cut
        loadWithTicket("P-T2", "8000", "3000", null);
        // 1 trip without ticket
        records.addLoad(FARM, new TruckLoadRequest(UUID.randomUUID(), "B 12 D", "D",
                List.of(new LoadLine(ZONE, 100)), at, null, false), OPERATOR);

        mvc.perform(get(BASE + "/fruit-deliveries?from=" + today.minusDays(1) + "&to=" + today.plusDays(1))
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.trips").value(3))
                .andExpect(jsonPath("$.totals.pricedTrips").value(1))
                .andExpect(jsonPath("$.totals.amount").value(13925000.0))
                .andExpect(jsonPath("$.totals.avgPricePerKg").value(2500.0));
    }

    @Test
    void otherFarm_isForbidden_andVoidedLoadNotListed() throws Exception {
        UUID otherMill = UUID.randomUUID();
        UUID otherZone = jdbc.queryForObject("select id from zones where farm_id = ? limit 1", UUID.class, OTHER_FARM);
        UUID otherLoad = UUID.randomUUID();
        jdbc.update("insert into mills (id, farm_id, name, recorded_by) values (?, ?, 'OM', ?)", otherMill, OTHER_FARM, SUPERVISOR);
        jdbc.update("insert into truck_loads (id, farm_id, root_id, plate, driver_name, loaded_at, recorded_by)"
                + " values (?, ?, ?, 'X 1', 'D', now(), ?)", otherLoad, OTHER_FARM, otherLoad, OPERATOR);
        UUID otherTicket = UUID.randomUUID();
        jdbc.update("insert into mill_tickets (id, farm_id, root_id, load_root_id, mill_id, ticket_no, gross_kg, tare_kg, weighed_at, recorded_by)"
                + " values (?, ?, ?, ?, ?, 'OT-1', 8000, 3000, now(), ?)", otherTicket, OTHER_FARM, otherTicket, otherLoad, otherMill, OPERATOR);

        mvc.perform(post(BASE + "/ticket-prices").with(jwt().jwt(j -> j.subject(SUPERVISOR.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(priceJson(UUID.randomUUID(), otherTicket, "2500", today, null, null)))
                .andExpect(status().isForbidden());

        UUID voided = UUID.randomUUID();
        records.addLoad(FARM, new TruckLoadRequest(voided, "B 99 V", "D",
                List.of(new LoadLine(ZONE, 10)), at, null, false), OPERATOR);
        records.addLoad(FARM, new TruckLoadRequest(UUID.randomUUID(), "B 99 V", "D",
                List.of(new LoadLine(ZONE, 10)), at, voided, true), SUPERVISOR);

        mvc.perform(get(BASE + "/fruit-deliveries?from=" + today.minusDays(1) + "&to=" + today.plusDays(1))
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trips[?(@.loadRootId=='" + voided + "')]", hasSize(0)));
    }
}
