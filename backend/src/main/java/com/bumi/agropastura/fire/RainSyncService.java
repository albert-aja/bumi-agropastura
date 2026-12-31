package com.bumi.agropastura.fire;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.fire.DryDayCounter.DryDays;
import com.bumi.agropastura.mapper.AnomalyAlertMapper;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.service.AlertPlanApplier;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Stores each farm's daily rain and raises the dry-spell alert. */
@Service
@RequiredArgsConstructor
public class RainSyncService {

    static final String CODE = "FIRE_DRY_SPELL";
    private static final int BACKFILL_DAYS = 60;
    private static final int MIN_DAYS = 3;

    private final RainHistoryClient client;
    private final FarmMapper farms;
    private final AnomalyAlertMapper alerts;
    private final AlertPlanApplier applier;
    private final FireSettingsService settings;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;

    /**
     * Releases DB connections before the external Open-Meteo HTTP call, then acquires the
     * per-farm advisory lock only for the brief write transaction persisting rain days and alerts.
     */
    public void sync(UUID farmId) {
        Farm farm = farms.selectById(farmId);
        if (farm == null) return;
        Map<LocalDate, Double> fetched = fetchExternal(farm);
        tx.executeWithoutResult(status -> {
            // one instance at a time per farm, so an alert is never raised twice
            jdbc.query("select pg_advisory_xact_lock(hashtext(?))", rs -> { }, CODE + farmId);
            if (fetched != null) {
                fetched.forEach((date, mm) -> jdbc.update(
                        "insert into fire_rain_days (farm_id, rain_date, rain_mm) values (?, ?::date, ?)"
                                + " on conflict (farm_id, rain_date) do update set rain_mm = excluded.rain_mm,"
                                + " fetched_at = now()", farm.getId(), date.toString(), mm));
            }
            alert(farm);
        });
    }

    /** Settings changed: raise or resolve the dry-spell alert against the new levels without fetching. */
    @Transactional
    public void reevaluateAlert(UUID farmId) {
        Farm farm = farms.selectById(farmId);
        if (farm == null) return;
        jdbc.query("select pg_advisory_xact_lock(hashtext(?))", rs -> { }, CODE + farmId);
        alert(farm);
    }

    public DryDays dryDays(UUID farmId) {
        Farm farm = farms.selectById(farmId);
        FireSettingsService.FireSettings levels = settings.forFarm(farmId);
        Map<LocalDate, Double> rain = new HashMap<>();
        // a measured reading only ever makes a day wetter than the weather model says
        jdbc.query("select rain_date, rain_mm from fire_rain_days where farm_id = ?"
                        + " union all select reading_date, rainfall_mm from field_readings where farm_id = ?"
                        + " and is_current and rainfall_quality = 'measured' and rainfall_source <> 'simulated'",
                rs -> {
                    rain.merge(rs.getObject(1, LocalDate.class), rs.getDouble(2), Math::max);
                }, farmId, farmId);
        LocalDate today = today(farm);
        var cfg = com.bumi.agropastura.settings.RuntimeCalcConfig.parseDryDay(
                com.bumi.agropastura.settings.RuntimeCalcConfig.forFarm(jdbc, "fire.dry_day", today, farmId).orElse(null));
        return DryDayCounter.count(today, rain, levels.watchDays(), levels.highDays(), cfg.wetDayMm());
    }

    private LocalDate today(Farm farm) {
        return LocalDate.now(clock.withZone(ZoneId.of(farm.getTimezone())));
    }

    private Map<LocalDate, Double> fetchExternal(Farm farm) {
        if (farm.getLatitude() == null || farm.getLongitude() == null) return null;
        LocalDate today = today(farm);
        LocalDate last = jdbc.queryForObject("select max(rain_date) from fire_rain_days where farm_id = ?",
                LocalDate.class, farm.getId());
        if (last != null && !last.isBefore(today.minusDays(1))) return null;
        int past = last == null ? BACKFILL_DAYS
                : (int) Math.min(BACKFILL_DAYS, Math.max(MIN_DAYS, ChronoUnit.DAYS.between(last, today) + 1));
        return client.daily(farm.getLatitude().doubleValue(), farm.getLongitude().doubleValue(),
                ZoneId.of(farm.getTimezone()), past);
    }

    private void alert(Farm farm) {
        DryDays dry = dryDays(farm.getId());
        boolean high = "high".equals(dry.level());
        // missing data says nothing about rain, so it neither raises nor resolves
        if (!high && dry.atLeast()) return;
        String dedupKey = farm.getId() + ":" + CODE;
        AnomalyAlert live = alerts.selectOne(new LambdaQueryWrapper<AnomalyAlert>()
                .eq(AnomalyAlert::getDedupKey, dedupKey)
                .in(AnomalyAlert::getStatus, AlertLifecycle.OPEN, AlertLifecycle.ACKNOWLEDGED));
        LocalDate today = today(farm);
        if (live == null && !high) return;
        if (live != null && high && live.getLastSeenDate().equals(today)) return;
        String spellStart = today.minusDays(dry.days()).toString();
        if (live == null && jdbc.queryForObject("select count(*) from anomaly_alerts where dedup_key = ?"
                + " and details->>'spellStart' = ?", Integer.class, dedupKey, spellStart) > 0) {
            return;
        }
        List<AlertDraft> fired = high ? List.of(new AlertDraft(CODE, AlertDraft.WARNING,
                "No rain for " + dry.days() + " days: high fire risk",
                Map.of("days", dry.days(), "spellStart", spellStart))) : List.of();
        List<AlertLifecycle.LiveAlert> current = live == null ? List.of()
                : List.of(new AlertLifecycle.LiveAlert(live.getId(), CODE, live.getSeverity(), live.getStatus()));
        applier.apply(farm.getId(), null, today, null, AlertLifecycle.plan(current, fired, true), code -> dedupKey);
    }
}
