package com.bumi.agropastura.bioconversion;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The first bioconversion catalogue (113) is history: readable, never written again. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class Retired113TablesTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;

    @ParameterizedTest
    @ValueSource(strings = {"bioconversion_substrate_profiles", "bioconversion_substrate_profile_versions",
            "bioconversion_lots", "bioconversion_lot_outputs"})
    void refusesEveryWrite(String table) {
        // statement-level, so the refusal does not depend on the table holding a row
        assertThatThrownBy(() -> jdbc.update("insert into " + table + " default values"))
                .hasStackTraceContaining("not allowed");
        assertThatThrownBy(() -> jdbc.update("delete from " + table + " where false"))
                .hasStackTraceContaining("not allowed");
        assertThatThrownBy(() -> jdbc.update("update " + table + " set id = id where false"))
                .hasStackTraceContaining("not allowed");
    }
}
