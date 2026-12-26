package com.bumi.agropastura.fire;

import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import com.bumi.agropastura.notify.PushClient;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/** Two farms of one organization (one without coordinates), a foreign farm, fake clock and fake feeds. */
@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@AutoConfigureMockMvc
@Transactional
@Import(FireTestBase.Fakes.class)
abstract class FireTestBase {

    /** 00:20 on 10 September in Jakarta, still 9 September in UTC. */
    static final Instant NOW = Instant.parse("2026-09-09T17:20:00Z");
    static final LocalDate TODAY = LocalDate.of(2026, 9, 10);

    static class MutableClock extends Clock {
        volatile Instant now = NOW;
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }

    static class FakeRain implements RainHistoryClient {
        final Map<LocalDate, Double> days = new HashMap<>();
        final List<Integer> asked = new ArrayList<>();

        @Override
        public Map<LocalDate, Double> daily(double lat, double lon, ZoneId zone, int pastDays) {
            asked.add(pastDays);
            return Map.copyOf(days);
        }
    }

    static class FakeFirms implements FirmsClient {
        volatile boolean configured = true;
        final Map<String, List<Detection>> bySource = new HashMap<>();
        final Set<String> failing = new HashSet<>();

        @Override
        public boolean configured() {
            return configured;
        }

        @Override
        public List<Detection> area(String source, double[] bbox, int days) {
            if (failing.contains(source)) throw new IllegalStateException("FIRMS: HTTP 500");
            return bySource.getOrDefault(source, List.of());
        }
    }

    /** Records every send; answers per token can be scripted, default {@code SENT}. */
    static class FakePush implements PushClient {
        volatile boolean configured = true;
        final List<String> sent = new ArrayList<>();
        final Map<String, PushResult> answers = new HashMap<>();
        final Set<String> throwing = new HashSet<>();
        Runnable during = () -> { };

        @Override
        public boolean configured() {
            return configured;
        }

        @Override
        public PushResult send(String token, String title, String body, Map<String, String> data) {
            sent.add(token);
            during.run();
            if (throwing.contains(token)) throw new IllegalStateException("boom");
            return answers.getOrDefault(token, PushResult.SENT);
        }
    }

    static class FakeFireWeather implements FireWeatherClient {
        final Map<LocalDate, FireWeatherIndex.Weather> days = new HashMap<>();
        final List<Integer> asked = new ArrayList<>();
        volatile boolean failing = false;

        @Override
        public Map<LocalDate, FireWeatherIndex.Weather> noon(double lat, double lon, ZoneId zone, int pastDays) {
            asked.add(pastDays);
            if (failing) throw new IllegalStateException("fire weather: HTTP 500");
            return Map.copyOf(days);
        }
    }

    @TestConfiguration
    static class Fakes {
        @Bean @Primary MutableClock testClock() { return new MutableClock(); }
        @Bean @Primary FakeRain fakeRain() { return new FakeRain(); }
        @Bean @Primary FakeFirms fakeFirms() { return new FakeFirms(); }
        @Bean @Primary FakePush fakePush() { return new FakePush(); }
        @Bean @Primary FakeFireWeather fakeFireWeather() { return new FakeFireWeather(); }
    }

    static final String SNPP = "VIIRS_SNPP_NRT", NOAA20 = "VIIRS_NOAA20_NRT", NOAA21 = "VIIRS_NOAA21_NRT";

    /** A detection kmNorth of the test farm, seen at the given instant. */
    static FirmsClient.Detection spot(String source, double kmNorth, String confidence, Instant at) {
        return new FirmsClient.Detection(source, at.atOffset(ZoneOffset.UTC), 1.5 + kmNorth / 111.195, 102.1,
                confidence, 3.2);
    }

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
    @Autowired ZoneMapper zones;
    @Autowired OrganizationMembershipMapper orgMembers;
    @Autowired FarmMembershipMapper farmMembers;
    @Autowired MutableClock clock;
    @Autowired FakeRain rain;
    @Autowired FakeFirms firms;
    @Autowired FakePush push;
    @Autowired FakeFireWeather fireWeather;

    Organization org;
    Farm farm, bare, foreign;

    @BeforeEach
    void fireFixtures() {
        clock.now = NOW;
        rain.days.clear();
        rain.asked.clear();
        firms.configured = true;
        firms.bySource.clear();
        firms.failing.clear();
        push.configured = true;
        push.sent.clear();
        push.answers.clear();
        push.throwing.clear();
        push.during = () -> { };
        fireWeather.days.clear();
        fireWeather.asked.clear();
        fireWeather.failing = false;
        org = org("FW");
        farm = farm(org, "FW1", true);
        bare = farm(org, "FW2", false);
        foreign = farm(org("FX"), "FX1", true);
    }

    static BigDecimal n(String v) { return new BigDecimal(v); }

    Organization org(String code) {
        Organization o = new Organization();
        o.setName(code);
        orgs.insert(o);
        return o;
    }

    Farm farm(Organization o, String code, boolean coords) {
        Farm f = new Farm();
        f.setOrganizationId(o.getId()); f.setCode(code); f.setName(code); f.setTimezone("Asia/Jakarta");
        if (coords) { f.setLatitude(n("1.500000")); f.setLongitude(n("102.100000")); }
        farms.insert(f);
        return f;
    }

    /** Signs a new user into farm and bare with this farm role. */
    UUID user(String role) {
        UUID user = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values (?)", user);
        OrganizationMembership om = new OrganizationMembership();
        om.setOrganizationId(org.getId()); om.setUserId(user);
        om.setRole(role.equals("manager") ? "manager" : "field_operator");
        orgMembers.insert(om);
        for (Farm f : List.of(farm, bare)) {
            FarmMembership fm = new FarmMembership();
            fm.setFarmId(f.getId()); fm.setUserId(user); fm.setRole(role);
            farmMembers.insert(fm);
        }
        return user;
    }

    Zone zone(Farm f, String code) {
        Zone z = new Zone();
        z.setFarmId(f.getId()); z.setCode(code); z.setName(code); z.setAreaM2(n("10000"));
        z.setSoilProfileVersionId(jdbc.queryForObject("select id from soil_profile_versions limit 1", UUID.class));
        zones.insert(z);
        return z;
    }

    void reading(Zone z, LocalDate date, String mm) {
        jdbc.update("insert into field_readings (farm_id, zone_id, reading_date, rainfall_mm, rainfall_source,"
                + " rainfall_quality, temp_max_source, temp_max_quality, et0_source, et0_quality)"
                + " values (?, ?, ?::date, ?::numeric, 'manual', 'measured', 'manual', 'missing', 'manual', 'missing')",
                z.getFarmId(), z.getId(), date.toString(), mm);
    }

    List<Map<String, Object>> alerts(Farm f, String code) {
        return jdbc.queryForList("select * from anomaly_alerts where farm_id = ? and code = ?", f.getId(), code);
    }
}
