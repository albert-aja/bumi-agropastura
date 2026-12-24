package com.bumi.agropastura.iot;

import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import com.bumi.agropastura.service.TelemetryAnalyticsService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class DeviceHealthApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired OrganizationMapper orgs;
    @Autowired FarmMapper farms;
    @Autowired OrganizationMembershipMapper orgMembers;
    @Autowired FarmMembershipMapper farmMembers;
    @Autowired TelemetryAnalyticsService telemetry;
    @Autowired DeviceMapper deviceMapper;
    @Autowired DeviceAttachmentMapper attachmentMapper;
    @Autowired ObjectMapper json;

    Organization org; Farm farm, farm2;
    final UUID operator = UUID.randomUUID(), stranger = UUID.randomUUID();
    /** Hour-aligned, two hours back: every reading offset below stays in the past and inside one hour bucket. */
    final Instant hour = Instant.now().truncatedTo(ChronoUnit.HOURS).minus(2, ChronoUnit.HOURS);
    int seq;

    @BeforeEach
    void fixtures() {
        for (UUID u : List.of(operator, stranger)) jdbc.update("insert into auth.users(id) values (?)", u);
        org = new Organization(); org.setName("T"); orgs.insert(org);
        farm = farm("F"); farm2 = farm("F2");
        OrganizationMembership om = new OrganizationMembership();
        om.setOrganizationId(org.getId()); om.setUserId(operator); om.setRole("field_operator"); orgMembers.insert(om);
        FarmMembership fm = new FarmMembership();
        fm.setFarmId(farm.getId()); fm.setUserId(operator); fm.setRole("field_operator"); farmMembers.insert(fm);
    }

    private Farm farm(String code) {
        Farm f = new Farm(); f.setOrganizationId(org.getId()); f.setCode(code); f.setName(code); farms.insert(f); return f;
    }

    private static RequestPostProcessor as(UUID user) {
        return jwt().jwt(j -> j.subject(user.toString()));
    }

    private UUID device(Farm f, String serial, String status) {
        return device(f, serial, status, "SOIL_PROBE");
    }

    private UUID device(Farm f, String serial, String status, String type) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into devices (id, farm_id, device_type_version_id, serial, name, status, is_simulated, key_hash)
                select ?, ?, v.id, ?, ?, ?, false, ? from device_type_versions v join device_types t on t.id = v.device_type_id
                where t.code = ? order by v.version desc limit 1""",
                id, f.getId(), serial, serial, status, UUID.randomUUID().toString(), type);
        return id;
    }

    private void battery(Farm f, UUID dev, Instant at, Double volts, String quality) {
        jdbc.update("""
                insert into telemetry_readings (farm_id, device_id, channel, ts, seq, value, unit, source, quality, reject_reason, received_at)
                values (?, ?, 'battery_v', ?, ?, ?, 'V', 'simulated', ?, ?, ?)""",
                f.getId(), dev, Timestamp.from(at), ++seq, volts, quality,
                "measured".equals(quality) ? null : "out_of_range", Timestamp.from(at));
    }

    /** One stored telemetry.health result (with its run), created {@code createdAgoS} seconds ago. */
    private void result(Farm f, UUID dev, int periodDaysAgo, int createdAgoS, String acceptance,
                        String outputs, String flags) {
        UUID run = UUID.randomUUID();
        LocalDate date = LocalDate.now().minusDays(periodDaysAgo);
        jdbc.update("""
                insert into calculation_runs (id, farm_id, subject_type, subject_id, calc_date, module, module_version,
                                              calc_config_version_id, idempotency_key, status)
                select ?, ?, 'device', ?, ?, 'telemetry.health', module_version, id, ?, ?
                from calc_config_versions where module = 'telemetry.health' order by version desc limit 1""",
                run, f.getId(), dev, java.sql.Date.valueOf(date), run.toString(),
                "accepted".equals(acceptance) ? "completed" : "incomplete");
        Instant start = date.atStartOfDay(ZoneId.of("UTC")).toInstant();
        jdbc.update("""
                insert into calculation_results (run_id, farm_id, module_key, subject_type, subject_id, period_start,
                        period_end, acceptance_status, outputs, flags, created_at)
                values (?, ?, 'telemetry.health', 'device', ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?)""",
                run, f.getId(), dev, Timestamp.from(start), Timestamp.from(start.plus(1, ChronoUnit.DAYS)), acceptance,
                outputs, flags, Timestamp.from(Instant.now().minusSeconds(createdAgoS)));
    }

    private org.springframework.test.web.servlet.ResultActions health(UUID user, Farm f) throws Exception {
        return mvc.perform(get("/api/v1/farms/{f}/devices/health", f.getId()).with(as(user)));
    }

    @Test
    void picksTheLatestResultByPeriodThenCreation_whateverItsAcceptance() throws Exception {
        UUID dev = device(farm, "H-1", "active");
        // yesterday's result, created most recently (a closed-day job), must lose against today's
        result(farm, dev, 1, 0, "accepted", "{\"stale\":false,\"batteryRunwayDays\":99}", "{\"alertCodes\":[]}");
        result(farm, dev, 0, 600, "accepted", "{\"stale\":false,\"batteryRunwayDays\":50}", "{\"alertCodes\":[]}");
        String evaluatedAt = ago(5);
        result(farm, dev, 0, 60, "incomplete",
                "{\"batteryRunwayDays\":3.5,\"batterySlopeVPerDay\":-0.02,\"evaluatedAt\":\"" + evaluatedAt + "\"}",
                "{\"alertCodes\":[\"TELEMETRY_STALE\",\"BATTERY_SERVICE_DUE\"]}");

        health(operator, farm).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(dev.toString()))
                .andExpect(jsonPath("$[0].serial").value("H-1"))
                .andExpect(jsonPath("$[0].typeCode").value("SOIL_PROBE"))
                .andExpect(jsonPath("$[0].simulated").value(false))
                .andExpect(jsonPath("$[0].stale").value(true))
                .andExpect(jsonPath("$[0].batteryRunwayDays").value(3.5))
                .andExpect(jsonPath("$[0].batterySlopeVPerDay").value(-0.02))
                .andExpect(jsonPath("$[0].evaluatedAt").value(startsWith(evaluatedAt.substring(0, 16))))
                .andExpect(jsonPath("$[0].batteryCurrent").value(true))
                .andExpect(jsonPath("$[0].alertCodes", contains("TELEMETRY_STALE", "BATTERY_SERVICE_DUE")))
                .andExpect(jsonPath("$[0].batteryServiceDue").value(true));
    }

    @Test
    void deviceWithoutResultOrReadings_hasNullsAndAnEmptySeries() throws Exception {
        device(farm, "H-2", "active");
        health(operator, farm).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].stale").value(true))          // never seen
                .andExpect(jsonPath("$[0].batteryCurrent").value(false))
                .andExpect(jsonPath("$[0].batteryRunwayDays").value(nullValue()))
                .andExpect(jsonPath("$[0].batterySlopeVPerDay").value(nullValue()))
                .andExpect(jsonPath("$[0].evaluatedAt").value(nullValue()))
                .andExpect(jsonPath("$[0].alertCodes").value(nullValue()))
                .andExpect(jsonPath("$[0].batteryServiceDue").value(false))
                .andExpect(jsonPath("$[0].lastBatteryV").value(nullValue()))
                .andExpect(jsonPath("$[0].batterySeries", hasSize(0)));
    }

    @Test
    void seriesIsHourlyAveragesOfMeasuredReadingsOfTheLast7Days() throws Exception {
        UUID dev = device(farm, "H-3", "active");
        battery(farm, dev, hour.minus(8, ChronoUnit.DAYS), 9.0, "measured");   // too old
        battery(farm, dev, hour.minus(1, ChronoUnit.HOURS), 3.9, "measured");
        battery(farm, dev, hour.plusSeconds(60), 3.6, "measured");
        battery(farm, dev, hour.plusSeconds(120), 3.8, "measured");
        battery(farm, dev, hour.plusSeconds(240), null, "missing");

        health(operator, farm).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].batterySeries", hasSize(2)))
                .andExpect(jsonPath("$[0].batterySeries[0].volts").value(closeTo(3.9, 1e-9), Double.class))
                .andExpect(jsonPath("$[0].batterySeries[1].volts").value(closeTo(3.7, 1e-9), Double.class))
                .andExpect(jsonPath("$[0].batterySeries[1].at").value(startsWith(hour.toString().substring(0, 16))));
    }

    @Test
    void retiredDevicesAreExcluded_andOtherFarmsNeverAppear() throws Exception {
        UUID mine = device(farm, "H-4", "active");
        device(farm, "H-RETIRED", "retired");
        UUID other = device(farm2, "H-OTHER", "active");
        battery(farm2, other, hour, 3.1, "measured");
        result(farm2, other, 0, 0, "accepted", "{\"stale\":true}", "{\"alertCodes\":[\"TELEMETRY_STALE\"]}");
        // a result row carrying another farm's id must not leak in even when it points at my device
        // (readings cannot do that: telemetry_readings has a composite (device_id, farm_id) foreign key)
        result(farm2, mine, 0, 0, "accepted", "{\"stale\":true}", "{\"alertCodes\":[\"BATTERY_SERVICE_DUE\"]}");

        health(operator, farm).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].serial", contains("H-4")))
                .andExpect(jsonPath("$[0].evaluatedAt").value(nullValue()))
                .andExpect(jsonPath("$[0].batteryServiceDue").value(false))
                .andExpect(jsonPath("$[0].lastBatteryV").value(nullValue()))
                .andExpect(jsonPath("$[0].lastSeenAt").value(nullValue()))
                .andExpect(jsonPath("$[0].batterySeries", hasSize(0)));
    }

    @Test
    void strangerAndOtherFarmAreDenied() throws Exception {
        health(stranger, farm).andExpect(status().isForbidden());
        health(operator, farm2).andExpect(status().isForbidden());
    }

    private static String ago(int minutes) {
        return Instant.now().minus(minutes, ChronoUnit.MINUTES).toString();
    }

    private void heardMinutesAgo(UUID dev, int minutes) {
        battery(farm, dev, Instant.now().minus(minutes, ChronoUnit.MINUTES), 3.8, "measured");
    }

    @Test
    void staleIsComputedNowFromLastSeen_neverFromTheStoredResult() throws Exception {
        UUID silent = device(farm, "S-1", "active");
        heardMinutesAgo(silent, 3 * 24 * 60);
        result(farm, silent, 0, 0, "accepted", "{\"stale\":false}", "{\"alertCodes\":[]}");
        UUID recovered = device(farm, "S-2", "active");
        heardMinutesAgo(recovered, 1);
        result(farm, recovered, 0, 0, "accepted", "{\"stale\":true}", "{\"alertCodes\":[\"TELEMETRY_STALE\"]}");

        health(operator, farm).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.serial=='S-1')].stale", contains(true)))
                .andExpect(jsonPath("$[?(@.serial=='S-2')].stale", contains(false)));
    }

    @Test
    void staleUsesTheDeviceTypesOwnLimit() throws Exception {
        heardMinutesAgo(device(farm, "L-SOIL", "active", "SOIL_PROBE"), 45);     // limit 60
        heardMinutesAgo(device(farm, "L-FLOW", "active", "FLOW_METER"), 45);     // limit 15

        health(operator, farm).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.serial=='L-SOIL')].stale", contains(false)))
                .andExpect(jsonPath("$[?(@.serial=='L-FLOW')].stale", contains(true)));
    }

    @Test
    void batteryNumbersCountForOneHour_butADueWarningStays() throws Exception {
        String flags = "{\"alertCodes\":[\"BATTERY_SERVICE_DUE\"]}";
        String numbers = "{\"batteryRunwayDays\":20,\"batterySlopeVPerDay\":-0.02,\"evaluatedAt\":\"";
        result(farm, device(farm, "A-IN", "active"), 0, 0, "accepted", numbers + ago(50) + "\"}", flags);
        result(farm, device(farm, "A-OUT", "active"), 0, 0, "accepted", numbers + ago(70) + "\"}", flags);

        health(operator, farm).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.serial=='A-IN')].batteryCurrent", contains(true)))
                .andExpect(jsonPath("$[?(@.serial=='A-IN')].batteryRunwayDays", contains(20.0)))
                .andExpect(jsonPath("$[?(@.serial=='A-OUT')].batteryCurrent", contains(false)))
                .andExpect(jsonPath("$[?(@.serial=='A-OUT')].batteryRunwayDays", contains(nullValue())))
                .andExpect(jsonPath("$[?(@.serial=='A-OUT')].batterySlopeVPerDay", contains(nullValue())))
                .andExpect(jsonPath("$[?(@.serial=='A-OUT')].evaluatedAt", contains(notNullValue())))
                .andExpect(jsonPath("$[?(@.serial=='A-OUT')].batteryServiceDue", contains(true)));
    }

    @Test
    void anUnreadableResultOnlyAffectsItsOwnDevice() throws Exception {
        result(farm, device(farm, "U-BAD", "active"), 0, 0, "accepted", "{\"evaluatedAt\":\"yesterday\"}",
                "{\"alertCodes\":[]}");
        device(farm, "U-OK", "active");

        health(operator, farm).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[?(@.serial=='U-BAD')].evaluatedAt", contains(nullValue())));
    }

    @Test
    void usesAConstantNumberOfQueries() throws Exception {
        device(farm, "H-6", "active");
        int one = queries();
        device(farm, "H-7", "active");
        device(farm, "H-8", "active");
        assertEquals(one, queries());
    }

    private int queries() {
        JdbcTemplate spy = Mockito.spy(jdbc);
        new DeviceHealthService(new DeviceService(deviceMapper, attachmentMapper, spy), spy, json, Clock.systemUTC())
                .list(farm.getId());
        return Mockito.mockingDetails(spy).getInvocations().size();
    }

    /** The endpoint reads what the real health job writes, so a renamed output key cannot pass unnoticed. */
    @Test
    void readsTheResultTheHealthJobWrites() throws Exception {
        UUID dev = device(farm, "H-5", "active");
        for (int i = 47; i >= 0; i--) {
            battery(farm, dev, hour.minus(i, ChronoUnit.HOURS), 3.0 + 0.05 * i / 24.0, "measured");
        }
        telemetry.run(TelemetryAnalyticsService.HEALTH, farm.getId(), dev,
                LocalDate.now(ZoneId.of(farm.getTimezone() == null ? "Asia/Jakarta" : farm.getTimezone())),
                "health-api-test", operator);

        health(operator, farm).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].stale").value(true))
                .andExpect(jsonPath("$[0].batterySlopeVPerDay").value(closeTo(-0.05, 1e-6), Double.class))
                .andExpect(jsonPath("$[0].batteryRunwayDays").isNumber())
                .andExpect(jsonPath("$[0].evaluatedAt").isNotEmpty())
                .andExpect(jsonPath("$[0].alertCodes", hasItem("TELEMETRY_STALE")));
    }
}
