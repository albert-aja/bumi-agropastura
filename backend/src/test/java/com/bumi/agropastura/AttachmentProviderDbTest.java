package com.bumi.agropastura;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Every storage backend the server can be configured with must be storable on an attachment. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.jobs.enabled=false"})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_SEEDED", matches = "1")
@Transactional
class AttachmentProviderDbTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;

    @ParameterizedTest
    @ValueSource(strings = {"local", "s3", "supabase"})
    void theDatabaseAcceptsEveryConfigurableStorageProvider(String provider) {
        int rows = jdbc.update("insert into attachments (client_id, farm_id, subject_type, subject_id, file_name,"
                        + " content_type, byte_size, sha256, uploaded_by, storage_provider)"
                        + " values (?, 'c0000000-0000-0000-0000-000000000001', 'work_order', ?, 'a.jpg',"
                        + " 'image/jpeg', 1, repeat('a', 64), ?, ?)",
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), provider);

        assertThat(rows).isEqualTo(1);
    }
}
