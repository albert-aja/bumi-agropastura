package com.bumi.agropastura.iot;

import com.bumi.agropastura.dto.SensorDtos.RainEventDto;
import com.bumi.agropastura.iot.RainEventSegmenter.RainInterval;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Evaluates a non-diagnostic "raining outside" awareness cue for collared livestock.
 * Strictly advisory: zero gate/barn/actuator commands and zero veterinary diagnosis.
 * Missing/stale GPS fixes or missing rain data stay null / unflagged (never coerced to 0).
 */
public final class RainExposureEvaluator {

    public static final int DEFAULT_SUSTAINED_MINUTES = 15;
    public static final int DEFAULT_DRY_GAP_MINUTES = 30;

    public record ExposureState(
            boolean rainingOutsideCue,
            Double rainMmWindow,
            String rainSource,
            Boolean outsideShelter
    ) {
        public static ExposureState none(Boolean outsideShelter) {
            return new ExposureState(false, null, null, outsideShelter);
        }
    }

    private RainExposureEvaluator() {}

    public static ExposureState evaluate(
            boolean isAnimalCollar,
            OffsetDateTime lastKnownFixAt,
            boolean fixStale,
            Boolean outsideShelter,
            List<RainInterval> recentRain,
            int sustainedMinutes,
            boolean includeSimulated
    ) {
        if (!isAnimalCollar || lastKnownFixAt == null || fixStale) {
            return ExposureState.none(outsideShelter);
        }
        List<RainEventDto> spells = RainEventSegmenter.segment(recentRain, DEFAULT_DRY_GAP_MINUTES, includeSimulated);
        if (spells.isEmpty()) {
            return ExposureState.none(outsideShelter);
        }
        RainEventDto latest = spells.get(spells.size() - 1);
        long dur = latest.durationMin() == null ? 0L : latest.durationMin();
        boolean sustained = dur >= sustainedMinutes;
        boolean cue = sustained && !Boolean.FALSE.equals(outsideShelter);
        return new ExposureState(cue, latest.totalMm(), latest.source(), outsideShelter);
    }
}
