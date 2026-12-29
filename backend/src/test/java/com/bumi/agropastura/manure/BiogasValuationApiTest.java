package com.bumi.agropastura.manure;

import com.bumi.agropastura.iot.agg.AggregationService;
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
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Dated energy rates and valuation, the low-gas alert, the gas meter and spreading credits. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false",
        "bumi.jobs.enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
@Import(ManureApiTest.ClockOverride.class)
class BiogasValuationApiTest {

    static final String ORG = ManureApiTest.ORG;
    static final String FARM = ManureApiTest.FARM;
    static final String MANAGER = ManureApiTest.MANAGER;
    static final String SUPERVISOR = ManureApiTest.SUPERVISOR;
    static final String OPERATOR = ManureApiTest.OPERATOR;
    static final String ROOT = "/api/v1/farms/" + FARM;
    static final String BIOGAS = ROOT + "/biogas";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        ManureApiTest.db(r);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ManureApiTest.MutableClock clock;
    @Autowired BiogasDropAlerts alerts;
    @Autowired AggregationService aggregation;

    @BeforeEach
    void setUp() {
        clock.pinned = null;
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key in ('livestock', 'inventory', 'water_iot')", ORG);
        jdbc.update("update farms set timezone = 'Asia/Jakarta' where id = ?::uuid", FARM);
    }

    static LocalDate ago(int days) {
        return ManureApiTest.today().minusDays(days);
    }

    static String uuid() {
        return UUID.randomUUID().toString();
    }

