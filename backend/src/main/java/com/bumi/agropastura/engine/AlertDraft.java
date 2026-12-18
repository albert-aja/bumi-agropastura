package com.bumi.agropastura.engine;

import java.util.Map;

/** Alert raised by a step; persisted as AnomalyAlert by the service layer. */
public record AlertDraft(String code, String severity, String message, Map<String, Object> details) {
    public static final String INFO = "INFO";
    public static final String WARNING = "WARNING";
    public static final String CRITICAL = "CRITICAL";
}
