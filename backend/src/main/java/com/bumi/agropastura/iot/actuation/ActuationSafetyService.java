package com.bumi.agropastura.iot.actuation;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;

/**
 * Pure fail-safe interlock checks for opt-in actuation commands and threshold rules.
 * Preserves zero-vs-missing integrity: NULL or missing readings never coerce to 0.
 */
@Service
public class ActuationSafetyService {

    public static final int MAX_ALLOWED_RUNTIME_SEC = 3600;

    public record EvaluationDecision(String decision, String blockReason, String reason) {
        public boolean shouldTrigger() {
            return "triggered".equals(decision);
        }
    }

    public static boolean isStopAction(String actionType) {
        return actionType != null && (
                actionType.endsWith("_off")
                        || actionType.endsWith("_close")
                        || "emergency_stop".equals(actionType)
        );
    }

    public static boolean compare(BigDecimal observed, String operator, BigDecimal threshold) {
        if (observed == null || threshold == null || operator == null) return false;
        int cmp = observed.compareTo(threshold);
        return switch (operator) {
            case "gt" -> cmp > 0;
            case "gte" -> cmp >= 0;
            case "lt" -> cmp < 0;
            case "lte" -> cmp <= 0;
            default -> false;
        };
    }

    public int clampRuntime(Integer requestedSec) {
        if (requestedSec == null) return 300;
        if (requestedSec < 1 || requestedSec > MAX_ALLOWED_RUNTIME_SEC) {
            throw new IllegalArgumentException("maxRuntimeSec must be between 1 and " + MAX_ALLOWED_RUNTIME_SEC);
        }
        return requestedSec;
    }

    public EvaluationDecision evaluateInterlocks(
            boolean moduleEnabled,
            boolean emergencyStopActive,
            boolean phiHoldActive,
            boolean quarantineHoldActive,
            BigDecimal observedValue,
            String dataQuality,
            OffsetDateTime sourceReadingTs,
            int staleAfterSec,
            String operator,
            BigDecimal thresholdValue,
            String actionType,
            OffsetDateTime lastTriggeredAt,
            int cooldownSec,
            OffsetDateTime firstBreachAt,
            int debounceSec,
            OffsetDateTime now
    ) {
        if (!moduleEnabled) {
            return new EvaluationDecision("blocked", "module_disabled", "iot_actuation module is disabled");
        }
        if (emergencyStopActive && !isStopAction(actionType)) {
            return new EvaluationDecision("estop_active", "emergency_stop_active", "emergency stop is active");
        }
        if (phiHoldActive && !isStopAction(actionType)) {
            return new EvaluationDecision("hold_blocked", "phi_hold", "active PHI withdrawal hold on zone");
        }
        if (quarantineHoldActive && !isStopAction(actionType)) {
            return new EvaluationDecision("hold_blocked", "quarantine_hold", "active quarantine hold on farm");
        }
        if (observedValue == null || "missing".equals(dataQuality)) {
            return new EvaluationDecision("skipped_missing", "missing_telemetry", "reading is missing (NULL never coerced to 0)");
        }
        if ("simulated".equals(dataQuality)) {
            return new EvaluationDecision("skipped_simulated", "simulated_source", "simulated telemetry cannot trigger auto-actuation");
        }
        if ("stale".equals(dataQuality) || sourceReadingTs == null) {
            return new EvaluationDecision("skipped_stale", "stale_telemetry", "reading timestamp missing or marked stale");
        }
        long ageSec = Math.max(0L, Duration.between(sourceReadingTs, now).getSeconds());
        if (ageSec > staleAfterSec) {
            return new EvaluationDecision("skipped_stale", "stale_telemetry",
                    "reading age " + ageSec + "s exceeds stale limit " + staleAfterSec + "s");
        }
        if (!compare(observedValue, operator, thresholdValue)) {
            return new EvaluationDecision("below_threshold", null, "reading within configured threshold");
        }
        if (lastTriggeredAt != null && cooldownSec > 0) {
            long sinceLast = Duration.between(lastTriggeredAt, now).getSeconds();
            if (sinceLast < cooldownSec) {
                return new EvaluationDecision("cooldown_active", "cooldown_active",
                        "cooldown active (" + sinceLast + "s / " + cooldownSec + "s)");
            }
        }
        if (debounceSec > 0) {
            if (firstBreachAt == null) {
                return new EvaluationDecision("debounce_pending", "debounce_pending",
                        "first threshold breach recorded; waiting debounce window " + debounceSec + "s");
            }
            long sustainedSec = Duration.between(firstBreachAt, now).getSeconds();
            if (sustainedSec < debounceSec) {
                return new EvaluationDecision("debounce_pending", "debounce_pending",
                        "sustained " + sustainedSec + "s / " + debounceSec + "s debounce required");
            }
        }
        return new EvaluationDecision("triggered", null, "all interlocks satisfied");
    }

    /**
     * Reconciles an actuation command against measured FLOW_METER / PUMP_MONITOR telemetry.
     * Never coerces missing telemetry to 0.
     */
    public String reconcileOutcome(String actionType, BigDecimal telemetryValue) {
        if (telemetryValue == null) return "feedback_no_flow";
        boolean isStart = !isStopAction(actionType);
        boolean positive = telemetryValue.compareTo(BigDecimal.ZERO) > 0;
        if (isStart) {
            return positive ? "feedback_ok" : "feedback_no_flow";
        }
        return positive ? "feedback_stuck_on" : "feedback_ok";
    }
}
