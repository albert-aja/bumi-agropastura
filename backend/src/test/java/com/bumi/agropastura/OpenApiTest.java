package com.bumi.agropastura;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The API description: served only when asked for, honest about logins, and in step with the saved copy. */
@SpringBootTest(properties = {
        "bumi.api-docs=true",
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class OpenApiTest {

    /** The committed copy. Rewrite it with BUMI_WRITE_API_DOCS=1 after changing routes. */
    private static final Path SAVED = Path.of("../docs/api/openapi.json");
    private static final ObjectMapper JSON = new ObjectMapper();

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;

    private JsonNode docs() throws Exception {
        return JSON.readTree(mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray());
    }

    private static Set<String> routes(JsonNode doc) {
        Set<String> out = new TreeSet<>();
        doc.get("paths").properties().forEach(p ->
                p.getValue().fieldNames().forEachRemaining(method -> out.add(method + " " + p.getKey())));
        return out;
    }

    @Test
    void describesWhichLoginEachRouteNeeds() throws Exception {
        JsonNode doc = docs();
        assertEquals("[{\"userToken\":[]}]", doc.get("security").toString());
        for (String path : new String[]{"/api/v1/ingest", "/api/v1/ingest/positions"}) {
            assertEquals("[{\"deviceSerial\":[],\"deviceKey\":[]}]",
                    doc.at("/paths").get(path).get("post").get("security").toString(), path);
        }
        assertEquals("X-Device-Key", doc.at("/components/securitySchemes/deviceKey/name").asText());
        assertNull(doc.at("/paths").get("/api/v1/farms").get("get").get("security"));
    }

    @Test
    void theReadingPageOpensWithoutLogin() throws Exception {
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }

    @Test
    void savedCopyListsTheSameRoutes() throws Exception {
        JsonNode doc = docs();
        if ("1".equals(System.getenv("BUMI_WRITE_API_DOCS"))) {
            Files.createDirectories(SAVED.getParent());
            Files.writeString(SAVED, JSON.enable(SerializationFeature.INDENT_OUTPUT)
                    .writeValueAsString(JSON.treeToValue(doc, Object.class)).replace("\r\n", "\n") + "\n");
        }
        assertEquals(routes(JSON.readTree(Files.readString(SAVED))), routes(doc),
                "routes changed: run this test with BUMI_WRITE_API_DOCS=1 and commit docs/api/openapi.json");
    }
}
