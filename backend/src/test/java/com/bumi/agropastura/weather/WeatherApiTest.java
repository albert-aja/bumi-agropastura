package com.bumi.agropastura.weather;

import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import com.bumi.agropastura.weather.WeatherProvider.DailyWeather;
import com.bumi.agropastura.weather.WeatherProvider.HourlyWeather;
import com.bumi.agropastura.weather.WeatherProvider.Location;
import com.bumi.agropastura.weather.WeatherProvider.WeatherBundle;
import com.bumi.agropastura.weather.WeatherProvider.WeatherProviderException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.Set;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
@Import(WeatherApiTest.Fakes.class)
class WeatherApiTest {

    /** 00:20 on 10 March in Jakarta, still 9 March in UTC. */
    static final Instant EARLY = Instant.parse("2026-03-09T17:20:00Z");
    static final OffsetDateTime NOW_HOUR = EARLY.atOffset(ZoneOffset.UTC).truncatedTo(ChronoUnit.HOURS);
    static final LocalDate TODAY = LocalDate.of(2026, 3, 10), YESTERDAY = TODAY.minusDays(1);

    static class MutableClock extends Clock {
        volatile Instant now = EARLY;
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }

    static class FakeProvider implements WeatherProvider {
        final List<Location> asked = new ArrayList<>();
        String failure;
        /** Days before yesterday the provider also has. Empty: it knows yesterday only. */
        final Set<LocalDate> history = new HashSet<>();

        @Override public List<DailyWeather> fetch(Location location, LocalDate start, LocalDate end) {
            List<DailyWeather> days = new ArrayList<>(fetch(location));
            for (LocalDate d : history)
                days.add(new DailyWeather(d, n("4.20"), null, n("31.00"), n("22.00"), null,
                        n("12.00"), n("3.10"), 61));
            return days;
        }

        @Override public String name() { return "open_meteo"; }

        @Override public List<DailyWeather> fetch(Location location) {
            asked.add(location);
            if (failure != null) throw new WeatherProviderException(failure);
            List<DailyWeather> days = new ArrayList<>();
            for (int i = -1; i < 7; i++)
                days.add(new DailyWeather(TODAY.plusDays(i), n("4.20"), null, n("31.00"), n("22.00"), null,
                        n("12.00"), n("3.10"), 61));
            return days;
        }

        private List<HourlyWeather> sampleHours() {
            List<HourlyWeather> hours = new ArrayList<>();
            for (int h = -2; h <= 50; h++) {
                hours.add(new HourlyWeather(NOW_HOUR.plusHours(h), h == 1 ? n("0.00") : n("0.40"),
                        h == 0 ? null : 25, n("9.50")));
            }
            return hours;
        }

        @Override public WeatherBundle fetchBundle(Location location) {
            return new WeatherBundle(fetch(location), sampleHours());
        }

        @Override public WeatherBundle fetchBundle(Location location, LocalDate start, LocalDate end) {
            return new WeatherBundle(fetch(location, start, end), sampleHours());
        }
    }

    @TestConfiguration
    static class Fakes {
        @Bean @Primary MutableClock testClock() { return new MutableClock(); }
        @Bean @Primary FakeProvider fakeProvider() { return new FakeProvider(); }
    }

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired OrganizationMapper orgs;
    @Autowired FarmMapper farms;
    @Autowired ZoneMapper zones;
    @Autowired OrganizationMembershipMapper orgMembers;
    @Autowired FarmMembershipMapper farmMembers;
    @Autowired MutableClock clock;
    @Autowired FakeProvider provider;
    @Autowired WeatherSyncWorker worker;

    Farm farm, bare, foreign;
    Zone zone;
    final UUID operator = UUID.randomUUID(), supervisor = UUID.randomUUID(), manager = UUID.randomUUID(),
            stranger = UUID.randomUUID();

    static BigDecimal n(String v) { return new BigDecimal(v); }

