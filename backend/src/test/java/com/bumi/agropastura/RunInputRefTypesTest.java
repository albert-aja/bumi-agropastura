package com.bumi.agropastura;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Every ref type the code writes is allowed by run_input_refs: migrations that rewrite the list must keep them all. */
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class RunInputRefTypesTest {

    @Test
    void everyRefTypeInTheCodeIsAllowed() throws IOException {
        Set<String> used = new TreeSet<>();
        Pattern ref = Pattern.compile("\\.ref\\(\\s*\"(\\w+)\"");
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                ref.matcher(Files.readString(file)).results().forEach(m -> used.add(m.group(1)));
            }
        }
        assertFalse(used.isEmpty());

        String allowed = new JdbcTemplate(new DriverManagerDataSource(System.getenv("BUMI_IT_DB_URL"),
                System.getenv("BUMI_IT_DB_USER"), System.getenv("BUMI_IT_DB_PASSWORD"))).queryForObject(
                "select pg_get_constraintdef(oid) from pg_constraint"
                        + " where conname = 'run_input_refs_ref_type_check'", String.class);
        used.removeIf(type -> allowed.contains("'" + type + "'"));
        assertEquals(Set.of(), used);
    }
}
