package com.bumi.agropastura.manure;

import com.bumi.agropastura.manure.ManureDtos.CollectRequest;
import com.jayway.jsonpath.JsonPath;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Fertilizer recipe lines that draw from manure lots: stock, filled N/P/K, trace edges, all or nothing. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class ManureToBatchTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final String P1 = "00000000-0000-0000-0012-000000000001";
    static final String Q1 = "00000000-0000-0000-0012-000000000002";
    static final ZoneId JAKARTA = ZoneId.of("Asia/Jakarta");

    /** Where a test works: the seed farm (rolled back), or a farm of its own when it has to commit. */
    record Site(String org, String farm, String pen, String supervisor) {
    }

    static final Site SEED = new Site(ORG, FARM, P1, SUPERVISOR);

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ManureLotService lots;
    @Autowired PlatformTransactionManager transactions;

    @BeforeEach
    void setTimezone() {
        if (org.springframework.test.context.transaction.TestTransaction.isActive()) {
            jdbc.update("update farms set timezone = 'Asia/Jakarta' where id = ?::uuid", FARM);
        }
    }

    // ------------------------------------------------------------------ helpers

    /** Yesterday where the farm is, so the request's own past-or-present check passes in any server zone. */
    static LocalDate batchDay() {
        return LocalDate.now(JAKARTA).minusDays(1);
    }

    Site ownSite() {
        String org = UUID.randomUUID().toString();
        String farm = UUID.randomUUID().toString();
        String pen = UUID.randomUUID().toString();
        String user = UUID.randomUUID().toString();
        jdbc.update("insert into auth.users (id) values (?::uuid)", user);
        jdbc.update("insert into organizations (id, name) values (?::uuid, 'manure test')", org);
        jdbc.update("insert into org_module_configs (organization_id, module_key, enabled)"
                + " values (?::uuid, 'inventory', true)"
                + " on conflict (organization_id, module_key) do update set enabled = true", org);
        jdbc.update("insert into farms (id, organization_id, code, name) values (?::uuid, ?::uuid, 'MT', 'MT')",
                farm, org);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role)"
                + " values (?::uuid, ?::uuid, 'supervisor')", org, user);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role) values (?::uuid, ?::uuid, 'supervisor')",
                farm, user);
        jdbc.update("insert into livestock_pens (id, farm_id, code, name) values (?::uuid, ?::uuid, 'T1', 'T1')",
                pen, farm);
        return new Site(org, farm, pen, user);
    }

    /** A collected lot, returned as its manure lot id. */
    String lot(Site s, String id, String pen, int kg, String n) {
        lots.collect(UUID.fromString(s.farm()), UUID.fromString(s.org()), UUID.fromString(OPERATOR),
                new CollectRequest(UUID.fromString(id), UUID.fromString(pen), batchDay().minusDays(2), "solid",
                        BigDecimal.valueOf(kg), "measured", n == null ? null : new BigDecimal(n), null, null, null));
        return id;
    }

    String lot(int kg, String n) {
        return lot(SEED, UUID.randomUUID().toString(), P1, kg, n);
    }

    String traceLot(String lot) {
        return jdbc.queryForObject("select trace_lot_id::text from manure_lots where id = ?::uuid", String.class, lot);
    }

    /** A recipe line on a manure lot; {@code extra} adds JSON fields such as nPct or drawQuantity. */
    String line(String lot, int quantity, String extra) {
        return rawLine("internal_manure", traceLot(lot), quantity, extra);
    }

    static String rawLine(String kind, String traceLot, int quantity, String extra) {
        return "{'sourceKind':'%s','itemLabel':'Manure','quantity':%d%s%s}".formatted(kind, quantity,
                traceLot == null ? "" : ",'sourceTraceLotId':'" + traceLot + "'",
                extra.isEmpty() ? "" : "," + extra);
    }

    ResultActions batch(Site s, String form, int output, LocalDate startedOn, String... lines) throws Exception {
        String body = "{'batchCode':'M-%s','form':'%s','startedOn':'%s','outputQuantity':%d,'lines':[%s]}"
                .formatted(UUID.randomUUID(), form, startedOn, output, String.join(",", lines));
        return mvc.perform(post("/api/v1/farms/" + s.farm() + "/fertilizer/batches")
                .with(jwt().jwt(j -> j.subject(s.supervisor())))
                .contentType(MediaType.APPLICATION_JSON).content(body.replace('\'', '"')));
    }

    ResultActions solid(Site s, int output, String... lines) throws Exception {
        return batch(s, "solid", output, batchDay(), lines);
    }

    static String idOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");
    }

    BigDecimal number(String sql, String id) {
        return jdbc.queryForObject(sql, BigDecimal.class, id);
    }

    BigDecimal onHand(String lot) {
        return number("select sum(quantity) from manure_movements where lot_id = ?::uuid", lot);
    }

    BigDecimal storedN(String batch) {
        return number("select n_pct from fertilizer_bom_lines where batch_id = ?::uuid", batch);
    }

    BigDecimal estN(String batch) {
        return number("select est_n_pct from fertilizer_batches where id = ?::uuid", batch);
    }

    record Edge(BigDecimal quantity, String uom) {
    }

    List<Edge> edges(String lot) {
        return jdbc.query("select quantity, uom_code from trace_lot_edges where parent_lot_id = ?::uuid",
                (rs, i) -> new Edge(rs.getBigDecimal("quantity"), rs.getString("uom_code")), traceLot(lot));
    }

    int batchCount(Site s) {
        return jdbc.queryForObject("select count(*) from fertilizer_batches where farm_id = ?::uuid",
                Integer.class, s.farm());
    }

    // ------------------------------------------------------------------ drawing

    @Test
    void solidBatch_drawsLot() throws Exception {
        String lot = lot(1000, "1.5");

        String batch = idOf(solid(SEED, 800, line(lot, 900, "")));

        assertThat(onHand(lot)).isEqualByComparingTo("100");
        assertThat(storedN(batch)).isEqualByComparingTo("1.5");
        assertThat(estN(batch)).isEqualByComparingTo("1.6875"); // 13.5 kg N in 800 kg
        assertThat(number("select est_p_pct from fertilizer_batches where id = ?::uuid", batch))
                .isEqualByComparingTo("0"); // the lot's P is unknown
        assertThat(edges(lot)).singleElement().satisfies(e -> {
            assertThat(e.quantity()).isEqualByComparingTo("900");
            assertThat(e.uom()).isEqualTo("kg");
        });
        assertThat(jdbc.queryForObject("select count(*) from manure_movements where lot_id = ?::uuid"
                        + " and kind = 'to_fertilizer' and reference_id = ?::uuid and moved_on = ?",
                Integer.class, lot, batch, batchDay())).isEqualTo(1);
    }

    @Test
    void liquidBatch_fromSolidLot() throws Exception {
        String lot = lot(1000, "2.0");

        String batch = idOf(batch(SEED, "liquid", 200, batchDay(), line(lot, 200, "'drawQuantity':50")));

        assertThat(onHand(lot)).isEqualByComparingTo("950");
        assertThat(storedN(batch)).isEqualByComparingTo("0.5");
        assertThat(estN(batch)).isEqualByComparingTo("0.5");
        assertThat(edges(lot)).singleElement().satisfies(e -> {
            assertThat(e.quantity()).isEqualByComparingTo("50");
            assertThat(e.uom()).isEqualTo("kg");
        });
    }

    @Test
    void liquidBatch_withoutDraw_400() throws Exception {
        String lot = lot(1000, "2.0");

        batch(SEED, "liquid", 200, batchDay(), line(lot, 200, "")).andExpect(status().isBadRequest());

        assertThat(onHand(lot)).isEqualByComparingTo("1000");
    }

    @Test
    void sameUnit_drawMustMatchQuantity() throws Exception {
        String lot = lot(1000, "1.5");

        solid(SEED, 100, line(lot, 100, "'drawQuantity':90")).andExpect(status().isBadRequest());
        assertThat(onHand(lot)).isEqualByComparingTo("1000");
        solid(SEED, 100, line(lot, 100, "'drawQuantity':100.0000")).andExpect(status().isCreated());
        assertThat(onHand(lot)).isEqualByComparingTo("900");
    }

    @Test
    void manureLot_needsManureKind() throws Exception {
        String lot = lot(1000, "1.5");

        solid(SEED, 100, rawLine("internal_residue", traceLot(lot), 100, "")).andExpect(status().isBadRequest());
        assertThat(onHand(lot)).isEqualByComparingTo("1000");
    }

    @Test
    void drawQuantity_withoutManureLot_400() throws Exception {
        String other = UUID.randomUUID().toString();
        jdbc.update("insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind, origin_domain,"
                        + " quantity, uom_code, status, created_by) values (?::uuid, ?::uuid, ?::uuid, ?,"
                        + " 'bulk_processed', 'fertilizer', 10, 'kg', 'active', ?::uuid)",
                other, ORG, FARM, "X-" + other, SUPERVISOR);

        solid(SEED, 100, rawLine("internal_manure", null, 100, "'drawQuantity':100"))
                .andExpect(status().isBadRequest());
        solid(SEED, 100, rawLine("internal_residue", other, 100, "'drawQuantity':100"))
                .andExpect(status().isBadRequest());

        // without it, a lot that is not manure behaves as before: the edge is in the batch's amount and unit
        solid(SEED, 100, rawLine("internal_residue", other, 100, "")).andExpect(status().isCreated());
        assertThat(number("select quantity from trace_lot_edges where parent_lot_id = ?::uuid", other))
                .isEqualByComparingTo("100");
    }

    // ------------------------------------------------------------------ N, P, K

    @Test
    void typedValue_wins_evenZero() throws Exception {
        String lot = lot(1000, "1.5");

        String batch = idOf(solid(SEED, 100, line(lot, 100, "'nPct':0")));

        assertThat(storedN(batch)).isEqualByComparingTo("0");
        assertThat(estN(batch)).isEqualByComparingTo("0");
    }

    @Test
    void unknownLotValue_staysZero() throws Exception {
        String batch = idOf(solid(SEED, 100, line(lot(1000, null), 100, "")));

        assertThat(storedN(batch)).isEqualByComparingTo("0");
    }

    @Test
    void filledValue_roundsHalfUp() throws Exception {
        String lot = lot(1000, "1");

        String batch = idOf(batch(SEED, "liquid", 3, batchDay(), line(lot, 3, "'drawQuantity':2")));

        assertThat(storedN(batch)).isEqualByComparingTo("0.6667");
    }

    @Test
    void filledValueAbove100_400() throws Exception {
        String lot = lot(1000, "2.0");

        batch(SEED, "liquid", 10, batchDay(), line(lot, 1, "'drawQuantity':51")).andExpect(status().isBadRequest());

        assertThat(onHand(lot)).isEqualByComparingTo("1000");
    }

    // ------------------------------------------------------------------ refusals

    @Test
    void heldLot_409_thenReleased_201() throws Exception {
        String lot = lot(SEED, UUID.randomUUID().toString(), Q1, 1000, "1.5");

        solid(SEED, 100, line(lot, 100, "")).andExpect(status().isConflict());
        assertThat(onHand(lot)).isEqualByComparingTo("1000");

        lots.release(UUID.fromString(FARM), UUID.fromString(lot), "tested clean", UUID.fromString(SUPERVISOR));

        solid(SEED, 100, line(lot, 100, "")).andExpect(status().isCreated());
        assertThat(onHand(lot)).isEqualByComparingTo("900");
    }

    @Test
    void lotAfterBatchStart_400() throws Exception {
        String lot = lot(1000, "1.5"); // collected two days before batchDay

        batch(SEED, "solid", 100, batchDay().minusDays(3), line(lot, 100, "")).andExpect(status().isBadRequest());

        assertThat(onHand(lot)).isEqualByComparingTo("1000");
    }

    @Test
    void lotOfAnotherFarm_403() throws Exception {
        Site other = ownSite();
        String lot = lot(other, UUID.randomUUID().toString(), other.pen(), 1000, "1.5");

        solid(SEED, 100, line(lot, 100, "")).andExpect(status().isForbidden());

        assertThat(onHand(lot)).isEqualByComparingTo("1000");
    }

    // ------------------------------------------------------------------ all or nothing (these commit)

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void overdraw_rollsBackAll() throws Exception {
        Site s = ownSite();
        // lots are drawn in id order, so the one that succeeds must sort first for the rollback to mean anything
        List<String> ids = Stream.of(UUID.randomUUID(), UUID.randomUUID()).sorted().map(UUID::toString).toList();
        String enough = lot(s, ids.get(0), s.pen(), 1000, "1.5");
        String tooSmall = lot(s, ids.get(1), s.pen(), 10, "1.5");

        solid(s, 100, line(tooSmall, 11, ""), line(enough, 500, "")).andExpect(status().isConflict());

        assertThat(batchCount(s)).isZero();
        assertThat(onHand(enough)).isEqualByComparingTo("1000");
        assertThat(onHand(tooSmall)).isEqualByComparingTo("10");
        assertThat(edges(enough)).isEmpty();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void sameLotOnTwoLines() throws Exception {
        Site s = ownSite();
        String lot = lot(s, UUID.randomUUID().toString(), s.pen(), 1000, "1.5");

        solid(s, 100, line(lot, 600, ""), line(lot, 600, "")).andExpect(status().isConflict());
        assertThat(onHand(lot)).isEqualByComparingTo("1000");
        assertThat(batchCount(s)).isZero();

        solid(s, 100, line(lot, 400, ""), line(lot, 400, "")).andExpect(status().isCreated());
        assertThat(onHand(lot)).isEqualByComparingTo("200");
        assertThat(edges(lot)).hasSize(2);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void twoBatchesAtOnce_oneWins() throws Exception {
        Site s = ownSite();
        String lot = lot(s, UUID.randomUUID().toString(), s.pen(), 1000, "1.5");
        String line = line(lot, 600, "");

        // both requests queue behind this row lock, so they are certainly in flight together
        List<CompletableFuture<Integer>> calls = new TransactionTemplate(transactions).execute(tx -> {
            jdbc.queryForList("select 1 from manure_lots where id = ?::uuid for update", lot);
            List<CompletableFuture<Integer>> started = Stream.of(1, 2)
                    .map(i -> CompletableFuture.supplyAsync(() -> {
                        try {
                            return solid(s, 600, line).andReturn().getResponse().getStatus();
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                    }))
                    .toList();
            assertThatThrownBy(() -> CompletableFuture.anyOf(started.toArray(CompletableFuture[]::new))
                    .get(2, TimeUnit.SECONDS)).isInstanceOf(java.util.concurrent.TimeoutException.class);
            return started;
        });

        assertThat(List.of(calls.get(0).get(30, TimeUnit.SECONDS), calls.get(1).get(30, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(201, 409);
        assertThat(onHand(lot)).isEqualByComparingTo("400");
        assertThat(batchCount(s)).isEqualTo(1);
    }
}
