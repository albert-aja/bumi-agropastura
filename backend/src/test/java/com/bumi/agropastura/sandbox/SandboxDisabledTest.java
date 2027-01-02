package com.bumi.agropastura.sandbox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Verifies sandbox endpoints return 404 when bumi.sandbox.enabled=false (default). */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.sandbox.enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class SandboxDisabledTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;

    @Test
    void returns404WhenDisabled() throws Exception {
        UUID farmId = UUID.fromString("c0000000-0000-0000-0000-000000000001");
        UUID userId = UUID.randomUUID();
        var auth = jwt().jwt(j -> j.subject(userId.toString()).audience(List.of("authenticated")));

        mvc.perform(get("/api/v1/farms/{farmId}/sandbox/catalog", farmId).with(auth))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/farms/{farmId}/sandbox/evaluate", farmId).with(auth))
                .andExpect(status().isNotFound());
    }
}