    @BeforeEach
    void fixtures() {
        clock.now = EARLY;
        provider.asked.clear();
        provider.failure = null;
        provider.history.clear();
        Organization org = org("W");
        farm = farm(org, "F", true);
        bare = farm(org, "B", false);
        foreign = farm(org("X"), "X", true);
        member(org, operator, "field_operator");
        member(org, supervisor, "supervisor");
        member(org, manager, "manager");
        zone = new Zone();
        zone.setFarmId(farm.getId()); zone.setCode("Z"); zone.setName("Z"); zone.setAreaM2(n("10000"));
        zone.setSoilProfileVersionId(jdbc.queryForObject("select id from soil_profile_versions limit 1", UUID.class));
        zones.insert(zone);
    }

    private Organization org(String name) {
        Organization o = new Organization(); o.setName(name); orgs.insert(o); return o;
    }

    private Farm farm(Organization o, String code, boolean coords) {
        Farm f = new Farm();
        f.setOrganizationId(o.getId()); f.setCode(code); f.setName(code); f.setTimezone("Asia/Jakarta");
        if (coords) { f.setLatitude(n("-6.915000")); f.setLongitude(n("107.600000")); }
        farms.insert(f);
        return f;
    }

    private void member(Organization org, UUID user, String role) {
        jdbc.update("insert into auth.users(id) values (?)", user);
        OrganizationMembership om = new OrganizationMembership();
        om.setOrganizationId(org.getId()); om.setUserId(user);
        om.setRole(role.equals("manager") ? "manager" : "field_operator");
        orgMembers.insert(om);
        for (Farm f : List.of(farm, bare)) {
            FarmMembership fm = new FarmMembership();
            fm.setFarmId(f.getId()); fm.setUserId(user); fm.setRole(role); farmMembers.insert(fm);
        }
    }

