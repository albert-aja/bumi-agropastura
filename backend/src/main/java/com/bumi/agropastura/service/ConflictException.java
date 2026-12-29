package com.bumi.agropastura.service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A request that contradicts current server state (409). Carries a stable {@code UPPER_SNAKE_CASE}
 * machine-readable refusal code alongside the human-readable message.
 */
public class ConflictException extends RuntimeException {

    public static final String DEFAULT_CODE = "CONFLICT";
    private static final Pattern PREFIX_CODE = Pattern.compile("^([A-Z][A-Z0-9_]{2,}):\\s*(.+)$");

    private final String code;

    public ConflictException(String message) {
        this(inferCode(message), stripCodePrefix(message));
    }

    public ConflictException(String code, String message) {
        super(message);
        this.code = (code == null || code.isBlank()) ? DEFAULT_CODE : code;
    }

    public String code() {
        return code;
    }

    private static String inferCode(String message) {
        if (message == null || message.isBlank()) return DEFAULT_CODE;
        Matcher m = PREFIX_CODE.matcher(message.trim());
        if (m.matches()) return m.group(1);
        String lower = message.toLowerCase();
        if (lower.contains("already exists") || lower.contains("already used") || lower.contains("code already")) {
            return "DUPLICATE_CODE";
        }
        if (lower.contains("held for quarantine") || lower.contains("quarantined")) {
            return "LOT_HELD";
        }
        if (lower.contains("withdrawal period")) {
            return "WITHDRAWAL_HOLD_ACTIVE";
        }
        if (lower.contains("phi") || lower.contains("pre-harvest interval")) {
            return "PHI_HOLD_ACTIVE";
        }
        if (lower.contains("not enough") || lower.contains("insufficient") || lower.contains("cannot go below zero")) {
            return "INSUFFICIENT_STOCK";
        }
        if (lower.contains("cannot go from") || lower.contains("invalid") && lower.contains("transition")
                || lower.contains("is not allowed while")) {
            return "INVALID_STATE_TRANSITION";
        }
        return DEFAULT_CODE;
    }

    private static String stripCodePrefix(String message) {
        if (message == null) return null;
        Matcher m = PREFIX_CODE.matcher(message.trim());
        return m.matches() ? m.group(2) : message;
    }
}
