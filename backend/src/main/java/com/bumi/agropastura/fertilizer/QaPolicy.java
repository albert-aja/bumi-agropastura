package com.bumi.agropastura.fertilizer;

import com.bumi.agropastura.fertilizer.entity.QaLog;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Release readiness rules, judged on the latest QA log of a batch against the organization's {@link FertilizerPolicy}.
 */
final class QaPolicy {

    private QaPolicy() {
    }

    static boolean expired(QaLog log, LocalDate today) {
        return log != null && log.getExpiresOn() != null && !log.getExpiresOn().isAfter(today);
    }

    /** Empty when the batch may move to the target; otherwise the reason it may not. */
    static Optional<String> blocker(FertilizerPolicy p, String form, QaLog log, boolean commercial,
                                    LocalDate today) {
        if (log == null) return Optional.of("no QA log");
        boolean solid = form.equals("solid");
        if (log.getCuringDays() < (solid ? p.minDaysSolid() : p.minDaysLiquid())) return Optional.of("curing time too short");
        if (solid) {
            if (above(log.getTemperatureC(), p.maxTemperatureC())) return Optional.of("temperature missing or too high");
            if (above(log.getMoisturePct(), p.maxMoisturePct())) return Optional.of("moisture missing or too high");
            if (above(log.getCnRatio(), p.maxCnRatio())) return Optional.of("C:N ratio missing or too high");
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
