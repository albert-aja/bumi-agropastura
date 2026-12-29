package com.bumi.agropastura.weather;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.entity.FieldReading;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.mapper.FieldReadingMapper;
import com.bumi.agropastura.mapper.ZoneMapper;
import com.bumi.agropastura.service.InputService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Resolves daily rain totals from zone-attached ({@code RAIN_GAUGE} / {@code WEATHER_STATION}) and block-attached
 * ({@code RAIN_GAUGE}) IoT telemetry features, and propagates late-arriving block gauge totals onto zones whose
 * rainfall came from {@code weather_api}.
 *
 * <p>When multiple active {@code RAIN_GAUGE} devices are attached to the same block on a given farm-local day,
 * their individual daily sums are averaged deterministically via {@link WeatherReadingMerger#meanOfValid(List)}
 * rather than double-counted.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RainGaugeLookup {

    private final JdbcTemplate jdbc;
    private final FarmMapper farms;
    private final ZoneMapper zones;
    private final FieldReadingMapper readings;
    private final InputService inputs;

    /** Zone-attached RAIN_GAUGE or WEATHER_STATION 1d rainfall sum (preferring RAIN_GAUGE when both exist). */
    public Optional<BigDecimal> zoneDailyRainMm(UUID farmId, UUID zoneId, LocalDate date, ZoneId tz) {
        if (zoneId == null) return Optional.empty();
        Instant dayStart = date.atStartOfDay(tz).toInstant();
        Instant dayEnd = date.plusDays(1).atStartOfDay(tz).toInstant();

        Optional<BigDecimal> gauge = dailyChannelRain(farmId, "zone", zoneId, "gauge_rain_mm", dayStart, dayEnd, true);
        if (gauge.isPresent()) return gauge;
        return dailyChannelRain(farmId, "zone", zoneId, "rain_mm", dayStart, dayEnd, false);
    }

    /** Block-attached RAIN_GAUGE 1d rainfall total (mean of valid gauges when multiple exist on the block). */
    public Optional<BigDecimal> blockDailyRainMm(UUID farmId, UUID blockId, LocalDate date, ZoneId tz) {
        if (blockId == null) return Optional.empty();
        Instant dayStart = date.atStartOfDay(tz).toInstant();
        Instant dayEnd = date.plusDays(1).atStartOfDay(tz).toInstant();
        return dailyChannelRain(farmId, "block", blockId, "gauge_rain_mm", dayStart, dayEnd, true);
    }

    /**
     * Called by {@code AggregationService} when a daily {@code gauge_rain_mm} feature on a {@code block} is created
     * or revised. Updates every active zone in that block whose existing rainfall for that date is missing or came
     * from {@code weather_api} (never overwriting {@code manual} or zone-level {@code iot_sensor} rainfall).
     */
    public void applyBlockGaugeToZones(UUID farmId, UUID blockId, LocalDate date) {
        Farm farm = farms.selectById(farmId);
        if (farm == null) return;
        ZoneId tz = ZoneId.of(farm.getTimezone());
        Optional<BigDecimal> blockRain = blockDailyRainMm(farmId, blockId, date, tz);
        if (blockRain.isEmpty()) return;

        BigDecimal rainMm = blockRain.get();
        List<Zone> blockZones = zones.selectList(new LambdaQueryWrapper<Zone>()
                .eq(Zone::getFarmId, farmId)
                .eq(Zone::getBlockId, blockId)
                .eq(Zone::getIsActive, true));

        for (Zone zone : blockZones) {
            try {
                // Respect zone-level gauge / station over block gauge.
                if (zoneDailyRainMm(farmId, zone.getId(), date, tz).isPresent()) {
                    continue;
                }
                readings.lock(InputService.lockKey(zone.getId(), date));
                FieldReading existing = inputs.current(zone.getId(), date);
                WeatherReadingMerger.applyBlockGaugeRainfall(zone.getId(), date, existing, rainMm)
                        .ifPresent(req -> {
                            inputs.saveReading(zone, req, null);
                            log.debug("applied block {} rain gauge ({} mm) to zone {} on {}",
                                    blockId, rainMm, zone.getId(), date);
                        });
            } catch (RuntimeException e) {
                log.error("failed to apply block {} rain gauge to zone {} on {}", blockId, zone.getId(), date, e);
            }
        }
    }

    private Optional<BigDecimal> dailyChannelRain(UUID farmId, String subjectType, UUID subjectId,
                                                  String channel, Instant dayStart, Instant dayEnd,
                                                  boolean rainGaugeOnly) {
        String deviceFilter = rainGaugeOnly ? "and t.code = 'RAIN_GAUGE'" : "and t.code in ('RAIN_GAUGE', 'WEATHER_STATION')";
        // First check per-device daily sums so multiple gauges on the same block/zone are averaged, not summed.
        List<BigDecimal> perDevice = jdbc.query("""
                select sum(r.value) as total_rain
                from telemetry_readings r
                join device_attachments a on a.device_id = r.device_id
                    and a.farm_id = ?
                    and a.target_type = ?
                    and a.target_id = ?
                    and a.valid_during @> r.ts
                join devices d on d.id = r.device_id
                join device_type_versions v on v.id = d.device_type_version_id
                join device_types t on t.id = v.device_type_id
                where r.channel = ?
                  and r.ts >= ? and r.ts < ?
                  and r.quality = 'measured'
                  and r.value is not null
                  and coalesce(r.source, '') <> 'simulated'
                  %s
                group by r.device_id
                """.formatted(deviceFilter),
                (rs, i) -> rs.getBigDecimal("total_rain"),
                farmId, subjectType, subjectId, channel, Timestamp.from(dayStart), Timestamp.from(dayEnd));

        BigDecimal mean = WeatherReadingMerger.meanOfValid(perDevice);
        if (mean != null) {
            return Optional.of(mean);
        }

        // Fall back to pre-aggregated current 1d telemetry_features row (handles single-device & test fixtures).
        List<BigDecimal> featureVals = jdbc.query("""
                select f.sum_value
                from telemetry_features f
                where f.farm_id = ?
                  and f.subject_type = ?
                  and f.subject_id = ?
                  and f.channel = ?
                  and f.period_type = 'day'
                  and f.period_start = ?
                  and f.is_current = true
                  and f.quality = 'measured'
                  and f.sum_value is not null
                  and cardinality(f.device_ids) <= 1
                limit 1
                """,
                (rs, i) -> rs.getBigDecimal("sum_value"),
                farmId, subjectType, subjectId, channel, Timestamp.from(dayStart));

        return featureVals.stream().findFirst().map(v -> v.setScale(2, RoundingMode.HALF_UP));
    }
}
