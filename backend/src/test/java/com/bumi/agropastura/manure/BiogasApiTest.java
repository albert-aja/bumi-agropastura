package com.bumi.agropastura.manure;

import com.bumi.agropastura.manure.ManureDtos.CollectRequest;
import com.bumi.agropastura.manure.ManureDtos.DigesterRequest;
import com.bumi.agropastura.manure.ManureDtos.GasLogRequest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Digesters, feeds, digestate trace edges, the gas and electricity log and its summary. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
@Import(ManureApiTest.ClockOverride.class)
class BiogasApiTest {

    static final String ORG = ManureApiTest.ORG;
    static final String FARM = ManureApiTest.FARM;
    static final String BRAVO = ManureApiTest.BRAVO;
    static final String SUPERVISOR = ManureApiTest.SUPERVISOR;
    static final String OPERATOR = ManureApiTest.OPERATOR;
    static final String P1 = ManureApiTest.P1;
    static final String Q1 = ManureApiTest.Q1;
    static final String ROOT = "/api/v1/farms/" + FARM;
    static final String BIOGAS = ROOT + "/biogas";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        ManureApiTest.db(r);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ManureApiTest.MutableClock clock;
    @Autowired ManureLotService lots;
    @Autowired BiogasService biogas;

    @BeforeEach
    void setUp() {
        clock.pinned = null;
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key in ('livestock', 'inventory')", ORG);
        jdbc.update("update farms set timezone = 'Asia/Jakarta' where id = ?::uuid", FARM);
    }

    // ------------------------------------------------------------------ helpers

    static LocalDate today() {
        return ManureApiTest.today();
    }

    static LocalDate ago(int days) {
        return today().minusDays(days);
    }

    static String uuid() {
        return UUID.randomUUID().toString();
    }

