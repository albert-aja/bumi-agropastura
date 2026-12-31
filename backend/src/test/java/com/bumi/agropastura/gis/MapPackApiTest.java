package com.bumi.agropastura.gis;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.jobs.enabled=false"})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_SEEDED", matches = "1")
class MapPackApiTest {

    static final String FARM_ID = "c0000000-0000-0000-0000-000000000001";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final String VERSION = "0123456789abcdef";
    static final byte[] BYTES = {1, 2, 3, 4, 5};

    static final Path DIR;

    static {
        try {
            DIR = Files.createTempDirectory("map-packs");
            Files.write(DIR.resolve(FARM_ID + "-" + VERSION + ".pmtiles"), BYTES);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
        r.add("bumi.map-packs.dir", DIR::toString);
    }

    @Autowired MockMvc mvc;

    private ResultActions read(String user, String farm, String path) throws Exception {
        return mvc.perform(get("/api/v1/farms/" + farm + "/map-pack" + path).with(jwt().jwt(j -> j.subject(user))));
    }

    @Test
    void aMemberReadsTheInfoAndTheFile() throws Exception {
        read(OPERATOR, FARM_ID, "").andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.reason").value("not_configured"));
        read(OPERATOR, FARM_ID, "/" + VERSION + "/content").andExpect(status().isOk())
                .andExpect(content().bytes(BYTES));
        read(OPERATOR, FARM_ID, "/ffffffffffffffff/content").andExpect(status().isNotFound());
    }

    @Test
    void aNonMemberGets403OnBothEndpoints() throws Exception {
        String stranger = UUID.randomUUID().toString();
        read(stranger, FARM_ID, "").andExpect(status().isForbidden());
        read(stranger, FARM_ID, "/" + VERSION + "/content").andExpect(status().isForbidden());
    }

    @Test
    void anotherFarmsFileCannotBeReadByItsVersion() throws Exception {
        String other = UUID.randomUUID().toString();
        read(OPERATOR, other, "/" + VERSION + "/content").andExpect(status().isForbidden());
    }
}
