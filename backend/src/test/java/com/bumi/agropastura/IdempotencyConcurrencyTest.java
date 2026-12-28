package com.bumi.agropastura;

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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * One Idempotency-Key sent many times at once writes one row and every caller gets the same answer.
 * Not transactional on purpose: the requests must really commit. Old dates keep the rows out of other tests' way.
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class IdempotencyConcurrencyTest {

    static final int CALLERS = 6;
    static final String ALPHA = "/api/v1/farms/c0000000-0000-0000-0000-000000000001";
    static final String MANAGER = "b0000000-0000-0000-0000-000000000002";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String ZONE = "e0000000-0000-0000-0000-000000000002";
    static final String LINE = "f3000000-0000-0000-0000-00000000000a";
    static final String BLOCK = "d0000000-0000-0000-0000-000000000001";
    static final String GROUP = "00000000-0000-0000-0012-000000000101";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test
    void reading() throws Exception {
        writesOnce("field_readings", SUPERVISOR, "/readings", """
                {"zoneId":"%s","readingDate":"2001-03-04",
                 "rainfallMm":3,"rainfallSource":"manual","rainfallQuality":"measured",
                 "tempMaxC":null,"tempMaxSource":"manual","tempMaxQuality":"missing",
                 "et0Mm":null,"et0Source":"manual","et0Quality":"missing"}""".formatted(ZONE));
    }

    @Test
    void irrigationEvent() throws Exception {
        writesOnce("irrigation_events", SUPERVISOR, "/irrigation-events", """
                {"zoneId":"%s","irrigationLineId":"%s","eventDate":"2001-03-04","durationMin":30,
                 "source":"manual","quality":"measured"}""".formatted(ZONE, LINE));
    }

    @Test
    void irrigationPlan() throws Exception {
        writesOnce("irrigation_plans", SUPERVISOR, "/irrigation-plans", """
                {"zoneId":"%s","planDate":"2001-03-04","plannedDepthMm":5}""".formatted(ZONE));
    }

    @Test
    void storageBaseline() throws Exception {
        writesOnce("storage_baselines", SUPERVISOR, "/storage-baselines", """
                {"zoneId":"%s","asOfDate":"2001-03-04","storageMm":40,"source":"manual","quality":"measured"}"""
                .formatted(ZONE));
    }

    @Test
    void livestockWeighing() throws Exception {
        writesOnce("livestock_events", SUPERVISOR, "/livestock/weighings", """
                {"groupId":"%s","weighedOn":"2001-03-04","headCount":1,"totalWeightKg":300}""".formatted(GROUP));
    }

    @Test
    void fertilizerNutrientEntry() throws Exception {
        writesOnce("block_nutrient_entries", MANAGER, "/fertilizer/nutrient-entries", """
                {"blockId":"%s","kind":"soil_baseline","entryDate":"2001-03-04","nKg":1,"pKg":1,"kKg":1}"""
                .formatted(BLOCK));
    }

    private void writesOnce(String table, String user, String path, String body) throws Exception {
        String count = "select count(*) from " + table;
        int before = jdbc.queryForObject(count, Integer.class);
        String key = UUID.randomUUID().toString();
        var pool = Executors.newFixedThreadPool(CALLERS);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<String>> calls = new ArrayList<>();
            for (int i = 0; i < CALLERS; i++) {
                calls.add(pool.submit(() -> {
                    go.await();
                    var response = mvc.perform(post(ALPHA + path).with(jwt().jwt(j -> j.subject(user)))
                                    .header("Idempotency-Key", key)
                                    .contentType(MediaType.APPLICATION_JSON).content(body))
                            .andReturn().getResponse();
                    return response.getStatus() + " " + response.getContentAsString();
                }));
            }
            go.countDown();
            Set<String> answers = new HashSet<>();
            for (Future<String> call : calls) {
                answers.add(call.get());
            }
            assertEquals(1, answers.size(), answers.toString());
            assertEquals("201", answers.iterator().next().substring(0, 3), answers.toString());
        } finally {
            pool.shutdown();
        }
        assertEquals(before + 1, jdbc.queryForObject(count, Integer.class));
    }
}
