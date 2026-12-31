package com.bumi.agropastura.phone;

import com.bumi.agropastura.livestock.HerdLedger;
import com.bumi.agropastura.livestock.trip.TripService;
import com.bumi.agropastura.phone.PhoneCacheDtos.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** One statement for all zones and one for all herds: nothing here loops over ids. */
@Service
@RequiredArgsConstructor
public class PhoneCacheService {

    private static final List<String> INPUT_KEYS = List.of("sensor", "soilMoistureMm", "soilMoistureQuality");
    private static final List<String> OUTPUT_KEYS = List.of("recommendedIrrigationMm", "recommendations");

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final HerdLedger ledger;
    private final TripService trips;

    @Transactional(readOnly = true)
    public PhoneCacheDto build(UUID farmId, boolean water, boolean livestock) {
        ZoneId zone = ledger.zone(farmId);
        LocalDate today = LocalDate.now(zone);
        return new PhoneCacheDto(today,
                water ? water(farmId, today) : null,
                livestock ? fedHerds(farmId, today, zone) : null,
                livestock ? trips.openDetails(farmId) : null);
    }

    private List<ZoneWaterDto> water(UUID farmId, LocalDate today) {
        return jdbc.query("""
                select z.id, r.id as reading_id, r.soil_moisture_mm, r.soil_moisture_quality,
                       s.snapshot_date, s.inputs, s.outputs
                  from zones z
                  left join field_readings r on r.zone_id = z.id and r.reading_date = ? and r.is_current
                  left join lateral (select w.snapshot_date, w.inputs, w.outputs from water_balance_snapshots w
                                      where w.zone_id = z.id and w.is_latest_accepted
                                      order by w.snapshot_date desc limit 1) s on true
                 where z.farm_id = ? and z.is_active
                 order by z.code
                """, (rs, i) -> {
            MoistureDto reading = rs.getObject("reading_id") == null ? null
                    : new MoistureDto(rs.getBigDecimal("soil_moisture_mm"), rs.getString("soil_moisture_quality"));
            LocalDate day = rs.getObject("snapshot_date", LocalDate.class);
            AcceptedDayDto snapshot = day == null ? null : new AcceptedDayDto(day, true,
                    only(rs.getString("inputs"), INPUT_KEYS), only(rs.getString("outputs"), OUTPUT_KEYS));
            return new ZoneWaterDto(rs.getObject("id", UUID.class), reading, snapshot);
        }, today, farmId);
    }

    private List<UUID> fedHerds(UUID farmId, LocalDate today, ZoneId zone) {
        return jdbc.queryForList("""
                select g.id from animal_groups g where g.farm_id = ? and exists (
                  select 1 from livestock_events e where e.group_id = g.id and e.event_type = 'feeding'
                     and e.observed_at >= ? and e.observed_at < ?)
                 order by g.id
                """, UUID.class, farmId,
                Timestamp.from(today.atStartOfDay(zone).toInstant()),
                Timestamp.from(today.plusDays(1).atStartOfDay(zone).toInstant()));
    }

    /** The listed keys of a stored JSON object; a key that was never stored stays out. */
    private Map<String, Object> only(String stored, List<String> keys) {
        try {
            Map<String, Object> all = json.readValue(stored, new TypeReference<>() {
            });
            Map<String, Object> kept = new LinkedHashMap<>();
            for (String key : keys) {
                if (all.containsKey(key)) kept.put(key, all.get(key));
            }
            return kept;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("unreadable snapshot JSON", e);
        }
    }
}
