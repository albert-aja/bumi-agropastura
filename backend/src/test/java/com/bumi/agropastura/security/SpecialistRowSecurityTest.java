package com.bumi.agropastura.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * With database row security on, a vet or agronomist must read what the API says they may read. The yardstick is a
 * field worker on the same farm with the same scopes: a route that serves the specialist must answer both the same.
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.security.db-rls-role=bumi_api",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class SpecialistRowSecurityTest {

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private static final List<String> VET_ROUTES = List.of(
            "/colonies", "/unconfirmed-modules", "/overview",
            "/health/vet-follow-ups", "/health/care-cases",
            "/livestock/animals", "/livestock/blocks", "/livestock/profiles", "/livestock/groups/{group}/profile",
            "/livestock/matings", "/livestock/breeding-calendar", "/livestock/groups/{group}/ration",
            "/livestock/groups/{group}/performance", "/livestock/grazing",
            "/livestock/groups/{group}/production-curve", "/livestock/groups/{group}/sale-plan?targetWeightKg=500",
            "/livestock/paddock-rest", "/forage/budget", "/livestock/qurban/plans",
            "/livestock/parasite-control/cues", "/livestock/parasite-control/schedules",
            "/livestock/parasite-control/events",
            "/livestock/vaccinations", "/livestock/vaccinations/unnamed", "/livestock/vaccinations/due",
            "/livestock/vaccinations/demand-forecast", "/livestock/vaccine-schedules",
            "/passport/herd/{group}", "/passport/animal/{animal}");

    private static final List<String> AGRONOMIST_ROUTES = List.of(
            "/zones", "/overview", "/unconfirmed-modules", "/zones/{zone}/snapshots",
            "/zones/{zone}/treatments", "/zones/{zone}/soil-tests", "/zones/{zone}/nutrient-balance",
            "/zones/{zone}/agronomy", "/health/scouting",
            "/horticulture/media", "/horticulture/cycles", "/horticulture/readings", "/horticulture/summary",
            "/sensors", "/zones/{zone}/telemetry-diagnostics",
            "/passport/block/{block}", "/passport/zone/{zone}", "/weather/forecast");

    private String vet, vetPeer, agronomist, agronomistPeer;
    private Map<String, UUID> ids;

    @BeforeEach
    void people() {
        for (String module : new String[]{"livestock", "crop_plantation", "health_biosecurity", "water_iot",
                "horticulture_hydroponics"}) {
            jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, ?, true)"
                    + " on conflict (organization_id, module_key) do update set enabled = true", ORG, module);
        }
        vet = member("vet", "{livestock}");
        vetPeer = member("field_operator", "{livestock}");
        agronomist = member("agronomist", "{crop,water,sensors,map}");
        agronomistPeer = member("field_operator", "{crop,water,sensors,map}");
        ids = Map.of(
                "group", one("select g.id from animal_groups g join lvs_animals a on a.group_id = g.id"
                        + " where g.farm_id = ? order by g.code limit 1"),
                "animal", one("select id from lvs_animals where farm_id = ? order by tag limit 1"),
                "zone", one("select z.id from zones z join batches b on b.zone_id = z.id"
                        + " where z.farm_id = ? order by z.id limit 1"),
                "block", one("select id from blocks where farm_id = ? order by code limit 1"));
    }

    @Test
    void aVetReadsWhatAFieldWorkerWithTheSameScopeReads() throws Exception {
        assertSame(VET_ROUTES, vet, vetPeer);
    }

    /** This route shows a vet the costs that it keeps from field workers, so the yardstick is a supervisor. */
    @Test
    void aVetReadsTheVisitsASupervisorReads() throws Exception {
        assertSame(List.of("/health/vet-visits"), vet, member("supervisor", "{livestock}"));
    }

    @Test
    void anAgronomistReadsWhatAFieldWorkerWithTheSameScopeReads() throws Exception {
        assertSame(AGRONOMIST_ROUTES, agronomist, agronomistPeer);
    }

    @Test
    void aWaterOnlyAgronomistReadsTheZonesAWaterWorkerReads() throws Exception {
        // a sprayed zone, so the pre-harvest hold date has something to show
        jdbc.update("insert into crop_treatments (farm_id, zone_id, applied_at, applied_date, product_name,"
                + " phi_days, phi_until_date) select farm_id, id, now(), current_date, 'Test spray', 3,"
                + " current_date + 3 from zones where farm_id = ?::uuid", FARM);
        assertSame(List.of("/zones", "/zones/{zone}/snapshots"),
                member("agronomist", "{water}"), member("field_operator", "{water}"));
    }

    @Test
    void theAccessIsReadOnly() {
        assertThat(asUser(vet, "select count(*) from blocks where farm_id = '" + FARM + "'")).isPositive();
        assertThat(changedAs(vet, "update blocks set name = name where farm_id = '" + FARM + "'")).isZero();
        assertThat(changedAs(agronomist, "update zones set name = name where farm_id = '" + FARM + "'")).isZero();
        // rows a specialist may lock: an actual change is refused outright
        assertThatThrownBy(() -> changedAs(vet, "update farms set name = name where id = '" + FARM + "'"))
                .hasStackTraceContaining("row-level security");
        assertThatThrownBy(() -> changedAs(vet, "update animal_groups set name = name where farm_id = '" + FARM + "'"))
                .hasStackTraceContaining("row-level security");
    }

    @Test
    void itStaysInsideTheFarmTheScopeAndTheMembershipPeriod() {
        String blocks = "select count(*) from blocks where farm_id = '" + FARM + "'";
        assertThat(asUser(vet, "select count(*) from farms where id <> '" + FARM + "'")).isZero();
        assertThat(asUser(member("vet", "{crop}"), blocks)).isZero();
        assertThat(asUser(member("agronomist", "{livestock}"), blocks)).isZero();

        jdbc.update("update farm_memberships set expires_at = now() - interval '1 day' where user_id = ?::uuid", vet);
        assertThat(asUser(vet, blocks)).isZero();
        assertThat(asUser(vet, "select count(*) from farms where id = '" + FARM + "'")).isZero();
    }

    private long asUser(String user, String sql) {
        return inSession(user, statement -> {
            try (var rows = statement.executeQuery(sql)) {
                rows.next();
                return rows.getLong(1);
            }
        });
    }

    private long changedAs(String user, String sql) {
        return inSession(user, statement -> (long) statement.executeUpdate(sql));
    }

    private interface Query {
        long run(java.sql.Statement statement) throws java.sql.SQLException;
    }

    /** As the API connects: its database role and the caller's id. Always rolled back. */
    private long inSession(String user, Query query) {
        return jdbc.execute((java.sql.Connection connection) -> {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.execute("select set_config('request.jwt.claim.sub', '" + user + "', true)");
                statement.execute("set local role bumi_api");
                return query.run(statement);
            } finally {
                connection.rollback();
                connection.setAutoCommit(true);
            }
        });
    }

    private void assertSame(List<String> routes, String specialist, String peer) throws Exception {
        List<String> differences = new ArrayList<>();
        for (String route : routes) {
            String path = route;
            for (var id : ids.entrySet()) path = path.replace("{" + id.getKey() + "}", id.getValue().toString());
            MockHttpServletResponse expected = read(path, peer);
            MockHttpServletResponse actual = read(path, specialist);
            String want = expected.getStatus() + " " + steady(expected.getContentAsString());
            String got = actual.getStatus() + " " + steady(actual.getContentAsString());
            // two identical server errors would look like agreement
            if (expected.getStatus() >= 500) differences.add(route + "\n    worker:     " + cut(want));
            if (!want.equals(got)) {
                differences.add(route + "\n    worker:     " + cut(want) + "\n    specialist: " + cut(got));
            }
        }
        assertThat(differences).as(String.join("\n", differences)).isEmpty();
    }

    private MockHttpServletResponse read(String path, String user) throws Exception {
        return mvc.perform(get("/api/v1/farms/" + FARM + path).with(jwt().jwt(j -> j.subject(user))))
                .andReturn().getResponse();
    }

    /** Error ids and clock times differ between two calls. */
    private static String steady(String body) {
        return body.replaceAll("\"requestId\":\"[^\"]*\"", "")
                .replaceAll("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d[0-9.]*(Z|[+-]\\d\\d:\\d\\d)?", "<time>");
    }

    private static String cut(String s) {
        return s.length() > 300 ? s.substring(0, 300) + "… (" + s.length() + " chars)" : s;
    }

    private UUID one(String sql) {
        return jdbc.queryForObject(sql, UUID.class, FARM);
    }

    private String member(String role, String scopes) {
        UUID user = UUID.randomUUID();
        jdbc.update("insert into auth.users (id) values (?)", user);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role)"
                + " values (?, ?, 'field_operator')", ORG, user);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, ?, ?::text[])",
                FARM, user, role, scopes);
        return user.toString();
    }
}
