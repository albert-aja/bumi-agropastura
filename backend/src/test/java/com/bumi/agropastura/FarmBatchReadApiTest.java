package com.bumi.agropastura;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The farm-wide reading and snapshot lists hold exactly what the per-zone endpoints return. Read only. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class FarmBatchReadApiTest {
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String BASE = "/api/v1/farms/" + FARM;
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    private JsonNode read(String url) throws Exception {
        String body = mvc.perform(get(url).with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString();
        return body.isEmpty() ? null : json.readTree(body);
    }

    private static List<JsonNode> list(JsonNode array) {
        List<JsonNode> out = new ArrayList<>();
        array.forEach(out::add);
        return out;
    }

    @Test
    void farmSnapshotsMatchTheZoneEndpoint() throws Exception {
        List<JsonNode> all = list(read(BASE + "/snapshots?limit=3"));
        List<String> zones = jdbc.queryForList("select id::text from zones where farm_id = ?::uuid",
                String.class, FARM);
        int total = 0;
        for (String zone : zones) {
            List<JsonNode> one = list(read(BASE + "/zones/" + zone + "/snapshots?limit=3"));
            assertThat(all.stream().filter(s -> s.get("zoneId").asText().equals(zone))).containsExactlyElementsOf(one);
            total += one.size();
        }
        assertThat(total).isPositive();
        assertThat(all).hasSize(total);
    }

    @Test
    void farmReadingsMatchTheZoneEndpoint() throws Exception {
        Map<String, Object> newest = jdbc.queryForMap("select reading_date::text as day from field_readings r"
                + " join zones z on z.id = r.zone_id where z.farm_id = ?::uuid and r.is_current"
                + " order by r.reading_date desc limit 1", FARM);
        String day = (String) newest.get("day");
        List<JsonNode> all = list(read(BASE + "/readings/" + day));
        List<String> zones = jdbc.queryForList("select id::text from zones where farm_id = ?::uuid",
                String.class, FARM);
        int total = 0;
        for (String zone : zones) {
            JsonNode one = read(BASE + "/zones/" + zone + "/readings/" + day);
            if (one == null) continue;
            assertThat(all).contains(one);
            total++;
        }
        assertThat(total).isPositive();
        assertThat(all).hasSize(total);
    }
}
