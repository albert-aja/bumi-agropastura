package com.bumi.agropastura.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** What the sensor screens show. Levels are ok, warning, critical or none; kinds are value, total or flag. */
public final class SensorDtos {
    private SensorDtos() {}

    public record SensorReadingDto(String channel, String unit, BigDecimal value, OffsetDateTime ts, boolean stale,
                                   String level, String kind) {}

    /**
     * {@code sensors} counts attached sensors, so "no sensor" and "nothing heard" can be told apart. {@code missing}
     * means a value with a warning limit that an attached sensor should send is not fresh.
     */
    public record SensorPlaceDto(String targetType, UUID targetId, String name, String level, int sensors,
                                 boolean missing, List<SensorReadingDto> readings) {}

    /** One period of a chart. A gap has every value null: it is never zero. */
    public record SensorPointDto(OffsetDateTime start, BigDecimal mean, BigDecimal min, BigDecimal max,
                                 BigDecimal total, BigDecimal minutesOn) {}

    public record SensorHistoryDto(String channel, String unit, String kind, String period,
                                   List<SensorPointDto> points) {}

    public record DewPointHourDto(OffsetDateTime hourStart, Double tempC, Double rhPct, Double minTempC,
                                  Double dewPointC, Double depressionC, Boolean risk, String skipped) {}

    public record DewPointDiagnosticDto(String calcDate, String acceptanceStatus, Double minDepressionC,
                                        Integer riskHours, Double marginC, List<DewPointHourDto> hours) {}

    public record ResidualDayDto(String date, Double measuredMm, Double predictedMm, Double residualMm) {}

    public record ResidualDiagnosticDto(String calcDate, String acceptanceStatus, Integer pairedDays,
                                        Integer windowDays, Double biasMm, Double noiseMm,
                                        Double persistenceThresholdMm, List<ResidualDayDto> days) {}

    public record ZoneTelemetryDiagnosticsDto(DewPointDiagnosticDto dewPoint, ResidualDiagnosticDto residual) {}

    /**
     * Segmented rain spell derived from RAIN_GAUGE / WEATHER_STATION intervals.
     * Missing or zero-duration fields stay null (never coerced to 0).
     */
    public record RainEventDto(
            OffsetDateTime startedAt,
            OffsetDateTime endedAt,
            Long durationMin,
            Double totalMm,
            Double peakIntensityMmHr,
            String source,
            boolean includesSimulated
    ) {}
}
