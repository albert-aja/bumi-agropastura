package com.bumi.agropastura.simulator;

import com.bumi.agropastura.iot.agg.AggregationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * End to end against the dev seed (supabase/seed/002_iot_dev_seed.sql): scenario -> SimulatorMain.run -> the real
 * /api/v1/ingest endpoint (MockMvc, full security filter chain) -> AggregationService.runOnce at scenario end.
 * Scenarios are cut to the days the assertions need to keep the run short. Each test rolls back.
 */
// a slow machine must not cut a catch-up short: one runOnce has to reach the scenario end
@SpringBootTest(properties = {"bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.aggregation.time-budget=PT30M"})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
@Tag("e2e")
class SimulatorE2ETest {

    static final ZoneId JKT = ZoneId.of("Asia/Jakarta");
    static final UUID ZONE = UUID.fromString("e0000000-0000-0000-0000-000000000001");      // Z-CORN-01
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID LINE = UUID.fromString("f3000000-0000-0000-0000-00000000000a");      // L-A

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AggregationService aggregation;
    @Autowired ObjectMapper json;

    /** IngestSink over MockMvc: same request body and status handling as HttpIngestSink. */
    final IngestSink sink = (serial, key, batch) -> {
        try {
            MockHttpServletResponse res = mvc.perform(post("/api/v1/ingest").contentType(MediaType.APPLICATION_JSON)
                    .header("X-Device-Serial", serial).header("X-Device-Key", key)
                    .content(HttpIngestSink.body(batch))).andReturn().getResponse();
            String body = res.getContentAsString(StandardCharsets.UTF_8);
            if (res.getStatus() != 200) throw new IngestException(res.getStatus(), body);
            return HttpIngestSink.parse(body);
        } catch (IngestException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    };

    @BeforeEach
    void cleanWatermark() {
        // the assertions count accepted/duplicate readings of the seed devices: committed SIM readings (e.g. left by a
        // smoke run against the scratch DB) would turn them into duplicates
        assertEquals(0, readingCount(),
                "scratch DB already holds readings of the SIM-* dev devices; rerun bash scripts/scratch-db.sh");
        // rolled back with the test: aggregate from the seed's attachment start regardless of earlier runs
        jdbc.update("update aggregation_state set last_received_at = null, last_hour_end = null where id = 1");
    }

    static ScenarioSpec days(ScenarioSpec s, int days) {
        return new ScenarioSpec(s.name(), s.seed(), s.start(), days, s.timezone(), s.devices(), s.events());
    }

    static Instant end(ScenarioSpec s) {
        return s.start().plusDays(s.days()).atStartOfDay(ZoneId.of(s.timezone())).toInstant();
    }

    static Instant local(String isoLocal) {
        return LocalDateTime.parse(isoLocal).atZone(JKT).toInstant();
    }

    Map<String, Object> feature(UUID subject, String channel, String periodType, Instant start) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select * from telemetry_features where subject_id = ? and channel = ? and period_type = ?
                and period_start = ? and is_current""", subject, channel, periodType, Timestamp.from(start));
        assertEquals(1, rows.size(), channel + " " + periodType + " " + start);
        return rows.get(0);
    }

    static double d(Object numeric) {
        return ((BigDecimal) numeric).doubleValue();
    }

    @Test
    void e2e_cloggedLine_showsInHourlyFeatures() {
        ScenarioSpec spec = days(ScenarioLoader.load("sim/scenarios/clogged_line.yaml"), 4);
        SimulatorMain.Summary sum = SimulatorMain.run(spec, sink, SimulatorMain.Mode.FAST);
        assertEquals(0, sum.rejected());
        assertTrue(sum.accepted() > 0);

        aggregation.runOnce(end(spec));

        // 06:00-07:00 local is fully inside the morning schedule; clog 03-03..03-05 with magnitude 0.4
        double m = 0.4;
        Map<String, Object> clogged = feature(LINE, "flow_l_min", "hour", local("2026-03-03T06:00"));
        Map<String, Object> normal = feature(LINE, "flow_l_min", "hour", local("2026-03-02T06:00"));
        assertEquals("measured", clogged.get("quality"));
        assertEquals(100 * (1 - m), d(clogged.get("mean_value")), 100 * (1 - m) * 0.03);
        assertEquals(100, d(normal.get("mean_value")), 3);
        double pClog = d(feature(LINE, "pressure_kpa", "hour", local("2026-03-03T06:00")).get("mean_value"));
        double pNormal = d(feature(LINE, "pressure_kpa", "hour", local("2026-03-02T06:00")).get("mean_value"));
        assertTrue(pClog > pNormal, pClog + " vs " + pNormal);
        // still inside the clog window on 03-04
        assertEquals(100 * (1 - m),
                d(feature(LINE, "flow_l_min", "hour", local("2026-03-04T06:00")).get("mean_value")), 100 * (1 - m) * 0.03);
    }

    @Autowired com.bumi.agropastura.service.InputService inputs;
    @Autowired com.bumi.agropastura.service.HydraulicsLineService hydraulics;
    @Autowired com.bumi.agropastura.platform.LineAttributeService lineAttributes;
    @Autowired com.bumi.agropastura.mapper.ZoneMapper zones;

    /** Logs the scenario's morning irrigation of the day and runs hydraulics.line. @return codes of the line's live alerts */
    private List<String> lineAlertsAfter(LocalDate day) {
        inputs.saveEvent(zones.selectById(ZONE), new com.bumi.agropastura.dto.ApiDtos.IrrigationEventRequest(ZONE, LINE, null,
                day, new BigDecimal("60"), null, "manual", "measured", day.atTime(6, 0).atZone(JKT).toOffsetDateTime()), null);
        hydraulics.run("hydraulics.line", FARM, LINE, day, "e2e-" + UUID.randomUUID(), null);
        return jdbc.queryForList("select a.code from anomaly_alerts a join calculation_runs r on r.id = a.opened_by_run_id "
                + "where r.module = 'hydraulics.line' and r.subject_id = ? and a.status = 'OPEN'", String.class, LINE);
    }

    private void simulate(String scenario) {
        lineAttributes.add(FARM, new com.bumi.agropastura.dto.ApiDtos.LineAttributeRequest(LINE, LocalDate.of(2026, 3, 1),
                "drip", null, null, null, new BigDecimal("250")), null);
        ScenarioSpec spec = days(ScenarioLoader.load("sim/scenarios/" + scenario + ".yaml"), 4);
        SimulatorMain.run(spec, sink, SimulatorMain.Mode.FAST);
    }

    @Test
    void e2e_cloggedLine_raisesTheClogAlert_onlyOnTheCloggedDay() {
        simulate("clogged_line");
        assertEquals(List.of(), lineAlertsAfter(LocalDate.of(2026, 3, 2)));
        assertEquals(List.of("CLOGGED_LINE"), lineAlertsAfter(LocalDate.of(2026, 3, 3)));
    }

    @Test
    void e2e_pipeBurst_raisesTheBurstAlert_onlyOnTheBurstDay() {
        simulate("pipe_burst");
        assertEquals(List.of(), lineAlertsAfter(LocalDate.of(2026, 3, 3)));
        assertEquals(List.of("PIPE_BURST_LEAK"), lineAlertsAfter(LocalDate.of(2026, 3, 4)));
    }

    @Test
    void e2e_sensorSilent_dailyFeatureMissing() {
        ScenarioSpec spec = days(ScenarioLoader.load("sim/scenarios/sensor_silent.yaml"), 5);
        assertEquals(0, SimulatorMain.run(spec, sink, SimulatorMain.Mode.FAST).rejected());

        aggregation.runOnce(end(spec));

        // probe silent 03-03 08:00 .. 03-04 20:00 local: 03-04 has 4 of 24 hours
        Map<String, Object> silent = feature(ZONE, "soil_moisture_mm", "day", local("2026-03-04T00:00"));
        assertEquals("missing", silent.get("quality"));
        assertNull(silent.get("mean_value"));
        assertTrue(d(silent.get("completeness")) < 0.8);
        Map<String, Object> hour = feature(ZONE, "soil_moisture_mm", "hour", local("2026-03-04T10:00"));
        assertEquals("missing", hour.get("quality"));
        assertEquals(0, hour.get("sample_count"));
        Map<String, Object> ok = feature(ZONE, "soil_moisture_mm", "day", local("2026-03-02T00:00"));
        assertEquals("measured", ok.get("quality"));
        assertNotNull(ok.get("mean_value"));
        assertEquals("measured", feature(ZONE, "soil_moisture_mm", "day", local("2026-03-05T00:00")).get("quality"));
    }

    @Test
    void e2e_lateData_createsRevisionAfterFirstPass() {
        ScenarioSpec spec = days(ScenarioLoader.load("sim/scenarios/late_data.yaml"), 3);
        List<SimReading> all = Simulation.run(spec);
        List<SimReading> onTime = all.stream().filter(r -> r.deliverAt().equals(r.ts())).toList();
        List<SimReading> late = all.stream().filter(r -> !r.deliverAt().equals(r.ts())).toList();
        assertFalse(late.isEmpty());

        assertEquals(0, SimulatorMain.run(spec, onTime, sink, SimulatorMain.Mode.FAST).rejected());
        aggregation.runOnce(end(spec));
        Instant hour = local("2026-03-03T10:00");
        Instant day = local("2026-03-03T00:00");
        Map<String, Object> h1 = feature(ZONE, "temp_c", "hour", hour);
        assertEquals("missing", h1.get("quality"));
        assertEquals(1, h1.get("revision"));
        assertEquals("missing", feature(ZONE, "temp_c", "day", day).get("quality"));

        SimulatorMain.Summary lateSum = SimulatorMain.run(spec, late, sink, SimulatorMain.Mode.FAST);
        assertEquals(late.size(), lateSum.accepted());
        aggregation.runOnce(end(spec));

        Map<String, Object> h2 = feature(ZONE, "temp_c", "hour", hour);
        assertEquals("measured", h2.get("quality"));
        assertEquals(2, h2.get("revision"));
        Map<String, Object> d2 = feature(ZONE, "temp_c", "day", day);
        assertEquals("measured", d2.get("quality"));
        assertEquals(2, d2.get("revision"));
        // revision 1 kept, no longer current
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from telemetry_features where subject_id = ? and channel = 'temp_c' and period_type = 'hour'
                and period_start = ? and revision = 1 and not is_current""", Integer.class, ZONE, Timestamp.from(hour)));
        // a day untouched by the late window keeps revision 1
        assertEquals(1, feature(ZONE, "temp_c", "day", local("2026-03-02T00:00")).get("revision"));
    }

    @Test
    void e2e_duplicateResend_doesNotChangeFeatures() {
        ScenarioSpec spec = days(ScenarioLoader.load("sim/scenarios/normal_week.yaml"), 2);
        SimulatorMain.Summary first = SimulatorMain.run(spec, sink, SimulatorMain.Mode.FAST);
        assertEquals(0, first.rejected());
        aggregation.runOnce(end(spec));
        String snapshot = """
                select subject_id, channel, period_type, period_start, revision, quality, mean_value, sum_value,
                       min_value, max_value, sample_count from telemetry_features
                where subject_id in (?, ?) order by subject_id, channel, period_type, period_start, revision""";
        List<Map<String, Object>> before = jdbc.queryForList(snapshot, ZONE, LINE);
        assertFalse(before.isEmpty());
        long readings = readingCount();

        SimulatorMain.Summary resend = SimulatorMain.run(spec, sink, SimulatorMain.Mode.FAST);
        assertEquals(first.accepted(), resend.duplicates());
        assertEquals(0, resend.accepted());
        assertEquals(readings, readingCount());
        aggregation.runOnce(end(spec));

        assertEquals(before, jdbc.queryForList(snapshot, ZONE, LINE));
    }

    @Test
    void csvReplay_matchesExpectedRows() throws Exception {
        ScenarioSpec spec = ScenarioLoader.load("sim/scenarios/normal_week.yaml");
        List<SimReading> rows = CsvReplay.read(Path.of(getClass().getResource("/sim/replay_sample.csv").toURI()));
        assertEquals(10, rows.size());

        SimulatorMain.Summary sum = SimulatorMain.run(spec, rows, sink, SimulatorMain.Mode.FAST);

        assertEquals(10, sum.accepted());
        assertEquals(1, sum.rejected());   // the empty value: stored as missing and reported
        assertEquals(10, readingCount());
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from telemetry_readings r join devices d on d.id = r.device_id
                where d.serial = 'SIM-SP-CORN-01' and r.quality = 'missing' and r.value is null
                and r.reject_reason = 'null_value'""", Integer.class));
    }

    @Test
    void simulatorUsesOnlyTheIngestPath() throws IOException {
        ScenarioSpec good = days(ScenarioLoader.load("sim/scenarios/normal_week.yaml"), 1);
        ScenarioSpec wrongKey = new ScenarioSpec(good.name(), good.seed(), good.start(), good.days(), good.timezone(),
                good.devices().stream().map(d -> new ScenarioSpec.DeviceSpec(d.serial(), "bk_wrong", d.type(), d.params()))
                        .toList(), good.events());

        IngestException e = assertThrows(IngestException.class,
                () -> SimulatorMain.run(wrongKey, sink, SimulatorMain.Mode.FAST));
        assertEquals(401, e.status());
        assertEquals(0, readingCount());

        // the simulator package never touches the database or the Spring context directly
        try (Stream<Path> files = Files.walk(Path.of("src/main/java/com/bumi/agropastura/simulator"))) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                String src = Files.readString(f);
                for (String banned : List.of("org.springframework", "com.bumi.agropastura.mapper",
                        "com.bumi.agropastura.entity", "com.bumi.agropastura.iot", "java.sql", "javax.sql")) {
                    assertFalse(src.contains("import " + banned), f + " imports " + banned);
                }
            }
        }
    }

    long readingCount() {
        return jdbc.queryForObject("""
                select count(*) from telemetry_readings r join devices d on d.id = r.device_id
                where d.serial in ('SIM-WS-01', 'SIM-SP-CORN-01', 'SIM-FM-LA-01')""", Long.class);
    }
}
