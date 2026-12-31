package com.bumi.agropastura.fire;

import com.bumi.agropastura.ops.WorkerRun;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.mapper.AnomalyAlertMapper;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.service.AlertPlanApplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Stores hot spots near each farm and raises an alert when new ones appear. */
@Service
public class HotspotSyncService {

    static final String CODE = "FIRE_HOTSPOT";
    private static final List<String> SOURCES =
            List.of("VIIRS_SNPP_NRT", "VIIRS_NOAA20_NRT", "VIIRS_NOAA21_NRT");
    private static final int DAYS = 2;
    private static final double CLOSER_KM = 2;

    private final FirmsClient client;
    private final FarmMapper farms;
    private final AnomalyAlertMapper alerts;
    private final AlertPlanApplier applier;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final FireSettingsService settings;
    private final DomainEventPublisher events;

    HotspotSyncService(FirmsClient client, FarmMapper farms, AnomalyAlertMapper alerts, AlertPlanApplier applier,
                       JdbcTemplate jdbc, TransactionTemplate tx, Clock clock, FireSettingsService settings,
                       DomainEventPublisher events) {
        this.client = client;
        this.farms = farms;
        this.alerts = alerts;
        this.applier = applier;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.settings = settings;
        this.events = events;
    }

    public void sync(UUID farmId) {
        Farm farm = farms.selectById(farmId);
        if (farm.getLatitude() == null || farm.getLongitude() == null) {
            status(farmId, "skipped_no_coords", null);
            return;
        }
        if (!client.configured()) {
            status(farmId, "skipped_no_key", null);
            return;
        }
        double radiusKm = settings.forFarm(farmId).radiusKm();
        double lat = farm.getLatitude().doubleValue(), lon = farm.getLongitude().doubleValue();
        List<FirmsClient.Detection> detections = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        double[] box = Geo.bbox(lat, lon, radiusKm);
        for (String source : SOURCES) { // network first, so no database transaction waits on NASA
            try {
                detections.addAll(client.area(source, box, DAYS));
            } catch (IllegalStateException e) {
                WorkerRun.failed(e);
                failures.add(source + " " + e.getMessage());
            }
        }
        String error = failures.isEmpty() ? null : String.join("; ", failures);
        if (failures.size() == SOURCES.size()) {
            status(farmId, "failed", error);
            return;
        }
        tx.executeWithoutResult(s -> store(farm, lat, lon, radiusKm, detections, error));
    }

    private void store(Farm farm, double lat, double lon, double radiusKm, List<FirmsClient.Detection> detections,
                       String error) {
        jdbc.query("select pg_advisory_xact_lock(hashtext(?))", rs -> { }, CODE + farm.getId());
        OffsetDateTime now = OffsetDateTime.now(clock);
        List<Found> fresh = new ArrayList<>();
        for (FirmsClient.Detection d : detections) {
            double km = Geo.distanceKm(lat, lon, d.lat(), d.lon());
            if (km > radiusKm) continue;
            String bearing = Geo.bearing8(lat, lon, d.lat(), d.lon());
            List<UUID> added = jdbc.query("insert into fire_hotspots (farm_id, source, acquired_at, latitude,"
                            + " longitude, confidence, frp, distance_km, bearing, created_at)"
                            + " values (?,?,?,?,?,?,?,?,?,?) on conflict do nothing returning id",
                    (rs, i) -> rs.getObject(1, UUID.class),
                    farm.getId(), d.source(), d.acquiredAt(), d.lat(), d.lon(), d.confidence(), d.frp(), km, bearing,
                    now);
            if (!added.isEmpty() && !"low".equals(d.confidence())) {
                fresh.add(new Found(added.get(0), d.acquiredAt(), km, bearing));
            }
        }
        if (!fresh.isEmpty()) alert(farm, radiusKm, fresh);
        // a partial answer is still an answer: it moves last_fetched_at but says that a feed failed
        status(farm.getId(), error == null ? "ok" : "failed", error, true);
    }

    private record Nearest(int count, double km, String bearing) {
    }

    private record Found(UUID id, OffsetDateTime acquiredAt, double km, String bearing) {
    }

