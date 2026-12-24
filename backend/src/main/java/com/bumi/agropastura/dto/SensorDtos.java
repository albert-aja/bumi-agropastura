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

    /** {@code sensors} counts attached sensors, so "no sensor" and "nothing heard" can be told apart. */
    public record SensorPlaceDto(String targetType, UUID targetId, String name, String level, int sensors,
                                 List<SensorReadingDto> readings) {}
}