    ResultActions send(String user, String url, String body) throws Exception {
        return mvc.perform(post(url).with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_JSON).content(body.replace('\'', '"')));
    }

    ResultActions read(String url) throws Exception {
        return mvc.perform(get(url).with(jwt().jwt(j -> j.subject(OPERATOR))));
    }

    static String json(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    static String digesterBody(String code, int retentionDays) {
        return "{'code':'%s','name':'Dome','volumeM3':12.5,'retentionDays':%d}".formatted(code, retentionDays);
    }

    String digester(int retentionDays) throws Exception {
        return JsonPath.read(json(send(SUPERVISOR, BIOGAS + "/digesters",
                digesterBody("BG-" + uuid().substring(0, 8), retentionDays)).andExpect(status().isCreated())), "$.id");
    }

    ResultActions retire(String user, String digester, LocalDate on) throws Exception {
        return send(user, BIOGAS + "/digesters/" + digester + "/retire", "{'retiredOn':'" + on + "'}");
    }

    String lot(String pen, String form, int quantity, LocalDate on) {
        UUID id = UUID.randomUUID();
        lots.collect(UUID.fromString(FARM), UUID.fromString(ORG), UUID.fromString(OPERATOR), new CollectRequest(
                id, UUID.fromString(pen), on, form, BigDecimal.valueOf(quantity), "measured", null, null, null, null));
        return id.toString();
    }

    String solid(int kg) {
        return lot(P1, "solid", kg, ago(40));
    }

    static String feedBody(String id, String lot, Object quantity, LocalDate on) {
        return "{'id':'%s','lotId':'%s','quantity':%s,'fedOn':'%s'}".formatted(id, lot, quantity, on);
    }

    ResultActions feed(String digester, String id, String lot, Object quantity, LocalDate on) throws Exception {
        return send(OPERATOR, BIOGAS + "/digesters/" + digester + "/feeds", feedBody(id, lot, quantity, on));
    }

    ResultActions feed(String digester, String lot, int quantity, LocalDate on) throws Exception {
        return feed(digester, uuid(), lot, quantity, on);
    }

    static String digestateBody(String id, LocalDate on, int quantity) {
        return "{'id':'%s','collectedOn':'%s','form':'liquid','quantity':%d,'basis':'estimated'}"
                .formatted(id, on, quantity);
    }

    ResultActions digestate(String digester, String id, LocalDate on, int quantity) throws Exception {
        return send(OPERATOR, BIOGAS + "/digesters/" + digester + "/digestate", digestateBody(id, on, quantity));
    }

    String digestate(String digester, LocalDate on) throws Exception {
        String id = uuid();
        digestate(digester, id, on, 500).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id));
        return id;
    }

    static String logBody(String id, LocalDate on, Object gas, Object kwh) {
        return "{'id':'%s','loggedOn':'%s','gasM3':%s,'electricityKwh':%s}".formatted(id, on, gas, kwh);
    }

    ResultActions log(String digester, String id, LocalDate on, Object gas, Object kwh) throws Exception {
        return send(OPERATOR, BIOGAS + "/digesters/" + digester + "/logs", logBody(id, on, gas, kwh));
    }

    String log(String digester, LocalDate on, int gas) throws Exception {
        String id = uuid();
        log(digester, id, on, gas, null).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id));
        return id;
    }

    ResultActions voidLog(String user, String log) throws Exception {
        return send(user, BIOGAS + "/logs/" + log + "/void", "{'reason':'typo'}");
    }

    ResultActions logs(String digester, LocalDate from, LocalDate to) throws Exception {
        return read(BIOGAS + "/digesters/" + digester + "/logs?from=" + from + "&to=" + to);
    }

    ResultActions summary(String digester, LocalDate from, LocalDate to) throws Exception {
        return read(BIOGAS + "/digesters/" + digester + "/summary?from=" + from + "&to=" + to);
    }

    /** A number of the last 30 days' summary, null when unknown. */
    BigDecimal total(String digester, String field) throws Exception {
        Object value = JsonPath.read(json(summary(digester, ago(30), today()).andExpect(status().isOk())),
                "$." + field);
        return value == null ? null : new BigDecimal(value.toString());
    }

    BigDecimal onHand(String lot) {
        return jdbc.queryForObject("select sum(quantity) from manure_movements where lot_id = ?::uuid",
                BigDecimal.class, lot);
    }

    int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    /** Edges from one manure lot to another. */
    int edges(String parent, String child) {
        return count("select count(*) from trace_lot_edges e"
                + " join manure_lots p on p.trace_lot_id = e.parent_lot_id"
                + " join manure_lots c on c.trace_lot_id = e.child_lot_id where p.id = ?::uuid and c.id = ?::uuid",
                parent, child);
    }

    // ------------------------------------------------------------------ digesters

    @Test
    void digester_createListRetire() throws Exception {
        String code = "BG-" + uuid().substring(0, 8);
        String id = JsonPath.read(json(send(SUPERVISOR, BIOGAS + "/digesters", digesterBody(code, 30))
                .andExpect(status().isCreated())), "$.id");
        send(SUPERVISOR, BIOGAS + "/digesters", digesterBody(code, 30)).andExpect(status().isConflict());
        send(SUPERVISOR, BIOGAS + "/digesters", digesterBody("X", 0)).andExpect(status().isBadRequest());

        read(BIOGAS + "/digesters").andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id=='" + id + "')].code").value(code))
                .andExpect(jsonPath("$[?(@.id=='" + id + "')].retentionDays").value(30));

        retire(SUPERVISOR, id, today().plusDays(1)).andExpect(status().isBadRequest());
        send(SUPERVISOR, BIOGAS + "/digesters/" + id + "/retire", "{}").andExpect(status().isBadRequest());
        retire(SUPERVISOR, id, today()).andExpect(status().isOk());
        retire(SUPERVISOR, id, today()).andExpect(status().isConflict());
        read(BIOGAS + "/digesters")
                .andExpect(jsonPath("$[?(@.id=='" + id + "')].retiredOn").value(today().toString()));
    }

    // ------------------------------------------------------------------ feeding

    @Test
    void feed_drawsLot() throws Exception {
        String d = digester(30);
        String lot = solid(120);
        String movement = uuid();
        feed(d, movement, lot, 80, today()).andExpect(status().isCreated()).andExpect(jsonPath("$.onHand").value(40.0));
        feed(d, movement, lot, 80, today()).andExpect(status().isCreated()).andExpect(jsonPath("$.onHand").value(40.0));

        assertThat(onHand(lot)).isEqualByComparingTo("40");
        assertThat(count("select count(*) from manure_movements where id = ?::uuid and kind = 'to_digester'"
                + " and reference_id = ?::uuid", movement, d)).isEqualTo(1);

        feed(d, movement, lot, 70, today()).andExpect(status().isConflict());
        feed(digester(30), movement, lot, 80, today()).andExpect(status().isConflict());
        feed(d, lot, 41, today()).andExpect(status().isConflict());
        feed(d, lot, 1, today().plusDays(1)).andExpect(status().isBadRequest());
    }

    @Test
    void heldLot_cannotBeFed() throws Exception {
        String d = digester(30);
        String lot = lot(Q1, "solid", 120, ago(1));

        feed(d, lot, 1, today()).andExpect(status().isConflict());
        assertThat(onHand(lot)).isEqualByComparingTo("120");
    }

    // ------------------------------------------------------------------ digestate and trace

    @Test
    void digestate_tracesFedLots() throws Exception {
        String d = digester(30);
        String recent = solid(100);
        String edgeOfWindow = solid(100);
        String tooOld = solid(100);
        feed(d, recent, 10, ago(5)).andExpect(status().isCreated());
        feed(d, edgeOfWindow, 10, ago(30)).andExpect(status().isCreated());
        feed(d, tooOld, 10, ago(31)).andExpect(status().isCreated());

        String out = digestate(d, today());

        assertThat(edges(recent, out)).isEqualTo(1);
        assertThat(edges(edgeOfWindow, out)).isEqualTo(1);
        assertThat(edges(tooOld, out)).isZero();
        assertThat(count("select count(*) from trace_lot_edges e join manure_lots c on c.trace_lot_id = e.child_lot_id"
                + " where c.id = ?::uuid and e.relation_type = 'processed_into' and e.source_domain = 'livestock'"
                + " and e.quantity is null and e.uom_code is null", out)).isEqualTo(2);

        String code = jdbc.queryForObject("select code from biogas_digesters where id = ?::uuid", String.class, d);
        read(ROOT + "/manure/lots")
                .andExpect(jsonPath("$[?(@.id=='" + out + "')].kind").value("digestate"))
                .andExpect(jsonPath("$[?(@.id=='" + out + "')].digesterId").value(d))
                .andExpect(jsonPath("$[?(@.id=='" + out + "')].held").value(false))
                .andExpect(jsonPath("$[?(@.id=='" + out + "')].onHand").value(500.0))
                .andExpect(jsonPath("$[?(@.id=='" + out + "')].lotCode").value("D-" + code + "-"
                        + today().toString().replace("-", "") + "-" + out.substring(0, 8)));
    }

    @Test
    void digestate_repeatAndConflict_andNoFeedMeansNoEdge() throws Exception {
        String d = digester(30);
        String id = uuid();
        digestate(d, id, today(), 500).andExpect(status().isCreated());
        digestate(d, id, today(), 500).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id));
        digestate(d, id, today(), 499).andExpect(status().isConflict());
        digestate(digester(30), id, today(), 500).andExpect(status().isConflict());
        digestate(d, uuid(), today().plusDays(1), 5).andExpect(status().isBadRequest());

        assertThat(count("select count(*) from manure_movements where lot_id = ?::uuid", id)).isEqualTo(1);
        assertThat(count("select count(*) from trace_lot_edges e join manure_lots c on c.trace_lot_id = e.child_lot_id"
                + " where c.id = ?::uuid", id)).isZero();
    }

    @Test
    void digestate_goesIntoBatch() throws Exception {
        String d = digester(30);
        String pen = solid(100);
        feed(d, pen, 100, ago(10)).andExpect(status().isCreated());
        String out = digestate(d, ago(2));
        String trace = jdbc.queryForObject("select trace_lot_id::text from manure_lots where id = ?::uuid",
                String.class, out);

        String batch = JsonPath.read(json(send(SUPERVISOR, ROOT + "/fertilizer/batches",
                ("{'batchCode':'BG-%s','form':'liquid','startedOn':'%s','outputQuantity':500,'lines':["
                        + "{'sourceKind':'internal_manure','itemLabel':'Digestate','quantity':500,"
                        + "'sourceTraceLotId':'%s'}]}").formatted(uuid(), ago(1), trace))
                .andExpect(status().isCreated())), "$.id");

        assertThat(onHand(out)).isEqualByComparingTo("0");
        assertThat(count("with recursive up(id) as ("
                + " select trace_lot_id from fertilizer_batches where id = ?::uuid"
                + " union select e.parent_lot_id from trace_lot_edges e join up on e.child_lot_id = up.id)"
                + " select count(*) from up join manure_lots l on l.trace_lot_id = up.id where l.id = ?::uuid",
                batch, pen)).isEqualTo(1);
    }

    @Test
    void lateFeed_addsTheMissingEdge() throws Exception {
        String d = digester(30);
        String onFeedDay = digestate(d, ago(35));
        String lastDay = digestate(d, ago(5));
        String tooLate = digestate(d, ago(4));
        String before = digestate(d, ago(36));
        String voided = digestate(d, ago(20));
        send(SUPERVISOR, ROOT + "/manure/lots/" + voided + "/void", "{'reason':'x'}").andExpect(status().isOk());
        String other = digestate(digester(30), ago(20));

        String pen = solid(100);
        feed(d, pen, 10, ago(35)).andExpect(status().isCreated());

        assertThat(edges(pen, onFeedDay)).isEqualTo(1);
        assertThat(edges(pen, lastDay)).isEqualTo(1);
        assertThat(edges(pen, tooLate)).isZero();
        assertThat(edges(pen, before)).isZero();
        assertThat(edges(pen, voided)).isZero();
        assertThat(edges(pen, other)).isZero();
    }

    @Test
    void oneEdgeForTwoFeedsOfOneLot() throws Exception {
        String d = digester(30);
        String pen = solid(100);
        feed(d, pen, 10, ago(9)).andExpect(status().isCreated());
        feed(d, pen, 10, ago(8)).andExpect(status().isCreated());
        String out = digestate(d, today());
        feed(d, pen, 10, ago(7)).andExpect(status().isCreated());

        assertThat(edges(pen, out)).isEqualTo(1);
    }

    @Test
    void recirculatedDigestate_getsNoEdge() throws Exception {
        String d = digester(30);
        String first = digestate(d, ago(3));
        feed(d, first, 100, ago(3)).andExpect(status().isCreated());
        String second = digestate(d, ago(1));
        feed(d, first, 100, ago(2)).andExpect(status().isCreated());

        assertThat(edges(first, first)).isZero();
        assertThat(edges(first, second)).isZero();
        assertThat(edges(second, first)).isZero();

        // into another digester it is traced as any lot
        String elsewhere = digester(30);
        feed(elsewhere, first, 100, ago(1)).andExpect(status().isCreated());
        assertThat(edges(first, digestate(elsewhere, today()))).isEqualTo(1);
    }

    // ------------------------------------------------------------------ gas and electricity log

    @Test
    void gasLog_needsOneValue() throws Exception {
        String d = digester(30);
        log(d, uuid(), today(), null, null).andExpect(status().isBadRequest());
        log(d, uuid(), today(), -1, null).andExpect(status().isBadRequest());
        log(d, uuid(), today().plusDays(1), 1, null).andExpect(status().isBadRequest());
        send(OPERATOR, BIOGAS + "/digesters/" + d + "/logs",
                "{'id':'%s','loggedOn':'%s','gasM3':1,'gasUse':'selling'}".formatted(uuid(), today()))
                .andExpect(status().isBadRequest());

        log(d, uuid(), today(), null, 3).andExpect(status().isCreated());
        assertThat(total(d, "gasM3")).isNull();
        assertThat(total(d, "electricityKwh")).isEqualByComparingTo("3");

        // zero is a value, not unknown
        log(d, uuid(), today(), 0, null).andExpect(status().isCreated());
        assertThat(total(d, "gasM3")).isEqualByComparingTo("0");
    }

    @Test
    void log_repeatAndConflict_alsoAfterVoid() throws Exception {
        String d = digester(30);
        String id = uuid();
        String body = "{'id':'%s','loggedOn':'%s','gasM3':1.2345,'gasUse':'cooking','note':'n'}"
                .formatted(id, today());
        String url = BIOGAS + "/digesters/" + d + "/logs";
        send(OPERATOR, url, body).andExpect(status().isCreated());
        send(OPERATOR, url, body).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id));
        send(OPERATOR, url, body.replace("1.2345", "1.235")).andExpect(status().isCreated());
        send(OPERATOR, url, body.replace("1.2345", "1.236")).andExpect(status().isConflict());

        send(SUPERVISOR, BIOGAS + "/logs/" + id + "/void", "{'reason':' '}").andExpect(status().isBadRequest());
        voidLog(SUPERVISOR, id).andExpect(status().isOk());
        voidLog(SUPERVISOR, id).andExpect(status().isConflict());
        voidLog(SUPERVISOR, uuid()).andExpect(status().isForbidden());
        send(OPERATOR, url, body).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id));

        logs(d, today(), today()).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].gasM3").value(1.235))
                .andExpect(jsonPath("$[0].electricityKwh").value((Object) null))
                .andExpect(jsonPath("$[0].gasUse").value("cooking"))
                .andExpect(jsonPath("$[0].note").value("n"))
                .andExpect(jsonPath("$[0].voided").value(true));
    }

    @Test
    void logs_newestFirst_inclusive_andRangeLimits() throws Exception {
        String d = digester(30);
        log(d, ago(3), 1);
        log(d, ago(1), 2);
        log(d, ago(2), 3);
        log(d, ago(4), 4);

        String found = json(logs(d, ago(3), ago(1)).andExpect(status().isOk()));
        List<String> dates = JsonPath.read(found, "$[*].loggedOn");
        assertThat(dates).containsExactly(ago(1).toString(), ago(2).toString(), ago(3).toString());

        for (String path : new String[]{"logs", "summary"}) {
            String url = BIOGAS + "/digesters/" + d + "/" + path;
            read(url + "?from=2025-01-01&to=2026-01-01").andExpect(status().isOk()); // 366 days
            read(url + "?from=2025-01-01&to=2026-01-02").andExpect(status().isBadRequest());
            read(url + "?from=2025-01-02&to=2025-01-01").andExpect(status().isBadRequest());
            read(url + "?from=2025-01-01").andExpect(status().isBadRequest());
            read(url + "?to=2025-01-01").andExpect(status().isBadRequest());
        }
    }

    // ------------------------------------------------------------------ summary

    @Test
    void summary_math() throws Exception {
        String d = digester(30);
        feed(d, solid(500), 200, ago(2)).andExpect(status().isCreated());
        log(d, ago(1), 6);
        String four = log(d, today(), 4);
        digestate(d, today());
        String voided = digestate(d, today());
        send(SUPERVISOR, ROOT + "/manure/lots/" + voided + "/void", "{'reason':'x'}").andExpect(status().isOk());

        assertThat(total(d, "gasM3")).isEqualByComparingTo("10");
        assertThat(total(d, "gasPerFedKg")).isEqualByComparingTo("0.05");
        assertThat(total(d, "electricityKwh")).isNull();
        assertThat(total(d, "daysLogged")).isEqualByComparingTo("2");
        assertThat(total(d, "fedKg")).isEqualByComparingTo("200");
        assertThat(total(d, "fedL")).isNull();
        assertThat(total(d, "digestateL")).isEqualByComparingTo("500");
        assertThat(total(d, "digestateKg")).isNull();

        voidLog(SUPERVISOR, four).andExpect(status().isOk());
        assertThat(total(d, "gasM3")).isEqualByComparingTo("6");
        assertThat(total(d, "daysLogged")).isEqualByComparingTo("1");
    }

    @Test
    void summary_mixedUnits_noRatio() throws Exception {
        String d = digester(30);
        feed(d, solid(500), 200, ago(2)).andExpect(status().isCreated());
        log(d, today(), 10);
        feed(d, lot(P1, "liquid", 50, ago(3)), 20, ago(2)).andExpect(status().isCreated());

        assertThat(total(d, "gasPerFedKg")).isNull();
        assertThat(total(d, "fedL")).isEqualByComparingTo("20");
        assertThat(total(d, "fedKg")).isEqualByComparingTo("200");
    }

    @Test
    void summary_emptyAndRounding() throws Exception {
        String d = digester(30);
        assertThat(total(d, "gasM3")).isNull();
        assertThat(total(d, "gasPerFedKg")).isNull();
        assertThat(total(d, "daysLogged")).isEqualByComparingTo("0");

        log(d, today(), 2);
        assertThat(total(d, "gasPerFedKg")).isNull(); // nothing fed
        feed(d, solid(10), 3, today()).andExpect(status().isCreated());
        assertThat(total(d, "gasPerFedKg")).isEqualByComparingTo("0.6667");
    }

    // ------------------------------------------------------------------ retired, days, access

    @Test
    void retired_refusesLater_acceptsEarlier() throws Exception {
        String d = digester(30);
        String lot = solid(100);
        String early = uuid();
        String late = uuid();
        feed(d, early, lot, 1, ago(5)).andExpect(status().isCreated());
        feed(d, late, lot, 1, ago(1)).andExpect(status().isCreated());
        String out = uuid();
        digestate(d, out, ago(1), 5).andExpect(status().isCreated());
        String logged = log(d, ago(1), 1);

        retire(SUPERVISOR, d, ago(3)).andExpect(status().isOk());

        feed(d, lot, 1, ago(2)).andExpect(status().isConflict());
        digestate(d, uuid(), ago(2), 5).andExpect(status().isConflict());
        log(d, uuid(), ago(2), 1, null).andExpect(status().isConflict());

        feed(d, lot, 1, ago(3)).andExpect(status().isCreated());
        digestate(d, uuid(), ago(3), 5).andExpect(status().isCreated());
        log(d, uuid(), ago(3), 1, null).andExpect(status().isCreated());

        // repeats of records saved before the retirement still succeed
        feed(d, early, lot, 1, ago(5)).andExpect(status().isCreated());
        feed(d, late, lot, 1, ago(1)).andExpect(status().isCreated());
        digestate(d, out, ago(1), 5).andExpect(status().isCreated());
        log(d, logged, ago(1), 1, null).andExpect(status().isCreated());
        assertThat(onHand(lot)).isEqualByComparingTo("97");
    }

    @Test
    void farmDayDecidesToday() throws Exception {
        clock.pinned = Instant.parse("2026-03-01T23:30:00Z"); // already 2 March in Jakarta
        LocalDate farmDay = LocalDate.of(2026, 3, 2);
        String d = digester(30);
        String lot = lot(P1, "solid", 10, farmDay);

        feed(d, lot, 1, farmDay.plusDays(1)).andExpect(status().isBadRequest());
        digestate(d, uuid(), farmDay.plusDays(1), 5).andExpect(status().isBadRequest());
        log(d, uuid(), farmDay.plusDays(1), 1, null).andExpect(status().isBadRequest());
        retire(SUPERVISOR, d, farmDay.plusDays(1)).andExpect(status().isBadRequest());

        feed(d, lot, 1, farmDay).andExpect(status().isCreated());
        digestate(d, uuid(), farmDay, 5).andExpect(status().isCreated());
        log(d, uuid(), farmDay, 1, null).andExpect(status().isCreated());
        retire(SUPERVISOR, d, farmDay).andExpect(status().isOk());
    }

    @Test
    void otherFarmsDigester_denied() throws Exception {
        UUID other = biogas.create(UUID.fromString(BRAVO), UUID.fromString(SUPERVISOR),
                new DigesterRequest("BG-BRAVO", "Bravo", null, 30));
        String lot = solid(10);
        for (String d : new String[]{other.toString(), uuid()}) {
            feed(d, lot, 1, today()).andExpect(status().isForbidden());
            digestate(d, uuid(), today(), 5).andExpect(status().isForbidden());
            log(d, uuid(), today(), 1, null).andExpect(status().isForbidden());
            retire(SUPERVISOR, d, today()).andExpect(status().isForbidden());
            logs(d, today(), today()).andExpect(status().isForbidden());
            summary(d, today(), today()).andExpect(status().isForbidden());
        }
    }

    @Test
    void roles() throws Exception {
        String d = digester(30);
        String id = log(d, today(), 1);

        send(OPERATOR, BIOGAS + "/digesters", digesterBody("BG-OP", 30)).andExpect(status().isForbidden());
        retire(OPERATOR, d, today()).andExpect(status().isForbidden());
        voidLog(OPERATOR, id).andExpect(status().isForbidden());
    }

    /** A digester and a log, made without a request: a request would cache the membership row. */
    String[] rows() {
        UUID d = biogas.create(UUID.fromString(FARM), UUID.fromString(SUPERVISOR),
                new DigesterRequest("BG-" + uuid().substring(0, 8), "Dome", null, 30));
        UUID log = biogas.log(UUID.fromString(FARM), d, UUID.fromString(OPERATOR),
                new GasLogRequest(UUID.randomUUID(), today(), BigDecimal.ONE, null, null, null));
        return new String[]{d.toString(), log.toString()};
    }

    void writesDenied(String d, String log, String lot) throws Exception {
        send(SUPERVISOR, BIOGAS + "/digesters", digesterBody("BG-NO", 30)).andExpect(status().isForbidden());
        retire(SUPERVISOR, d, today()).andExpect(status().isForbidden());
        feed(d, lot, 1, today()).andExpect(status().isForbidden());
        digestate(d, uuid(), today(), 5).andExpect(status().isForbidden());
        log(d, uuid(), today(), 1, null).andExpect(status().isForbidden());
        voidLog(SUPERVISOR, log).andExpect(status().isForbidden());
    }

    @Test
    void withoutLivestockScope_writesDenied() throws Exception {
        String[] rows = rows();
        String lot = solid(10);
        jdbc.update("update farm_memberships set scopes = array['inventory'] where farm_id = ?::uuid"
                + " and user_id in (?::uuid, ?::uuid)", FARM, OPERATOR, SUPERVISOR);

        writesDenied(rows[0], rows[1], lot);
        read(BIOGAS + "/digesters").andExpect(status().isForbidden());
    }

    @Test
    void moduleDisabled_denied() throws Exception {
        String[] rows = rows();
        String lot = solid(10);
        jdbc.update("update org_module_configs set enabled = false where organization_id = ?::uuid"
                + " and module_key = 'livestock'", ORG);

        writesDenied(rows[0], rows[1], lot);
        read(BIOGAS + "/digesters").andExpect(status().isForbidden());
        logs(rows[0], today(), today()).andExpect(status().isForbidden());
        summary(rows[0], today(), today()).andExpect(status().isForbidden());
    }
}
