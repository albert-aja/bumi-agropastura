package com.bumi.agropastura.engine.alert;

import com.bumi.agropastura.engine.AlertDraft;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Pure alert deduplication and state-transition planner (no DB). The service applies the returned actions.
 *
 * Rules:
 *  - one live (OPEN/ACKNOWLEDGED) alert per (zone, code): a repeat bumps its counter, it never creates a duplicate;
 *  - an ACKNOWLEDGED alert stays acknowledged on repeat, unless severity ESCALATES: then the system reopens it;
 *  - a live alert whose condition did not fire is auto-RESOLVED, but ONLY by an accepted run
 *    (an incomplete run cannot prove a condition has cleared);
 *  - RESOLVED is terminal: a recurrence creates a new alert.
 */
public final class AlertLifecycle {
    private AlertLifecycle() {}

    public static final String OPEN = "OPEN";
    public static final String ACKNOWLEDGED = "ACKNOWLEDGED";
    public static final String RESOLVED = "RESOLVED";

    /** Mirrors apply_alert_transition() in 001_v1_schema.sql. */
    private static final Set<String> ALLOWED = Set.of(
            "OPEN>ACKNOWLEDGED", "OPEN>RESOLVED", "ACKNOWLEDGED>RESOLVED", "ACKNOWLEDGED>OPEN");

    public record LiveAlert(UUID id, String code, String severity, String status) {}

    public sealed interface Action permits Create, Update, Transition {}

    public record Create(AlertDraft draft) implements Action {}

    /** Repeat sighting: last_seen_date, occurrence_count + 1, refreshed message/details, severity. */
    public record Update(UUID alertId, String code, String severity, String message,
                         Map<String, Object> details) implements Action {}

    public record Transition(UUID alertId, String from, String to, String actorType, String reason) implements Action {}

    public static boolean isAllowed(String from, String to, String actorType) {
        if (!ALLOWED.contains(from + ">" + to)) return false;
        return !(ACKNOWLEDGED.equals(from) && OPEN.equals(to) && !"system".equals(actorType));
    }

    public static int rank(String severity) {
        return switch (severity) {
            case AlertDraft.CRITICAL -> 3;
            case AlertDraft.WARNING -> 2;
            case AlertDraft.INFO -> 1;
            default -> throw new IllegalArgumentException("unknown severity " + severity);
        };
    }

    public static List<Action> plan(List<LiveAlert> live, List<AlertDraft> fired, boolean runAccepted) {
        Map<String, AlertDraft> firedByCode = new LinkedHashMap<>();
        for (AlertDraft d : fired) {
            firedByCode.merge(d.code(), d, (a, b) -> rank(b.severity()) > rank(a.severity()) ? b : a);
        }
        Map<String, LiveAlert> liveByCode = new LinkedHashMap<>();
        for (LiveAlert a : live) {
            if (!RESOLVED.equals(a.status())) liveByCode.put(a.code(), a);
        }

        List<Action> actions = new ArrayList<>();
        for (AlertDraft d : firedByCode.values()) {
            LiveAlert existing = liveByCode.get(d.code());
            if (existing == null) {
                actions.add(new Create(d));
                continue;
            }
            actions.add(new Update(existing.id(), d.code(), d.severity(), d.message(), d.details()));
            if (ACKNOWLEDGED.equals(existing.status()) && rank(d.severity()) > rank(existing.severity())) {
                actions.add(new Transition(existing.id(), ACKNOWLEDGED, OPEN, "system",
                        "severity escalated " + existing.severity() + " -> " + d.severity()));
            }
        }
        if (runAccepted) {
            for (LiveAlert a : liveByCode.values()) {
                if (!firedByCode.containsKey(a.code())) {
                    actions.add(new Transition(a.id(), a.status(), RESOLVED, "system", "condition cleared"));
                }
            }
        }
        return actions;
    }
}
