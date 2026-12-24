package com.bumi.agropastura.fertilizer;

import com.bumi.agropastura.fertilizer.entity.QaLog;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Release readiness rules, judged on the latest QA log of a batch.
 * The thresholds are starting defaults; an agronomist should confirm them.
 */
final class QaPolicy {

    private static final int MIN_DAYS_SOLID = 21;
    private static final int MIN_DAYS_LIQUID = 14;
    private static final BigDecimal MAX_TEMPERATURE_C = BigDecimal.valueOf(40);
    private static final BigDecimal MAX_MOISTURE_PCT = BigDecimal.valueOf(50);
    private static final BigDecimal MAX_CN_RATIO = BigDecimal.valueOf(25);

    private QaPolicy() {
    }

    static boolean expired(QaLog log, LocalDate today) {
        return log != null && log.getExpiresOn() != null && !log.getExpiresOn().isAfter(today);
    }

    /** Empty when the batch may move to the target; otherwise the reason it may not. */
    static Optional<String> blocker(String form, QaLog log, boolean commercial, LocalDate today) {
        if (log == null) return Optional.of("no QA log");
        boolean solid = form.equals("solid");
        if (log.getCuringDays() < (solid ? MIN_DAYS_SOLID : MIN_DAYS_LIQUID)) return Optional.of("curing time too short");
        if (solid) {
            if (above(log.getTemperatureC(), MAX_TEMPERATURE_C)) return Optional.of("temperature missing or too high");
            if (above(log.getMoisturePct(), MAX_MOISTURE_PCT)) return Optional.of("moisture missing or too high");
            if (above(log.getCnRatio(), MAX_CN_RATIO)) return Optional.of("C:N ratio missing or too high");
        }
        if (expired(log, today)) return Optional.of("batch is past its shelf life");
        if (commercial && (log.getLabCertificateRef() == null || log.getLabNPct() == null
                || log.getLabPPct() == null || log.getLabKPct() == null || log.getExpiresOn() == null)) {
            return Optional.of("sale needs a lab certificate, lab N-P-K and an expiry date on the latest QA log");
        }
        return Optional.empty();
    }

    private static boolean above(BigDecimal value, BigDecimal max) {
        return value == null || value.compareTo(max) > 0;
    }
}
