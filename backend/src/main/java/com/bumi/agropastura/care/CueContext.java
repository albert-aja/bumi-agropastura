package com.bumi.agropastura.care;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

/** What a rule needs to build the cues of one farm. */
public record CueContext(UUID farmId, ZoneId zone, Instant now, CareCueConfig config) {

    public LocalDate today() {
        return LocalDate.ofInstant(now, zone);
    }

    /** Midnight at the start of {@code day} on the farm, as a UTC time. Day-based cues start and end here. */
    public OffsetDateTime dayStart(LocalDate day) {
        return day.atStartOfDay(zone).toOffsetDateTime().withOffsetSameInstant(ZoneOffset.UTC);
    }
}