    private MockHttpServletResponse as(UUID user, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.with(jwt().jwt(j -> j.subject(user.toString())))).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse r) throws Exception {
        assertTrue(r.getStatus() < 300, r.getStatus() + " " + r.getContentAsString());
        return json.readTree(r.getContentAsString());
    }

    private JsonNode sync(Farm f) throws Exception {
        return body(as(manager, post("/api/v1/farms/" + f.getId() + "/weather/sync")));
    }

    private JsonNode forecast(Farm f) throws Exception {
        return body(as(operator, get("/api/v1/farms/" + f.getId() + "/weather/forecast")));
    }

    private void saveRain(String mm) throws Exception {
        var r = as(operator, post("/api/v1/farms/" + farm.getId() + "/readings").contentType("application/json")
                .content(("""
                        {"zoneId":"%s","readingDate":"%s","rainfallMm":%s,"rainfallSource":"manual",
                         "rainfallQuality":"measured","tempMaxC":null,"tempMaxSource":"manual",
                         "tempMaxQuality":"missing","et0Mm":null,"et0Source":"manual","et0Quality":"missing"}
                        """).formatted(zone.getId(), YESTERDAY, mm)));
        assertEquals(201, r.getStatus(), r.getContentAsString());
    }

    private Map<String, Object> current() {
        return jdbc.queryForMap("select * from field_readings where zone_id = ? and reading_date = ?::date and is_current",
                zone.getId(), YESTERDAY.toString());
    }

    private int revisions() {
        return jdbc.queryForObject("select count(*) from field_readings where zone_id = ?", Integer.class, zone.getId());
    }

    @Test
    void sync_storesForecastFromToday_andOnlyYesterdayBecomesAReading() throws Exception {
        JsonNode out = sync(farm);
        assertEquals("ok", out.get("lastStatus").asText());
        assertEquals("open_meteo", out.get("provider").asText());
        assertEquals(7, out.get("days").size());
        assertEquals(TODAY.toString(), out.get("days").get(0).get("date").asText());
        assertTrue(out.get("days").get(0).get("rainProbPct").isNull(), "missing stays null");
        assertEquals(49, out.get("hours").size(), "keeps [nowHour, nowHour + 48h]");
        assertEquals(NOW_HOUR.toInstant(), OffsetDateTime.parse(out.get("hours").get(0).get("time").asText()).toInstant());
        assertTrue(out.get("hours").get(0).get("rainProbPct").isNull(), "missing hourly rainProbPct stays null");
        assertEquals(n("0.00"), out.get("hours").get(1).get("rainMm").decimalValue().setScale(2));
        assertEquals(NOW_HOUR.plusHours(48).toInstant(),
                OffsetDateTime.parse(out.get("hours").get(48).get("time").asText()).toInstant());
        assertEquals(1, revisions());
        assertEquals(YESTERDAY.toString(), current().get("reading_date").toString());
        assertEquals("weather_api", current().get("rainfall_source"));
        assertEquals("imported", current().get("et0_quality"));
        assertNull(current().get("et0_forecast_mm"));
    }

    @Test
    void missingDay_isSkipped_laterDaysImport_andTheGapIsRetried() throws Exception {
        LocalDate first = TODAY.minusDays(3), gap = TODAY.minusDays(2);
        jdbc.update("insert into weather_sync_status (farm_id, provider, last_fetched_at, last_actuals_date, "
                + "last_status) values (?, 'open_meteo', now(), ?::date, 'ok')",
                farm.getId(), TODAY.minusDays(4).toString());
        provider.history.add(first);

        sync(farm);
        assertEquals(Set.of(first.toString(), YESTERDAY.toString()), readingDates(), "the gap has no row, not 0");
        assertEquals(first.toString(), lastActuals(), "the mark stops before the gap");

        provider.history.add(gap);
        sync(farm);
        assertEquals(Set.of(first.toString(), gap.toString(), YESTERDAY.toString()), readingDates());
        assertEquals(YESTERDAY.toString(), lastActuals());
        assertEquals(3, revisions(), "days already imported get no second revision");
    }

    private Set<String> readingDates() {
        return new HashSet<>(jdbc.queryForList("select reading_date::text from field_readings "
                + "where zone_id = ? and is_current", String.class, zone.getId()));
    }

    private String lastActuals() {
        return jdbc.queryForObject("select last_actuals_date::text from weather_sync_status where farm_id = ?",
                String.class, farm.getId());
    }

    @Test
    void secondSync_addsNoRevision_andNoDuplicateForecast() throws Exception {
        sync(farm);
        sync(farm);
        assertEquals(1, revisions());
        assertEquals(7, jdbc.queryForObject("select count(*) from weather_forecasts where farm_id = ?",
                Integer.class, farm.getId()));
        assertEquals(49, jdbc.queryForObject("select count(*) from weather_hourly_forecasts where farm_id = ?",
                Integer.class, farm.getId()));
    }

    @Test
    void manualGauge_staysMeasured_whenActualsArrive() throws Exception {
        saveRain("12");
        sync(farm);
        assertEquals(n("12.00"), current().get("rainfall_mm"));
        assertEquals("measured", current().get("rainfall_quality"));
        assertEquals("imported", current().get("temp_max_quality"));
    }

    @Test
    void manualGaugeAfterTheImport_keepsTheImportedValues() throws Exception {
        sync(farm);
        saveRain("12");
        assertEquals(n("12.00"), current().get("rainfall_mm"));
        assertEquals("manual", current().get("rainfall_source"));
        assertEquals(n("31.00"), current().get("temp_max_c"));
        assertEquals("weather_api", current().get("temp_max_source"));
        assertEquals(n("3.10"), current().get("et0_mm"));
    }

    @Test
    void currentReading_isEmptyThenShowsProvenance() throws Exception {
        String url = "/api/v1/farms/" + farm.getId() + "/zones/" + zone.getId() + "/readings/" + YESTERDAY;
        assertEquals(204, as(operator, get(url)).getStatus());
        sync(farm);
        JsonNode r = body(as(operator, get(url)));
        assertEquals("weather_api", r.get("et0Source").asText());
        assertEquals("imported", r.get("et0Quality").asText());
        assertEquals(403, as(stranger, get(url)).getStatus());
    }

    @Test
    void actualsAfterAnIncompleteRun_queueARecalculation() throws Exception {
        jdbc.update("insert into calculation_runs (farm_id, zone_id, calc_date, module, calc_config_version_id, "
                + "idempotency_key, status) select ?, ?, ?::date, 'water_balance', id, 'w1', 'incomplete' "
                + "from calc_config_versions limit 1", farm.getId(), zone.getId(), YESTERDAY.toString());
        sync(farm);
        assertEquals(1, jdbc.queryForObject("select count(*) from calc_jobs where farm_id = ? and reason = 'late_data' "
                + "and module_key = 'water_balance' and subject_id = ?", Integer.class, farm.getId(), zone.getId()));
    }

    @Test
    void farmWithoutCoordinates_isSkippedCleanly() throws Exception {
        JsonNode out = sync(bare);
        assertEquals("skipped_no_coords", out.get("lastStatus").asText());
        assertFalse(out.get("hasCoordinates").asBoolean());
        assertEquals(0, out.get("days").size());
        assertEquals(0, out.get("hours").size());
        assertTrue(provider.asked.isEmpty());
    }

    @Test
    void failedFetch_keepsTheLastForecast_andSaysWhy() throws Exception {
        sync(farm);
        String fetchedAt = forecast(farm).get("fetchedAt").asText();
        provider.failure = "weather service returned HTTP 500";
        clock.now = EARLY.plusSeconds(3600);
        JsonNode out = sync(farm);
        assertEquals("failed", out.get("lastStatus").asText());
        assertEquals("weather service returned HTTP 500", out.get("lastError").asText());
        assertEquals(fetchedAt, out.get("fetchedAt").asText());
        assertEquals(7, out.get("days").size());
    }

    @Test
    void onlyManagersSync_andOnlyMembersRead() throws Exception {
        String sync = "/api/v1/farms/" + farm.getId() + "/weather/sync";
        assertEquals(403, as(operator, post(sync)).getStatus());
        assertEquals(403, as(supervisor, post(sync)).getStatus());
        assertEquals(403, as(stranger, get("/api/v1/farms/" + farm.getId() + "/weather/forecast")).getStatus());
        assertEquals(403, as(manager, post("/api/v1/farms/" + foreign.getId() + "/weather/sync")).getStatus());
        assertEquals(403, as(manager, get("/api/v1/farms/" + foreign.getId() + "/weather/forecast")).getStatus());
        assertEquals("ok", sync(farm).get("lastStatus").asText());
    }

    @Test
    void weatherRoutesRequireWaterScope() throws Exception {
        String forecast = "/api/v1/farms/" + farm.getId() + "/weather/forecast";
        jdbc.update("update farm_memberships set scopes = array['crop'] where farm_id = ? and user_id = ?",
                farm.getId(), operator);
        assertEquals(403, as(operator, get(forecast)).getStatus());

        jdbc.update("update farm_memberships set scopes = array['water'] where farm_id = ? and user_id = ?",
                farm.getId(), operator);
        assertEquals(200, as(operator, get(forecast)).getStatus());
    }

    @Test
    void scheduledActuals_waitForHalfPastMidnight_andRunOncePerDay() {
        // Every earlier day is known, so one run leaves no gap to retry.
        for (int i = 2; i <= 60; i++) provider.history.add(TODAY.minusDays(i));
        worker.actualsTick();
        assertEquals(0, revisions(), "00:20 in Jakarta is too early");
        clock.now = EARLY.plusSeconds(15 * 60);
        worker.actualsTick();
        assertTrue(revisions() >= 1);
        int asked = provider.asked.size();
        worker.actualsTick();
        assertEquals(asked, provider.asked.size(), "nothing left to fetch today");
    }

    @Test
    void users_mayReadTheirFarmsWeather_butNeverWriteIt() throws Exception {
        sync(farm);
        jdbc.queryForList("select set_config('request.jwt.claim.sub', ?, true)", operator.toString());
        jdbc.execute("set local role authenticated");
        assertEquals(7, jdbc.queryForObject("select count(*) from weather_forecasts where farm_id = ?",
                Integer.class, farm.getId()));
        assertEquals(49, jdbc.queryForObject("select count(*) from weather_hourly_forecasts where farm_id = ?",
                Integer.class, farm.getId()));
        assertEquals(1, jdbc.queryForObject("select count(*) from weather_sync_status where farm_id = ?",
                Integer.class, farm.getId()));
        jdbc.queryForList("select set_config('request.jwt.claim.sub', ?, true)", stranger.toString());
        assertEquals(0, jdbc.queryForObject("select count(*) from weather_forecasts", Integer.class));
        assertEquals(0, jdbc.queryForObject("select count(*) from weather_hourly_forecasts", Integer.class));
        assertThrows(DataAccessException.class, () -> jdbc.update("delete from weather_forecasts"));
        assertThrows(DataAccessException.class, () -> jdbc.update("delete from weather_hourly_forecasts"));
    }
}