    ResultActions send(String user, String url, String body) throws Exception {
        return mvc.perform(post(url).with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_JSON).content(body.replace('\'', '"')));
    }

    ResultActions read(String user, String url) throws Exception {
        return mvc.perform(get(url).with(jwt().jwt(j -> j.subject(user))));
    }

    static <T> T value(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }

    /** Seed rates are removed so each test starts unpriced; the table refuses deletes, so the trigger is off. */
    void clearRates() {
        jdbc.execute("alter table biogas_energy_rates disable trigger trg_biogas_energy_rates_append_only");
        jdbc.update("delete from biogas_energy_rates where organization_id = ?::uuid", ORG);
        jdbc.execute("alter table biogas_energy_rates enable trigger trg_biogas_energy_rates_append_only");
        jdbc.update("update biogas_logs set voided_at = now(), voided_by = recorded_by, void_reason = 'test'"
                + " where farm_id = ?::uuid and voided_at is null", FARM);
    }

    String digester() throws Exception {
        return value(send(SUPERVISOR, BIOGAS + "/digesters",
                "{'code':'BG-%s','name':'Dome','retentionDays':30}".formatted(uuid().substring(0, 8)))
                .andExpect(status().isCreated()), "$.id");
    }

    void log(String digester, int daysAgo, Object gas, Object kwh, String use) throws Exception {
        send(OPERATOR, BIOGAS + "/digesters/" + digester + "/logs",
                "{'id':'%s','loggedOn':'%s','gasM3':%s,'electricityKwh':%s,'gasUse':%s}".formatted(uuid(),
                        ago(daysAgo), gas, kwh, use == null ? "null" : "'" + use + "'"))
                .andExpect(status().isCreated());
    }

    ResultActions rate(String user, int daysAgo, int idrPerM3) throws Exception {
        return send(user, BIOGAS + "/rates", ("{'effectiveFrom':'%s','idrPerM3':%d,'kwhPerM3':2,'idrPerKwh':1500,"
                + "'organizationWide':false}").formatted(ago(daysAgo), idrPerM3));
    }

    ResultActions valuation(int daysAgo) throws Exception {
        return read(SUPERVISOR, BIOGAS + "/valuation?from=" + ago(daysAgo) + "&to=" + ago(0))
                .andExpect(status().isOk());
    }

    @Test
    void eachDayKeepsTheRateInForceOnIt() throws Exception {
        clearRates();
        String d = digester();
        log(d, 5, 10, "null", "cooking");
        log(d, 0, 10, "null", "cooking");

        // no rate yet: unpriced, never zero
        ResultActions none = valuation(7);
        assertThat(BiogasValuationApiTest.<Object>value(none, "$.totalValueIdr")).isNull();
        assertThat(BiogasValuationApiTest.<Integer>value(none, "$.unpricedDays")).isEqualTo(2);

        rate(MANAGER, 30, 5000).andExpect(status().isCreated());       // the first rate may start in the past
        rate(MANAGER, 2, 9000).andExpect(status().isConflict());        // a later one may not rewrite past days
        rate(MANAGER, 0, 9000).andExpect(status().isCreated());
        rate(SUPERVISOR, 0, 9000).andExpect(status().isForbidden());

        ResultActions priced = valuation(7);
        assertThat(BiogasValuationApiTest.<List<Integer>>value(priced, "$.days[*].valueIdr"))
                .containsExactly(50000, 90000);
        assertThat(BiogasValuationApiTest.<Integer>value(priced, "$.totalValueIdr")).isEqualTo(140000);
        read(OPERATOR, BIOGAS + "/rates").andExpect(status().isForbidden());
    }

    @Test
    void generatorElectricityIsNotCountedTwiceAndFlaredGasIsWorthNothing() throws Exception {
        clearRates();
        rate(MANAGER, 30, 5000).andExpect(status().isCreated());
        String d = digester();
        log(d, 2, 10, 12, "generator");
        log(d, 1, 10, "null", "flared");
        ResultActions v = valuation(7);
        assertThat(BiogasValuationApiTest.<List<Integer>>value(v, "$.days[*].valueIdr")).containsExactly(18000, 0);
    }

    String alertStatus(String digester) {
        return jdbc.queryForList("select status from anomaly_alerts where dedup_key = ? order by created_at desc"
                        + " limit 1", String.class, FARM + ":" + BiogasDropAlerts.CODE + ":" + digester)
                .stream().findFirst().orElse(null);
    }

    @Test
    void unloggedDaysNeitherRaiseNorResolveTheLowGasAlert() throws Exception {
        String d = digester();
        for (int day = 4; day <= 14; day++) log(d, day, 10, "null", "cooking");
        // the recent three days are unlogged: not a drop to zero
        alerts.check(UUID.fromString(FARM), UUID.fromString(d));
        assertThat(alertStatus(d)).isNull();

        log(d, 3, 4, "null", "cooking");
        log(d, 2, 4, "null", "cooking");
        assertThat(alertStatus(d)).isEqualTo("OPEN");
        alerts.check(UUID.fromString(FARM), UUID.fromString(d));
        assertThat(jdbc.queryForObject("select count(*) from anomaly_alerts where dedup_key like ?", Integer.class,
                "%" + d)).isEqualTo(1);
        ResultActions list = read(OPERATOR, BIOGAS + "/digesters");
        assertThat(BiogasValuationApiTest.<List<String>>value(list,
                "$[?(@.id=='" + d + "')].outputDrop.status")).containsExactly("OPEN");

        // days later nothing new is logged: the alert stays
        clock.pinned = java.time.Instant.now().plus(java.time.Duration.ofDays(4));
        alerts.check(UUID.fromString(FARM), UUID.fromString(d));
        assertThat(alertStatus(d)).isEqualTo("OPEN");
        clock.pinned = null;

        for (int day = 0; day <= 1; day++) log(d, day, 10, "null", "cooking");
        clock.pinned = java.time.Instant.now().plus(java.time.Duration.ofDays(1));
        log10(d);
        alerts.check(UUID.fromString(FARM), UUID.fromString(d));
        assertThat(alertStatus(d)).isEqualTo("RESOLVED");
    }

    /** Yesterday's and today's readings, entered directly because the pinned clock is a day ahead. */
    private void log10(String digester) {
        jdbc.update("update biogas_logs set voided_at = now(), voided_by = recorded_by, void_reason = 'test'"
                + " where digester_id = ?::uuid and logged_on >= ?", digester, ago(3));
        for (int day = 0; day <= 2; day++) {
            jdbc.update("insert into biogas_logs (id, farm_id, digester_id, logged_on, gas_m3, recorded_by)"
                    + " values (gen_random_uuid(), ?::uuid, ?::uuid, ?, 10, ?::uuid)", FARM, digester, ago(day),
                    OPERATOR);
        }
    }

    @Test
    void gasMeterDaysCountOnlyWhenNothingWasTypedAndTheDayIsComplete() throws Exception {
        clearRates();
        // otherwise the pass replays all seeded history
        jdbc.update("update aggregation_state set last_received_at = now(),"
                + " last_hour_end = date_trunc('hour', now()) - interval '1 hour' where id = 1");
        rate(MANAGER, 30, 1000).andExpect(status().isCreated());
        String d = digester();
        ResultActions device = send(MANAGER, ROOT + "/devices",
                "{'serial':'GAS-%s','name':'Gas meter','deviceTypeCode':'BIOGAS_METER','simulated':true}"
                        .formatted(uuid().substring(0, 8))).andExpect(status().isCreated());
        String deviceId = value(device, "$.device.id");
        send(MANAGER, ROOT + "/devices/" + deviceId + "/attachments",
                "{'targetType':'biogas_digester','targetId':'%s','from':'%sT00:00:00+07:00'}"
                        .formatted(d, ago(10))).andExpect(status().isCreated());
        // 96 quarter hours of 0.05 m3 = a full day; 10 readings = a broken day
        meter(deviceId, 3, 96);
        meter(deviceId, 2, 10);
        aggregation.runOnce();

        ResultActions v = valuation(7);
        assertThat(BiogasValuationApiTest.<List<String>>value(v, "$.days[*].date")).containsExactly(ago(3).toString());
        assertThat(BiogasValuationApiTest.<List<String>>value(v, "$.days[*].source")).containsExactly("meter");
        assertThat(new BigDecimal(BiogasValuationApiTest.<Object>value(v, "$.gasM3").toString()))
                .isEqualByComparingTo("4.8");

        log(d, 3, 6, "null", "cooking");   // a typed entry replaces the meter for that day
        assertThat(new BigDecimal(BiogasValuationApiTest.<Object>value(valuation(7), "$.gasM3").toString()))
                .isEqualByComparingTo("6");
    }

    private void meter(String deviceId, int daysAgo, int readings) {
        jdbc.update("insert into telemetry_readings (farm_id, device_id, channel, ts, value, raw_value, unit, source,"
                        + " quality) select ?::uuid, ?::uuid, 'gas_m3',"
                        + " (?::date::timestamp at time zone 'Asia/Jakarta') + make_interval(mins => 15 * g), 0.05, 0.05,"
                        + " 'm³', 'simulated', 'measured' from generate_series(0, ? - 1) g",
                FARM, deviceId, ago(daysAgo), readings);
    }

    @Test
    void spreadingCreditsTheBlockOnceWithoutTouchingBatchCost() throws Exception {
        String block = jdbc.queryForObject("select id::text from blocks where farm_id = ?::uuid limit 1",
                String.class, FARM);
        String lot = uuid();
        send(OPERATOR, ROOT + "/manure/lots", ("{'id':'%s','penId':'%s','collectedOn':'%s','form':'solid',"
                + "'quantity':500,'basis':'measured','nPct':1.5,'pPct':0.8,'kPct':1}")
                .formatted(lot, ManureApiTest.P1, ago(1))).andExpect(status().isCreated());
        String costs = jdbc.queryForObject("select coalesce(string_agg(id::text || ':' || coalesce(unit_cost::text, '-'),"
                + " ',' order by id), '') from fertilizer_batches", String.class);
        String transfer = uuid();
        String body = "{'id':'%s','blockId':'%s','quantity':200,'spreadOn':'%s','pkUnit':'oxide'}"
                .formatted(transfer, block, ago(0));

        send(OPERATOR, ROOT + "/manure/lots/" + lot + "/spread", body).andExpect(status().isForbidden());
        send(SUPERVISOR, ROOT + "/manure/lots/" + lot + "/spread", body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.estimatedNKg").value(3.0))
                .andExpect(jsonPath("$.onHand").value(300.0));
        send(SUPERVISOR, ROOT + "/manure/lots/" + lot + "/spread", body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.onHand").value(300.0));

        assertThat(jdbc.queryForObject("select count(*) from fertilizer_nutrient_credits where manure_lot_id = ?::uuid"
                + " and batch_id is null", Integer.class, lot)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select coalesce(string_agg(id::text || ':' || coalesce(unit_cost::text, '-'),"
                + " ',' order by id), '') from fertilizer_batches", String.class)).isEqualTo(costs);
        read(SUPERVISOR, ROOT + "/fertilizer/nutrient-credits?blockId=" + block).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.manureLotId=='" + lot + "')].estimatedNKg").value(3.0));
    }

    @Test
    void manureWithoutAnalysisCannotBeCredited() throws Exception {
        String block = jdbc.queryForObject("select id::text from blocks where farm_id = ?::uuid limit 1",
                String.class, FARM);
        String lot = uuid();
        send(OPERATOR, ROOT + "/manure/lots", ("{'id':'%s','penId':'%s','collectedOn':'%s','form':'solid',"
                + "'quantity':50,'basis':'measured'}").formatted(lot, ManureApiTest.P1, ago(1)))
                .andExpect(status().isCreated());
        send(SUPERVISOR, ROOT + "/manure/lots/" + lot + "/spread",
                "{'id':'%s','blockId':'%s','quantity':10,'spreadOn':'%s'}".formatted(uuid(), block, ago(0)))
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select sum(quantity) from manure_movements where lot_id = ?::uuid",
                BigDecimal.class, lot)).isEqualByComparingTo("50");
    }
}
