package com.bumi.agropastura.iot;

import com.bumi.agropastura.dto.SensorDtos.RainEventDto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Pure rain-spell segmenter grouping consecutive measurable rainfall intervals
 * across a configurable dry-gap window. Strictly advisory-only; missing/null/non-positive
 * readings never coerce to 0 or fabricate events, and simulated sources remain explicitly tagged.
 */
public final class RainEventSegmenter {

    public static final int DEFAULT_DRY_GAP_MINUTES = 60;
    public static final int DEFAULT_INTERVAL_MINUTES = 15;

    public record RainInterval(OffsetDateTime startTs, OffsetDateTime endTs, Double mm, String source) {}

    private RainEventSegmenter() {}

    public static List<RainEventDto> segment(
            List<RainInterval> intervals,
            int dryGapMinutes,
            boolean includeSimulated
    ) {
        if (intervals == null || intervals.isEmpty()) {
            return List.of();
        }
        List<RainInterval> wet = intervals.stream()
                .filter(i -> i != null && i.startTs() != null && i.mm() != null && Double.isFinite(i.mm()) && i.mm() > 0)
                .filter(i -> includeSimulated || !"simulated".equals(i.source()))
                .sorted(Comparator.comparing(RainInterval::startTs))
                .toList();
        if (wet.isEmpty()) {
            return List.of();
        }

        List<RainEventDto> events = new ArrayList<>();
        List<RainInterval> current = new ArrayList<>();
        current.add(wet.get(0));
        OffsetDateTime currentEnd = endOf(wet.get(0));

        for (int i = 1; i < wet.size(); i++) {
            RainInterval next = wet.get(i);
            long gapMin = Duration.between(currentEnd, next.startTs()).toMinutes();
            if (gapMin <= dryGapMinutes) {
                current.add(next);
                OffsetDateTime nextEnd = endOf(next);
                if (nextEnd.isAfter(currentEnd)) {
                    currentEnd = nextEnd;
                }
            } else {
                events.add(summarize(current));
                current = new ArrayList<>();
                current.add(next);
                currentEnd = endOf(next);
            }
        }
        events.add(summarize(current));
        return events;
    }

    private static OffsetDateTime endOf(RainInterval i) {
        if (i.endTs() != null && i.endTs().isAfter(i.startTs())) {
            return i.endTs();
        }
        return i.startTs().plusMinutes(DEFAULT_INTERVAL_MINUTES);
    }

    private static RainEventDto summarize(List<RainInterval> spell) {
        OffsetDateTime started = spell.get(0).startTs();
        OffsetDateTime ended = endOf(spell.get(0));
        double total = 0.0;
        Double peakIntensity = null;
        boolean hasLive = false;
        boolean hasSim = false;
        String singleSource = null;

        for (RainInterval r : spell) {
            OffsetDateTime rEnd = endOf(r);
            if (rEnd.isAfter(ended)) ended = rEnd;
            total += r.mm();
            long secs = Duration.between(r.startTs(), rEnd).getSeconds();
            if (secs > 0) {
                double intensity = r.mm() / (secs / 3600.0);
                if (peakIntensity == null || intensity > peakIntensity) {
                    peakIntensity = intensity;
                }
            }
            String src = (r.source() == null || r.source().isBlank()) ? "iot_sensor" : r.source();
            if ("simulated".equals(src)) hasSim = true;
            else hasLive = true;
            singleSource = src;
        }

        long rawDurationMin = Duration.between(started, ended).toMinutes();
        Long durationMin = rawDurationMin > 0 ? rawDurationMin : null;
        String source = (hasLive && hasSim) ? "mixed" : (singleSource == null ? "iot_sensor" : singleSource);

        return new RainEventDto(
                started,
                ended,
                durationMin,
                round2(total),
                peakIntensity == null ? null : round2(peakIntensity),
                source,
                hasSim
        );
    }

    private static double round2(double v) {
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }
}
