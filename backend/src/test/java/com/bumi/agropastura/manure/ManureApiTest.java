package com.bumi.agropastura.manure;

import com.bumi.agropastura.manure.ManureDtos.CollectRequest;
import com.bumi.agropastura.service.ConflictException;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Manure lots: stock from an append-only ledger, quarantine holds, discard, void, RLS. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
@Import(ManureApiTest.ClockOverride.class)
class ManureApiTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String BRAVO = "c0000000-0000-0000-0000-000000000002";
    static final String BASE = "/api/v1/farms/" + FARM + "/manure/lots";
    static final String MANAGER = "b0000000-0000-0000-0000-000000000002";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final String P1 = "00000000-0000-0000-0012-000000000001";
    static final String Q1 = "00000000-0000-0000-0012-000000000002";
    static final String DAIRY_A = "00000000-0000-0000-0012-000000000101";
    static final ZoneId JAKARTA = ZoneId.of("Asia/Jakarta");

    /** The system clock until a test pins it. */
    static class MutableClock extends Clock {
        Instant pinned;

        @Override public Instant instant() { return pinned == null ? Instant.now() : pinned; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(instant(), zone); }
    }

    @TestConfiguration
    static class ClockOverride {
        @Bean @Primary MutableClock testClock() { return new MutableClock(); }
    }

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired MutableClock clock;
    @Autowired ManureLotService service;
    @Autowired PlatformTransactionManager transactions;

    @BeforeEach
    void setUp() {
        clock.pinned = null;
        if (!TestTransaction.isActive()) return; // a committing test must not change the seed
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key = 'livestock'", ORG);
        jdbc.update("update farms set timezone = 'Asia/Jakarta' where id = ?::uuid", FARM);
    }

    // ------------------------------------------------------------------ helpers

    ResultActions send(String user, String url, String body) throws Exception {
        return mvc.perform(post(url).with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_JSON).content(body.replace('\'', '"')));
    }

    ResultActions read(String url) throws Exception {
        return mvc.perform(get(url).with(jwt().jwt(j -> j.subject(OPERATOR))));
    }

    static LocalDate today() {
        return LocalDate.now(JAKARTA);
    }

    static String body(String id, String pen, LocalDate on, int quantity) {
        return "{'id':'%s','penId':'%s','collectedOn':'%s','form':'solid','quantity':%d,'basis':'measured'}"
                .formatted(id, pen, on, quantity);
    }

    ResultActions collect(String id, String pen, LocalDate on, int quantity) throws Exception {
        return send(OPERATOR, BASE, body(id, pen, on, quantity));
    }

    String lot(String pen) throws Exception {
        String id = UUID.randomUUID().toString();
        collect(id, pen, today(), 120).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id));
        return id;
    }

    static String discardBody(String movementId, int quantity) {
        return "{'id':'%s','quantity':%d,'movedOn':'%s','reason':'washed away'}"
                .formatted(movementId, quantity, today());
    }

    ResultActions discard(String lot, int quantity) throws Exception {
        return send(SUPERVISOR, BASE + "/" + lot + "/discard", discardBody(UUID.randomUUID().toString(), quantity));
    }

    ResultActions action(String user, String lot, String action, String reason) throws Exception {
        return send(user, BASE + "/" + lot + "/" + action, "{'reason':'" + reason + "'}");
    }

    /** One field of one lot in the listing. */
    <T> T field(String lot, String name) throws Exception {
        String json = read(BASE).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        java.util.List<T> found = JsonPath.read(json, "$[?(@.id=='" + lot + "')]." + name);
        assertThat(found).hasSize(1);
        return found.get(0);
    }

    double onHand(String lot) throws Exception {
        return this.<Number>field(lot, "onHand").doubleValue();
    }

    boolean held(String lot) throws Exception {
        return this.<Boolean>field(lot, "held");
    }

    int count(String sql, String id) {
        return jdbc.queryForObject(sql, Integer.class, id);
    }

    String traceStatus(String lot) {
        return jdbc.queryForObject("select t.status from manure_lots l join trace_lots t on t.id = l.trace_lot_id"
                + " where l.id = ?::uuid", String.class, lot);
    }

    // ------------------------------------------------------------------ collection

    @Test
    void collect_createsLotTraceAndStock() throws Exception {
        String id = lot(P1);

        assertThat(onHand(id)).isEqualTo(120);
        assertThat(this.<String>field(id, "uomCode")).isEqualTo("kg");
        assertThat(held(id)).isFalse();
        assertThat(this.<String>field(id, "lotCode")).isEqualTo(
                "M-P1-" + today().toString().replace("-", "") + "-" + id.substring(0, 8));
        assertThat(count("select count(*) from manure_lots l join trace_lots t on t.id = l.trace_lot_id"
                + " where l.id = ?::uuid and t.lot_kind = 'livestock_output' and t.origin_domain = 'livestock'"
                + " and t.status = 'active' and t.quantity = 120", id)).isEqualTo(1);
    }

    @Test
    void collect_sameIdTwice_oneLot() throws Exception {
        String id = lot(P1);
        collect(id, P1, today(), 120).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id));

        assertThat(count("select count(*) from manure_lots where id = ?::uuid", id)).isEqualTo(1);
        assertThat(count("select count(*) from manure_movements where lot_id = ?::uuid", id)).isEqualTo(1);
        collect(id, P1, today(), 121).andExpect(status().isConflict());
    }

    /** Commits (the ledger cannot be cleaned up), so it calls the service and asserts on its own id only. */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void collect_sameIdAtOnce_oneLot() throws Exception {
        UUID id = UUID.randomUUID();
        CollectRequest r = new CollectRequest(id, UUID.fromString(P1), LocalDate.of(2026, 1, 5), "solid",
                BigDecimal.TEN, "estimated", null, null, null, null);
        UUID farm = UUID.fromString(FARM);
        UUID org = UUID.fromString(ORG);
        UUID user = UUID.fromString(OPERATOR);

        CompletableFuture<UUID> second = new TransactionTemplate(transactions).execute(s -> {
            service.collect(farm, org, user, r);
            CompletableFuture<UUID> other = CompletableFuture.supplyAsync(() -> service.collect(farm, org, user, r));
            assertThatThrownBy(() -> other.get(1, TimeUnit.SECONDS))
                    .isInstanceOf(java.util.concurrent.TimeoutException.class); // waits for the first one
            return other;
        });

        assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(id);
        assertThat(count("select count(*) from manure_movements where lot_id = ?::uuid", id.toString())).isEqualTo(1);
    }

    @Test
    void collect_usesFarmDay() throws Exception {
        clock.pinned = Instant.parse("2026-03-01T23:30:00Z"); // already 2 March in Jakarta

        collect(UUID.randomUUID().toString(), P1, LocalDate.of(2026, 3, 2), 5).andExpect(status().isCreated());
        collect(UUID.randomUUID().toString(), P1, LocalDate.of(2026, 3, 3), 5).andExpect(status().isBadRequest());
    }

    @Test
    void list_newestFirst() throws Exception {
        String older = UUID.randomUUID().toString();
        String newer = lot(P1);
        collect(older, P1, today().minusDays(3), 5).andExpect(status().isCreated());

        String json = read(BASE).andReturn().getResponse().getContentAsString();
        assertThat(json.indexOf(newer)).isLessThan(json.indexOf(older));
    }

    // ------------------------------------------------------------------ holds

    @Test
    void collect_fromQuarantinePen_isHeld() throws Exception {
        String id = lot(Q1);

        assertThat(held(id)).isTrue();
        assertThat(traceStatus(id)).isEqualTo("quarantined");
        read(BASE + "?available=true").andExpect(jsonPath("$[?(@.id=='" + id + "')].held").value(true));
        assertThatThrownBy(() -> service.draw(UUID.fromString(FARM), UUID.fromString(id), UUID.randomUUID(),
                "to_fertilizer", BigDecimal.ONE, UUID.randomUUID(), today(), null, UUID.fromString(OPERATOR)))
                .isInstanceOf(ConflictException.class);
        discard(id, 5).andExpect(status().isOk()).andExpect(jsonPath("$.onHand").value(115.0));
    }

    @Test
    void lateQuarantine_holdsLot() throws Exception {
        String id = lot(P1);
        assertThat(held(id)).isFalse();

        jdbc.update("insert into quarantine_holds (farm_id, group_id, reason, starts_at, created_by)"
                        + " values (?::uuid, ?::uuid, 'sick cow', now() - interval '1 day', ?::uuid)",
                FARM, DAIRY_A, SUPERVISOR);

        assertThat(held(id)).isTrue();
        String before = UUID.randomUUID().toString();
        collect(before, P1, today().minusDays(5), 5).andExpect(status().isCreated());
        assertThat(held(before)).isFalse(); // collected before the hold started
    }

    @Test
    void release_needsManagerAndReason() throws Exception {
        String id = lot(Q1);

        action(SUPERVISOR, id, "release", "tested clean").andExpect(status().isForbidden());
        action(MANAGER, id, "release", "  ").andExpect(status().isBadRequest());
        action(MANAGER, id, "release", "tested clean").andExpect(status().isOk());

        assertThat(held(id)).isFalse();
        assertThat(traceStatus(id)).isEqualTo("active");
        action(MANAGER, id, "release", "again").andExpect(status().isConflict());
    }

    @Test
    void release_notHeld_409() throws Exception {
        action(MANAGER, lot(P1), "release", "no hold").andExpect(status().isConflict());
    }

    // ------------------------------------------------------------------ discard and void

    @Test
    void discard_moreThanLeft_409() throws Exception {
        String id = lot(P1);

        discard(id, 121).andExpect(status().isConflict());
        assertThat(onHand(id)).isEqualTo(120);
    }

    @Test
    void discard_sameIdTwice_oneMovement() throws Exception {
        String id = lot(P1);
        String url = BASE + "/" + id + "/discard";
        String movement = UUID.randomUUID().toString();

        send(SUPERVISOR, url, discardBody(movement, 120)).andExpect(jsonPath("$.onHand").value(0.0));
        send(SUPERVISOR, url, discardBody(movement, 120)).andExpect(status().isOk())
                .andExpect(jsonPath("$.onHand").value(0.0));

        assertThat(count("select count(*) from manure_movements where lot_id = ?::uuid", id)).isEqualTo(2);
        assertThat(traceStatus(id)).isEqualTo("consumed");
        read(BASE + "?available=true").andExpect(jsonPath("$[?(@.id=='" + id + "')]").isEmpty());
        send(SUPERVISOR, url, discardBody(movement, 7)).andExpect(status().isConflict());
    }

    @Test
    void discard_roleAndDateChecked() throws Exception {
        String id = lot(P1);
        String url = BASE + "/" + id + "/discard";

        send(OPERATOR, url, discardBody(UUID.randomUUID().toString(), 1)).andExpect(status().isForbidden());
        for (LocalDate on : new LocalDate[] {today().minusDays(1), today().plusDays(1)}) {
            send(SUPERVISOR, url, "{'id':'%s','quantity':1,'movedOn':'%s','reason':'x'}"
                    .formatted(UUID.randomUUID(), on)).andExpect(status().isBadRequest());
        }
    }

    @Test
    void void_onlyWhenUntouched() throws Exception {
        String untouched = lot(P1);
        String used = lot(P1);

        action(OPERATOR, untouched, "void", "typo").andExpect(status().isForbidden());
        action(SUPERVISOR, untouched, "void", "typo").andExpect(status().isOk());
        assertThat(onHand(untouched)).isZero();
        assertThat(this.<Boolean>field(untouched, "voided")).isTrue();
        assertThat(traceStatus(untouched)).isEqualTo("voided");
        read(BASE + "?available=true")
                .andExpect(jsonPath("$[?(@.id=='" + untouched + "')]").isEmpty())
                .andExpect(jsonPath("$[?(@.id=='" + used + "')]").isNotEmpty());

        discard(used, 1).andExpect(status().isOk());
        action(SUPERVISOR, used, "void", "typo").andExpect(status().isConflict());
    }

    // ------------------------------------------------------------------ tenancy and database rules

    @Test
    void otherFarmPen_denied() throws Exception {
        String pen = UUID.randomUUID().toString();
        jdbc.update("insert into livestock_pens (id, farm_id, code, name) values (?::uuid, ?::uuid, 'BX', 'Bravo')",
                pen, BRAVO);

        collect(UUID.randomUUID().toString(), pen, today(), 5).andExpect(status().isForbidden());
        action(MANAGER, UUID.randomUUID().toString(), "release", "x").andExpect(status().isForbidden());
    }

    @Test
    void rls_readOnly() {
        for (String table : new String[] {"biogas_digesters", "manure_lots", "manure_movements", "biogas_logs"}) {
            jdbc.execute("savepoint rls");
            jdbc.execute("set local role authenticated");
            assertThatThrownBy(() -> jdbc.execute("insert into " + table + " default values"))
                    .hasStackTraceContaining("permission denied");
            jdbc.execute("rollback to savepoint rls"); // also restores the role
        }
    }

    @Test
    void guards_refuseEdits() throws Exception {
        String id = lot(P1);
        for (String sql : new String[] {
                "update manure_lots set quantity = 1 where id = ?::uuid",
                "delete from manure_lots where id = ?::uuid",
                "update manure_movements set quantity = 1 where lot_id = ?::uuid",
                "delete from manure_movements where lot_id = ?::uuid"}) {
            jdbc.execute("savepoint guard");
            assertThatThrownBy(() -> jdbc.update(sql, id)).as(sql)
                    .hasStackTraceContaining("manure_");
            jdbc.execute("rollback to savepoint guard");
        }
    }
}
