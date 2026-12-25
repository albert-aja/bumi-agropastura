package com.bumi.agropastura.fire;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.AnomalyAlertMapper;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.service.AlertPlanApplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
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

    private final FirmsClient client;
    private final FarmMapper farms;
    private final AnomalyAlertMapper alerts;
    private final AlertPlanApplier applier;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final double radiusKm;

    HotspotSyncService(FirmsClient client, FarmMapper farms, AnomalyAlertMapper alerts, AlertPlanApplier applier,
                       JdbcTemplate jdbc, TransactionTemplate tx, Clock clock,
                       @Value("${bumi.fire.radius-km:10}") double radiusKm) {
        this.client = client;
        this.farms = farms;
        this.alerts = alerts;
        this.applier = applier;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.radiusKm = radiusKm;
    }

    private record Found(FirmsClient.Detection d, double km, String bearing) {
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
        double lat = farm.getLatitude().doubleValue(), lon = farm.getLongitude().doubleValue();
        List<FirmsClient.Detection> detections = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        double[] box = Geo.bbox(lat, lon, radiusKm);
        for (String source : SOURCES) { // network first, so no database transaction waits on NASA
            try {
                detections.addAll(client.area(source, box, DAYS));
            } catch (IllegalStateException e) {
                failures.add(source + " " + e.getMessage());
            }
        }
        String error = failures.isEmpty() ? null : String.join("; ", failures);
        if (failures.size() == SOURCES.size()) {
            status(farmId, "failed", error);
            return;
        }
        tx.executeWithoutResult(s -> store(farm, lat, lon, detections, error));
    }

    private void store(Farm farm, double lat, double lon, List<FirmsClient.Detection> detections,
                       String error) {
        jdbc.query("select pg_advisory_xact_lock(hashtext(?))", rs -> { }, CODE + farm.getId());
        List<Found> fresh = new ArrayList<>();
        for (FirmsClient.Detection d : detections) {
            double km = Geo.distanceKm(lat, lon, d.lat(), d.lon());
            if (km > radiusKm) continue;
            String bearing = Geo.bearing8(lat, lon, d.lat(), d.lon());
            int added = jdbc.update("insert into fire_hotspots (farm_id, source, acquired_at, latitude, longitude,"
                            + " confidence, frp, distance_km, bearing) values (?,?,?,?,?,?,?,?,?)"
                            + " on conflict do nothing",
                    farm.getId(), d.source(), d.acquiredAt(), d.lat(), d.lon(), d.confidence(), d.frp(), km, bearing);
            if (added == 1 && !"low".equals(d.confidence())) fresh.add(new Found(d, km, bearing));
        }
        if (!fresh.isEmpty()) alert(farm, fresh);
        // a partial answer is still an answer: it moves last_fetched_at but says that a feed failed
        status(farm.getId(), error == null ? "ok" : "failed", error, true);
    }

    /** One alert per farm per day; later detections that day only update it. */
    private void alert(Farm farm, List<Found> fresh) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(farm.getTimezone())));
        String dedupKey = farm.getId() + ":" + CODE + ":" + today;
        AnomalyAlert existing = alerts.selectOne(new LambdaQueryWrapper<AnomalyAlert>()
                .eq(AnomalyAlert::getDedupKey, dedupKey).last("limit 1"));
        if (existing != null && AlertLifecycle.RESOLVED.equals(existing.getStatus())) return;
        Found nearest = fresh.stream().min((a, b) -> Double.compare(a.km(), b.km())).orElseThrow();
        long km = Math.round(nearest.km());
        AlertDraft draft = new AlertDraft(CODE, AlertDraft.CRITICAL,
                "Satellite hot spot near the farm: " + km + " km " + nearest.bearing() + " (not a confirmed fire)",
                Map.of("count", fresh.size(), "nearestKm", km, "bearing", nearest.bearing()));
        List<AlertLifecycle.LiveAlert> live = existing == null ? List.of() : List.of(new AlertLifecycle.LiveAlert(
                existing.getId(), CODE, existing.getSeverity(), existing.getStatus()));
        applier.apply(farm.getId(), null, today, null, AlertLifecycle.plan(live, List.of(draft), true),
                code -> dedupKey);
    }

    private void status(UUID farmId, String status, String error) {
        status(farmId, status, error, false);
    }

    private void status(UUID farmId, String status, String error, boolean fetched) {
        jdbc.update("insert into fire_sync_status (farm_id, last_fetched_at, last_status, last_error)"
                        + " values (?, case when ? then now() end, ?, ?) on conflict (farm_id) do update set"
                        + " last_fetched_at = coalesce(excluded.last_fetched_at, fire_sync_status.last_fetched_at),"
                        + " last_status = excluded.last_status, last_error = excluded.last_error, updated_at = now()",
                farmId, fetched, status, error);
    }
}
