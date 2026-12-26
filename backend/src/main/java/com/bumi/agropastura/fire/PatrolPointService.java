package com.bumi.agropastura.fire;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.fire.FireDtos.PatrolPointDto;
import com.bumi.agropastura.fire.FireDtos.PatrolPointRequest;
import com.bumi.agropastura.fire.FireDtos.PatrolPointVisitDto;
import com.bumi.agropastura.mapper.FarmMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;

/** Fixed patrol checkpoints per farm. Points are retired rather than deleted so past rounds keep their names. */
@Service
@RequiredArgsConstructor
public class PatrolPointService {

    private static final double MAX_ACCURACY_ALLOWANCE_M = 50.0;

    private final JdbcTemplate jdbc;
    private final FarmMapper farms;
    private final Clock clock;

    public static boolean isProven(Double distanceM, int radiusM, Double accuracyM) {
        if (distanceM == null) return false;
        double allowance = Math.min(accuracyM == null ? 0.0 : Math.max(0.0, accuracyM), MAX_ACCURACY_ALLOWANCE_M);
        return distanceM <= radiusM + allowance;
    }

    public List<PatrolPointDto> list(UUID farmId) {
        return jdbc.query("""
                select id, name, latitude, longitude, radius_m, note, created_at, retired_at
                from fire_patrol_points
                where farm_id = ? and retired_at is null
                order by lower(name), id""",
                (rs, i) -> new PatrolPointDto(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getDouble("latitude"),
                        rs.getDouble("longitude"),
                        rs.getInt("radius_m"),
                        rs.getString("note"),
                        rs.getObject("created_at", OffsetDateTime.class),
                        rs.getObject("retired_at", OffsetDateTime.class)),
                farmId);
    }

    @Transactional
    public PatrolPointDto create(UUID farmId, UUID userId, PatrolPointRequest req) {
        String name = normalizeName(req.name());
        validateCoords(req.lat(), req.lon());
        int radiusM = req.radiusM() == null ? 50 : req.radiusM();
        validateRadius(radiusM);
        String note = blankToNull(req.note());
        OffsetDateTime now = OffsetDateTime.now(clock);
        UUID id = jdbc.queryForObject("""
                insert into fire_patrol_points (farm_id, name, latitude, longitude, radius_m, note, created_by, created_at)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                returning id""",
                UUID.class, farmId, name, req.lat(), req.lon(), radiusM, note, userId, now);
        return new PatrolPointDto(id, name, req.lat(), req.lon(), radiusM, note, now, null);
    }

    @Transactional
    public PatrolPointDto update(UUID farmId, UUID pointId, PatrolPointRequest req) {
        String name = normalizeName(req.name());
        validateCoords(req.lat(), req.lon());
        int radiusM = req.radiusM() == null ? 50 : req.radiusM();
        validateRadius(radiusM);
        String note = blankToNull(req.note());
        int changed = jdbc.update("""
                update fire_patrol_points
                set name = ?, latitude = ?, longitude = ?, radius_m = ?, note = ?
                where id = ? and farm_id = ? and retired_at is null""",
                name, req.lat(), req.lon(), radiusM, note, pointId, farmId);
        if (changed == 0) throw new AccessDeniedException("access denied");
        return jdbc.query("""
                select id, name, latitude, longitude, radius_m, note, created_at, retired_at
                from fire_patrol_points where id = ? and farm_id = ?""",
                (rs, i) -> new PatrolPointDto(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getDouble("latitude"),
                        rs.getDouble("longitude"),
                        rs.getInt("radius_m"),
                        rs.getString("note"),
                        rs.getObject("created_at", OffsetDateTime.class),
                        rs.getObject("retired_at", OffsetDateTime.class)),
                pointId, farmId).stream().findFirst().orElseThrow();
    }

