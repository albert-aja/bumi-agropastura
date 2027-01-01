package com.bumi.agropastura.care;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

/**
 * One care reminder for one subject, valid from {@code showFrom} (included) until {@code showUntil} (excluded).
 *
 * @param subjectType {@code zone}, {@code block}, {@code herd}, {@code animal}, {@code water_unit},
 *                    {@code aqua_cohort} or {@code lot} (a trace lot)
 * @param placeholder true when the cue rests on settings no expert has confirmed
 */
public record CareCueDto(String id, String code, String subjectType, UUID subjectId, String subjectLabel,
                         OffsetDateTime showFrom, OffsetDateTime showUntil, Map<String, Object> params,
                         boolean placeholder) {

    /** Builds the id as {@code code:subjectId:showFrom}, with both times in UTC so it stays stable. */
    public static CareCueDto of(String code, String subjectType, UUID subjectId, String subjectLabel,
                                OffsetDateTime showFrom, OffsetDateTime showUntil, Map<String, Object> params,
                                boolean placeholder) {
        OffsetDateTime from = showFrom.withOffsetSameInstant(ZoneOffset.UTC);
        return new CareCueDto(code + ":" + subjectId + ":" + from, code, subjectType, subjectId, subjectLabel,
                from, showUntil.withOffsetSameInstant(ZoneOffset.UTC), params, placeholder);
    }
}