    /**
     * One alert per farm per day; later detections that day only update it. Count and nearest come from every
     * hot spot first seen today, so a later, farther one never replaces a nearer one.
     */
    private void alert(Farm farm, double radiusKm, List<Found> fresh) {
        ZoneId zone = ZoneId.of(farm.getTimezone());
        LocalDate today = LocalDate.now(clock.withZone(zone));
        String dedupKey = farm.getId() + ":" + CODE + ":" + today;
        AnomalyAlert existing = alerts.selectOne(new LambdaQueryWrapper<AnomalyAlert>()
                .eq(AnomalyAlert::getDedupKey, dedupKey).last("limit 1"));
        Nearest nearest = jdbc.queryForObject("select count(*) over (), distance_km, bearing from fire_hotspots"
                        + " where farm_id = ? and confidence <> 'low' and distance_km <= ? and created_at >= ? and created_at < ?"
                        + " order by distance_km limit 1",
                (rs, i) -> new Nearest(rs.getInt(1), rs.getDouble(2), rs.getString(3)), farm.getId(), radiusKm,
                today.atStartOfDay(zone).toOffsetDateTime(), today.plusDays(1).atStartOfDay(zone).toOffsetDateTime());
        // a resolved alert stays resolved today, but a much closer hot spot still sends a message
        message(farm, today, nearest.count(), fresh);
        if (existing != null && AlertLifecycle.RESOLVED.equals(existing.getStatus())) return;
        long km = Math.round(nearest.km());
        AlertDraft draft = new AlertDraft(CODE, AlertDraft.CRITICAL,
                "Satellite hot spot near the farm: " + km + " km " + nearest.bearing() + " (not a confirmed fire)",
                Map.of("count", nearest.count(), "nearestKm", km, "bearing", nearest.bearing()));
        List<AlertLifecycle.LiveAlert> live = existing == null ? List.of() : List.of(new AlertLifecycle.LiveAlert(
                existing.getId(), CODE, existing.getSeverity(), existing.getStatus()));
        applier.apply(farm.getId(), null, today, null, AlertLifecycle.plan(live, List.of(draft), true),
                code -> dedupKey);
    }

    /**
     * One message per farm per day, plus another only when a new hot spot is at least 2 km closer than the
     * nearest one already sent. Hot spots seen more than 24 hours ago still raise the alert but send nothing.
     */
    private void message(Farm farm, LocalDate today, int count, List<Found> fresh) {
        OffsetDateTime cutoff = OffsetDateTime.now(clock).minusHours(24);
        Found nearest = fresh.stream().filter(f -> !f.acquiredAt().isBefore(cutoff))
                .min(Comparator.comparingDouble(Found::km)).orElse(null);
        if (nearest == null) return;
        Double sentKm = jdbc.queryForObject("select min((payload->>'km')::double precision) from domain_events_outbox"
                        + " where farm_id = ? and event_type = ? and payload->>'day' = ?",
                Double.class, farm.getId(), DomainEventPublisher.FIRE_HOTSPOT_FOUND, today.toString());
        if (sentKm != null && nearest.km() > sentKm - CLOSER_KM) return;
        events.publish(farm.getId(), DomainEventPublisher.FIRE_HOTSPOT_FOUND, "fire_hotspot", nearest.id(), Map.of(
                "seenAt", nearest.acquiredAt().toString(), "km", nearest.km(), "bearing", nearest.bearing(),
                "count", count, "day", today.toString()));
    }

    private void status(UUID farmId, String status, String error) {
        status(farmId, status, error, false);
    }

    private void status(UUID farmId, String status, String error, boolean fetched) {
        jdbc.update("insert into fire_sync_status (farm_id, last_fetched_at, last_status, last_error, updated_at)"
                        + " values (?, case when ? then ?::timestamptz end, ?, ?, ?) on conflict (farm_id) do update set"
                        + " last_fetched_at = coalesce(excluded.last_fetched_at, fire_sync_status.last_fetched_at),"
                        + " last_status = excluded.last_status, last_error = excluded.last_error,"
                        + " updated_at = excluded.updated_at",
                farmId, fetched, OffsetDateTime.now(clock), status, error, OffsetDateTime.now(clock));
    }
}