    @Transactional
    public void retire(UUID farmId, UUID pointId) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        int changed = jdbc.update("""
                update fire_patrol_points set retired_at = ?
                where id = ? and farm_id = ? and retired_at is null""",
                now, pointId, farmId);
        if (changed == 0) throw new AccessDeniedException("access denied");
    }

    public List<PatrolPointVisitDto> visits(UUID farmId, LocalDate requestedDate) {
        Farm farm = farms.selectById(farmId);
        ZoneId zone = ZoneId.of(farm.getTimezone());
        LocalDate date = requestedDate != null ? requestedDate : LocalDate.now(clock.withZone(zone));
        OffsetDateTime startOfDay = date.atStartOfDay(zone).toOffsetDateTime();
        OffsetDateTime startOfNextDay = date.plusDays(1).atStartOfDay(zone).toOffsetDateTime();

        record PointRow(UUID id, String name, double lat, double lon, int radiusM,
                        OffsetDateTime createdAt, OffsetDateTime retiredAt) {}

        List<PointRow> active = jdbc.query("""
                select id, name, latitude, longitude, radius_m, created_at, retired_at
                from fire_patrol_points
                where farm_id = ?""",
                (rs, i) -> new PointRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getDouble("latitude"),
                        rs.getDouble("longitude"),
                        rs.getInt("radius_m"),
                        rs.getObject("created_at", OffsetDateTime.class),
                        rs.getObject("retired_at", OffsetDateTime.class)),
                farmId).stream()
                .filter(p -> {
                    LocalDate createdDate = p.createdAt().atZoneSameInstant(zone).toLocalDate();
                    if (createdDate.isAfter(date)) return false;
                    if (p.retiredAt() != null) {
                        LocalDate retiredDate = p.retiredAt().atZoneSameInstant(zone).toLocalDate();
                        if (retiredDate.isBefore(date)) return false;
                    }
                    return true;
                })
                .toList();

        if (active.isEmpty()) return List.of();

        Map<UUID, OffsetDateTime> lastAny = new HashMap<>();
        jdbc.query("""
                select point_id, max(at)
                from fire_patrol_stops
                where farm_id = ? and point_id is not null
                group by point_id""",
                rs -> {
                    lastAny.put(rs.getObject(1, UUID.class), rs.getObject(2, OffsetDateTime.class));
                }, farmId);

        record StopVisit(OffsetDateTime at, Double distM, Double accuracyM) {}
        Map<UUID, List<StopVisit>> todayStops = new HashMap<>();
        jdbc.query("""
                select point_id, at, point_distance_m, accuracy_m
                from fire_patrol_stops
                where farm_id = ? and point_id is not null and at >= ? and at < ?
                order by at""",
                rs -> {
                    todayStops.computeIfAbsent(rs.getObject(1, UUID.class), k -> new ArrayList<>())
                            .add(new StopVisit(
                                    rs.getObject(2, OffsetDateTime.class),
                                    rs.getBigDecimal(3) == null ? null : rs.getBigDecimal(3).doubleValue(),
                                    rs.getBigDecimal(4) == null ? null : rs.getBigDecimal(4).doubleValue()));
                }, farmId, startOfDay, startOfNextDay);

        List<PatrolPointVisitDto> out = new ArrayList<>();
        for (PointRow p : active) {
            List<StopVisit> visits = todayStops.getOrDefault(p.id(), List.of());
            OffsetDateTime visitedAt = visits.isEmpty() ? null : visits.get(0).at();
            boolean proven = visits.stream().anyMatch(v -> isProven(v.distM(), p.radiusM(), v.accuracyM()));
            out.add(new PatrolPointVisitDto(p.id(), p.name(), p.lat(), p.lon(), p.radiusM(),
                    visitedAt, proven, lastAny.get(p.id())));
        }
        out.sort(Comparator.comparing((PatrolPointVisitDto v) -> v.visitedAt() != null)
                .thenComparing(v -> v.name().toLowerCase(Locale.ROOT)));
        return out;
    }

    private static String normalizeName(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (name.isEmpty() || name.length() > 100) {
            throw new IllegalArgumentException("name must be 1 to 100 characters");
        }
        return name;
    }

    private static void validateCoords(Double lat, Double lon) {
        if (lat == null || lon == null || !Double.isFinite(lat) || !Double.isFinite(lon)
                || lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) {
            throw new IllegalArgumentException("invalid coordinates");
        }
    }

    private static void validateRadius(int radiusM) {
        if (radiusM < 10 || radiusM > 500) {
            throw new IllegalArgumentException("radiusM must be between 10 and 500");
        }
    }

    private static String blankToNull(String raw) {
        return raw == null || raw.isBlank() ? null : raw.strip();
    }
}
