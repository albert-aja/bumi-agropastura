package com.bumi.agropastura.setup;

import com.bumi.agropastura.service.IdempotencyService;

import java.security.SecureRandom;
import java.util.Locale;

/** One-time customer setup codes: 12 unambiguous characters formatted as XXXX-XXXX-XXXX. */
public final class SetupCodes {

    private static final String ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    private static final int GROUP_SIZE = 4;
    private static final int GROUPS = 3;
    private static final SecureRandom RANDOM = new SecureRandom();

    private SetupCodes() {}

    public static String generate() {
        StringBuilder out = new StringBuilder(GROUP_SIZE * GROUPS + GROUPS - 1);
        for (int g = 0; g < GROUPS; g++) {
            if (g > 0) out.append('-');
            for (int i = 0; i < GROUP_SIZE; i++) {
                out.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
            }
        }
        return out.toString();
    }

    /** Strips spaces, dashes and punctuation and uppercases so formatting never breaks matching. */
    public static String normalize(String raw) {
        if (raw == null) return "";
        String upper = raw.toUpperCase(Locale.ROOT);
        StringBuilder out = new StringBuilder(upper.length());
        for (int i = 0; i < upper.length(); i++) {
            char ch = upper.charAt(i);
            if ((ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9')) {
                out.append(ch);
            }
        }
        return out.toString();
    }

    public static String hash(String raw) {
        return IdempotencyService.sha256Hex(normalize(raw));
    }
}
