package com.bumi.agropastura.iot;

import com.bumi.agropastura.ops.WorkerRun;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.entity.Device;
import com.bumi.agropastura.mapper.AnomalyAlertMapper;
import com.bumi.agropastura.service.AlertPlanApplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Warns when an animal leaves the paddock its herd is grazing. Stateless: everything is read from stored fixes.
 * An animal is armed once it was inside 3 fixes in a row (since the herd entered and since its last alert closed), so
 * a herd still walking over, or an alert a person has just resolved, raises nothing.
 */
@Slf4j
@Service
public class PaddockAlarmService {

    static final String CODE = "PADDOCK_EXIT";
    private static final int IN_A_ROW = 3;
    private static final Duration RECENT = Duration.ofMinutes(15);
    private static final double MIN_MARGIN_M = 5, MAX_ACCURACY_M = 100;

    private final JdbcTemplate jdbc;
    private final AnomalyAlertMapper alerts;
    private final AlertPlanApplier applier;
    private final TransactionTemplate tx;
    private final boolean enabled;

    public PaddockAlarmService(JdbcTemplate jdbc, AnomalyAlertMapper alerts, AlertPlanApplier applier,
                               PlatformTransactionManager transactions,
                               @Value("${bumi.jobs.enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.alerts = alerts;
        this.applier = applier;
        this.tx = new TransactionTemplate(transactions);
        this.enabled = enabled;
    }

    private record Animal(String tag, UUID groupId, boolean active) {}

    private record Paddock(UUID blockId, String name, Timestamp since) {}

    /** Checks the animal wearing this tracker after it sent fixes. Does nothing for other trackers. */
    public void evaluate(Device d, Instant now) {
        tx.executeWithoutResult(s -> jdbc.query("select target_id, lower(valid_during) from device_attachments"
                        + " where device_id = ? and target_type = 'animal' and valid_during @> ?::timestamptz",
                (rs, i) -> Map.entry(rs.getObject(1, UUID.class), rs.getTimestamp(2)), d.getId(), now.toString())
                .forEach(a -> check(d, a.getKey(), a.getValue(), now)));
    }

    private void check(Device d, UUID animalId, Timestamp attachedFrom, Instant now) {
        Animal animal = lock(animalId);   // one evaluation per animal at a time: never two alerts
        Paddock paddock = paddock(animal.groupId());
        AnomalyAlert live = live(d.getFarmId(), animalId);
        if (live != null && stale(live, animal, paddock)) {
            resolve(live, now);
            return;
        }
        if (!animal.active() || paddock == null) return;

        Timestamp since = since(d.getFarmId(), animalId, paddock, attachedFrom);
        var alarmCfg = com.bumi.agropastura.settings.RuntimeCalcConfig.parsePaddockAlarm(
                com.bumi.agropastura.settings.RuntimeCalcConfig.forFarm(
                        jdbc, "iot.paddock_alarm", now.atZone(java.time.ZoneOffset.UTC).toLocalDate(), d.getFarmId()).orElse(null));
        List<Boolean> inside = newest(d, paddock, since, now, alarmCfg);
        if (inside.size() < alarmCfg.consecutiveOutside()) return;
        boolean allOut = inside.stream().noneMatch(x -> x);
        boolean allIn = inside.stream().allMatch(x -> x);
        if (live != null && allIn) {
            resolve(live, now);
        } else if (live == null && allOut && armed(d, paddock, since, alarmCfg)) {
            AlertDraft draft = new AlertDraft(CODE, AlertDraft.WARNING,
                    "Animal " + animal.tag() + " has left paddock " + paddock.name(),
                    Map.of("animalId", animalId.toString(), "animalTag", animal.tag(),
                            "groupId", animal.groupId().toString(), "blockId", paddock.blockId().toString(),
                            "paddockName", paddock.name()));
            apply(d.getFarmId(), animalId, List.of(), List.of(draft), now);
        }
    }

    /** Closes alerts whose reason is gone even though the collar says nothing. */
    @Scheduled(fixedDelayString = "PT5M")
    void scheduled() {
        if (enabled) sweep();
    }

    void sweep() {
        Instant now = Instant.now();
        for (AnomalyAlert alert : alerts.selectList(new LambdaQueryWrapper<AnomalyAlert>()
                .eq(AnomalyAlert::getCode, CODE)
                .in(AnomalyAlert::getStatus, AlertLifecycle.OPEN, AlertLifecycle.ACKNOWLEDGED))) {
            try {
                tx.executeWithoutResult(s -> {
                    UUID animalId = UUID.fromString(String.valueOf(alert.getDetails().get("animalId")));
                    Animal animal = lock(animalId);
                    boolean collared = jdbc.queryForObject("select count(*) from device_attachments where farm_id = ?"
                                    + " and target_type = 'animal' and target_id = ? and valid_during @> ?::timestamptz",
                            Integer.class, alert.getFarmId(), animalId, now.toString()) > 0;
                    AnomalyAlert live = live(alert.getFarmId(), animalId);
                    if (live != null && (!collared || stale(live, animal, paddock(animal.groupId())))) resolve(live, now);
                });
            } catch (RuntimeException e) {
                WorkerRun.failed(e);
                log.warn("paddock sweep failed for alert {}", alert.getId(), e);
            }
        }
    }

    private Animal lock(UUID animalId) {
        return jdbc.queryForObject("select tag, group_id, status from lvs_animals where id = ? for update",
                (rs, i) -> new Animal(rs.getString(1), rs.getObject(2, UUID.class), "active".equals(rs.getString(3))),
                animalId);
    }

    /** The block the group is grazing now, if it has a current map shape. */
    private Paddock paddock(UUID groupId) {
        return jdbc.query("""
                select g.block_id, b.name, g.created_at from lvs_grazing g join blocks b on b.id = g.block_id
                where g.group_id = ? and g.exited_on is null and exists (select 1 from spatial_feature_versions f
                      where f.subject_type = 'block' and f.subject_id = g.block_id and f.is_current)""",
                (rs, i) -> new Paddock(rs.getObject(1, UUID.class), rs.getString(2), rs.getTimestamp(3)), groupId)
                .stream().findFirst().orElse(null);
    }

    private static boolean stale(AnomalyAlert live, Animal animal, Paddock paddock) {
        return !animal.active() || paddock == null
                || !Objects.equals(live.getDetails().get("blockId"), paddock.blockId().toString())
                || !Objects.equals(live.getDetails().get("groupId"), animal.groupId().toString());
    }

    /** Fixes before this moment say nothing: an earlier paddock or animal, or an alert already closed. */
    private Timestamp since(UUID farmId, UUID animalId, Paddock paddock, Timestamp attachedFrom) {
        Timestamp resolved = jdbc.queryForObject("select max(resolved_at) from anomaly_alerts where dedup_key = ?",
                Timestamp.class, key(farmId, animalId));
        Timestamp since = paddock.since().after(attachedFrom) ? paddock.since() : attachedFrom;
        return resolved != null && resolved.after(since) ? resolved : since;
    }

    /** Every usable fix since then, with whether it is in the paddock. Parameters: margin, block, device, since, accuracy. */
    private static final String FIXES = """
            select p.ts, ST_Distance(f.geom::geography, ST_SetSRID(ST_MakePoint(p.lon, p.lat), 4326)::geography)
                          <= greatest(coalesce(p.accuracy_m, 0), ?) as inside
            from device_positions p
            join spatial_feature_versions f on f.subject_type = 'block' and f.subject_id = ? and f.is_current
            where p.device_id = ? and p.ts > ? and (p.accuracy_m is null or p.accuracy_m <= ?)""";

    /** Inside flags of the newest fixes, leaving out any outside the configured time window. */
    private List<Boolean> newest(Device d, Paddock paddock, Timestamp since, Instant now,
                                 com.bumi.agropastura.settings.RuntimeCalcConfig.PaddockAlarmConfig cfg) {
        Duration window = Duration.ofMinutes(cfg.windowMinutes());
        return jdbc.query(FIXES + " order by p.ts desc limit " + cfg.consecutiveOutside(),
                        (rs, i) -> Map.entry(rs.getTimestamp(1).toInstant(), rs.getBoolean(2)),
                        cfg.minMarginM(), paddock.blockId(), d.getId(), since, cfg.maxAccuracyM())
                .stream().filter(f -> Duration.between(f.getKey(), now).compareTo(window) <= 0)
                .map(Map.Entry::getValue).toList();
    }

    /** Has the animal ever been seen three times in a row inside? Looks at all of them, however long the upload. */
    private boolean armed(Device d, Paddock paddock, Timestamp since,
                          com.bumi.agropastura.settings.RuntimeCalcConfig.PaddockAlarmConfig cfg) {
        return jdbc.queryForObject("select exists (select 1 from (select inside, lag(inside, 1) over w as b, "
                        + "lag(inside, 2) over w as c from (" + FIXES + ") x window w as (order by ts)) y "
                        + "where inside and b and c)", Boolean.class,
                cfg.minMarginM(), paddock.blockId(), d.getId(), since, cfg.maxAccuracyM());
    }

    private static String key(UUID farmId, UUID animalId) {
        return farmId + ":" + CODE + ":" + animalId;
    }

    private AnomalyAlert live(UUID farmId, UUID animalId) {
        return alerts.selectOne(new LambdaQueryWrapper<AnomalyAlert>()
                .eq(AnomalyAlert::getDedupKey, key(farmId, animalId))
                .in(AnomalyAlert::getStatus, AlertLifecycle.OPEN, AlertLifecycle.ACKNOWLEDGED));
    }

    private void resolve(AnomalyAlert live, Instant now) {
        apply(live.getFarmId(), UUID.fromString(String.valueOf(live.getDetails().get("animalId"))),
                List.of(new AlertLifecycle.LiveAlert(live.getId(), CODE, live.getSeverity(), live.getStatus())),
                List.of(), now);
    }

    private void apply(UUID farmId, UUID animalId, List<AlertLifecycle.LiveAlert> current, List<AlertDraft> fired,
                       Instant now) {
        ZoneId zone = ZoneId.of(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId));
        applier.apply(farmId, null, LocalDate.ofInstant(now, zone), null, AlertLifecycle.plan(current, fired, true),
                code -> key(farmId, animalId));
    }
}
