package com.bumi.agropastura;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Offline guard: every seed SQL file must refuse to run unless bumi.allow_demo_seed = on. */
class SeedGuardTest {

    private static final String GUARD =
            "if coalesce(current_setting('bumi.allow_demo_seed', true), '') <> 'on' then";

    @Test
    void everySeedFile_startsWithTheGuard() throws IOException {
        Path seedDir = Path.of("..", "supabase", "seed");
        if (!Files.isDirectory(seedDir)) {
            seedDir = Path.of("supabase", "seed");
        }
        assertTrue(Files.isDirectory(seedDir), "supabase/seed directory must exist");
        List<Path> files;
        try (Stream<Path> s = Files.list(seedDir)) {
            files = s.filter(p -> p.getFileName().toString().endsWith(".sql")).sorted().toList();
        }
        assertFalse(files.isEmpty(), "expected seed SQL files");
        for (Path file : files) {
            String head = Files.readString(file);
            assertTrue(head.trim().startsWith("do $$ begin"),
                    file.getFileName() + " must start with `do $$ begin` guard");
            assertTrue(head.contains(GUARD),
                    file.getFileName() + " must check bumi.allow_demo_seed = on");
            assertFalse(head.contains("$$$$"),
                    file.getFileName() + " has invalid $$$$ quoting");
        }
    }
}
