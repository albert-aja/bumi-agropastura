package com.bumi.agropastura.setup;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * Plain JDBC CLI that generates a single-use customer setup code and stores only its SHA-256 hash.
 * Reads SUPABASE_DB_URL, SUPABASE_DB_USER, and SUPABASE_DB_PASSWORD.
 */
public final class SetupCodeMain {

    private static final int DEFAULT_DAYS = 14;
    private static final int MIN_DAYS = 1;
    private static final int MAX_DAYS = 90;

    private SetupCodeMain() {}

    public static void main(String[] args) throws Exception {
        int days = DEFAULT_DAYS;
        String note = null;
        for (String arg : args) {
            if (arg.startsWith("--days=")) {
                days = Integer.parseInt(arg.substring("--days=".length()));
                if (days < MIN_DAYS || days > MAX_DAYS) {
                    System.err.println("--days must be between " + MIN_DAYS + " and " + MAX_DAYS);
                    System.exit(2);
                }
            } else if (arg.startsWith("--note=")) {
                String value = arg.substring("--note=".length()).trim();
                note = value.isEmpty() ? null : value;
            } else {
                System.err.println("Unknown option: " + arg);
                System.exit(2);
            }
        }

        String url = requireEnv("SUPABASE_DB_URL");
        String user = requireEnv("SUPABASE_DB_USER");
        String password = requireEnv("SUPABASE_DB_PASSWORD");

        String code = SetupCodes.generate();
        String hash = SetupCodes.hash(code);
        OffsetDateTime expiresAt = OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC).plusDays(days);

        try (Connection conn = DriverManager.getConnection(url, user, password);
             PreparedStatement ps = conn.prepareStatement(
                     "insert into setup_codes (code_hash, note, expires_at) values (?, ?, ?)")) {
            ps.setString(1, hash);
            ps.setString(2, note);
            ps.setTimestamp(3, Timestamp.from(expiresAt.toInstant()));
            ps.executeUpdate();
        }

        System.out.println("Setup code: " + code);
        System.out.println("Expires at: " + expiresAt);
    }

    private static String requireEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            System.err.println("Missing environment variable: " + name);
            System.exit(2);
        }
        return value;
    }
}
