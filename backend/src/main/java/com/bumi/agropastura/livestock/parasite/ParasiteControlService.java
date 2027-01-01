package com.bumi.agropastura.livestock.parasite;

import com.bumi.agropastura.cropprotection.CropProtectionDtos.RotationCheckDto;
import com.bumi.agropastura.cropprotection.ResistanceRotationMath;
import com.bumi.agropastura.cropprotection.ResistanceRotationService;
import com.bumi.agropastura.health.HealthDtos.VetFollowUpDto;
import com.bumi.agropastura.health.VetFollowUpService;
import com.bumi.agropastura.livestock.parasite.ParasiteControlDtos.*;
import com.bumi.agropastura.livestock.parasite.ParasiteControlMath.IntervalEvaluation;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Advisory Livestock Parasite Control V1 service.
 * Evaluates interval-based antiparasitic rules, surfaces HealthService/VetFollowUpService follow-up due cues,
 * and attaches mode-of-action rotation hints reusing ResistanceRotationService.
 * Never mutates historical rows and never triggers automatic treatments.
 */
@Service
@RequiredArgsConstructor
public class ParasiteControlService {

    private static final int FOLLOW_UP_HORIZON_DAYS = 14;

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final VetFollowUpService followUps;
    private final ResistanceRotationService rotation;

    private record HerdRow(UUID id, String code, String name) {
    }

    private record ScheduleRow(UUID id, UUID groupId, boolean enabled, Integer intervalDays,
                               int dueSoonDays, String targetNote, UUID createdBy, OffsetDateTime createdAt) {
    }

    private record EventRow(String cueKey, String action, LocalDate deferUntil, String reason,
                            OffsetDateTime createdAt) {
    }

    public ZoneId farmZone(UUID farmId) {
        String tz = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        return ZoneId.of(tz);
    }

    public LocalDate today(UUID farmId) {
        return LocalDate.ofInstant(clock.instant(), farmZone(farmId));
    }

    public List<ScheduleDto> listSchedules(UUID farmId) {
        String sql = "select distinct on (s.group_id)"
                + " s.id, s.group_id, g.code, g.name, s.enabled, s.interval_days,"
                + " s.due_soon_days, s.target_note, s.created_by, s.created_at"
                + " from lvs_parasite_schedules s"
                + " join animal_groups g on g.id = s.group_id and g.farm_id = s.farm_id"
                + " where s.farm_id = ?"
                + " order by s.group_id, s.created_at desc, s.id desc";
        return jdbc.query(sql, (rs, i) -> new ScheduleDto(
                rs.getObject("id", UUID.class),
                rs.getObject("group_id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getBoolean("enabled"),
                rs.getObject("interval_days", Integer.class),
                rs.getInt("due_soon_days"),
                rs.getString("target_note"),
                rs.getObject("created_by", UUID.class),
                rs.getObject("created_at", OffsetDateTime.class)), farmId);
    }

    @Transactional
    public ScheduleDto saveSchedule(UUID farmId, UUID userId, ScheduleRequest req) {
        HerdRow herd = requireHerd(farmId, req.groupId());
        if (req.enabled() && req.intervalDays() == null) {
            throw new IllegalArgumentException("intervalDays is required when schedule is enabled");
        }
        int dueSoon = req.dueSoonDays() == null ? ParasiteControlMath.DEFAULT_DUE_SOON_DAYS : req.dueSoonDays();
        String note = blankToNull(req.targetNote());
        jdbc.update("insert into lvs_parasite_schedules"
                        + " (id, farm_id, group_id, enabled, interval_days, due_soon_days, target_note, created_by)"
                        + " values (?,?,?,?,?,?,?,?)",
                req.id(), farmId, req.groupId(), req.enabled(),
                req.enabled() ? req.intervalDays() : null,
                dueSoon, note, userId);
        return jdbc.queryForObject(
                "select id, group_id, enabled, interval_days, due_soon_days, target_note, created_by, created_at"
                        + " from lvs_parasite_schedules where id = ?",
                (rs, i) -> new ScheduleDto(
                        rs.getObject("id", UUID.class),
                        rs.getObject("group_id", UUID.class),
                        herd.code(), herd.name(),
                        rs.getBoolean("enabled"),
                        rs.getObject("interval_days", Integer.class),
                        rs.getInt("due_soon_days"),
                        rs.getString("target_note"),
                        rs.getObject("created_by", UUID.class),
                        rs.getObject("created_at", OffsetDateTime.class)),
                req.id());
    }

    public List<CueEventDto> listCueEvents(UUID farmId, UUID groupId) {
        if (groupId != null) {
            return jdbc.query(
                    "select id, group_id, cue_key, action, defer_until, reason, acted_by, created_at"
                            + " from lvs_parasite_cue_events where farm_id = ? and group_id = ?"
                            + " order by created_at desc, id desc limit 200",
                    this::mapEvent, farmId, groupId);
        }
        return jdbc.query(
                "select id, group_id, cue_key, action, defer_until, reason, acted_by, created_at"
                        + " from lvs_parasite_cue_events where farm_id = ?"
                        + " order by created_at desc, id desc limit 200",
                this::mapEvent, farmId);
    }

    @Transactional
    public CueEventDto recordAction(UUID farmId, UUID userId, String action, CueEventRequest req) {
        requireHerd(farmId, req.groupId());
        if ("defer".equals(action) && req.deferUntil() == null) {
            throw new IllegalArgumentException("deferUntil is required when deferring a cue");
        }
        if ("acknowledge".equals(action) && req.deferUntil() != null) {
            throw new IllegalArgumentException("deferUntil must be null when acknowledging a cue");
        }
        LocalDate today = today(farmId);
        if ("defer".equals(action) && req.deferUntil().isBefore(today)) {
            throw new IllegalArgumentException("deferUntil cannot be before today in farm timezone");
        }
        jdbc.update("insert into lvs_parasite_cue_events"
                        + " (id, farm_id, group_id, cue_key, action, defer_until, reason, acted_by)"
                        + " values (?,?,?,?,?,?,?,?)",
                req.id(), farmId, req.groupId(), req.cueKey().trim(), action,
                req.deferUntil() == null ? null : Date.valueOf(req.deferUntil()),
                req.reason().trim(), userId);
        return jdbc.queryForObject(
                "select id, group_id, cue_key, action, defer_until, reason, acted_by, created_at"
                        + " from lvs_parasite_cue_events where id = ?",
                this::mapEvent, req.id());
    }

    public CueListDto evaluate(UUID farmId) {
        ZoneId zone = farmZone(farmId);
        LocalDate today = LocalDate.ofInstant(clock.instant(), zone);

        List<HerdRow> herds = jdbc.query(
                "select id, code, name from animal_groups where farm_id = ? order by code asc, name asc, id asc",
                (rs, i) -> new HerdRow(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name")),
                farmId);

        Map<UUID, ScheduleRow> schedules = new HashMap<>();
        jdbc.query("select distinct on (group_id)"
                        + " id, group_id, enabled, interval_days, due_soon_days, target_note, created_by, created_at"
                        + " from lvs_parasite_schedules where farm_id = ?"
                        + " order by group_id, created_at desc, id desc",
                rs -> {
                    UUID gid = rs.getObject("group_id", UUID.class);
                    schedules.put(gid, new ScheduleRow(
                            rs.getObject("id", UUID.class), gid, rs.getBoolean("enabled"),
                            rs.getObject("interval_days", Integer.class), rs.getInt("due_soon_days"),
                            rs.getString("target_note"), rs.getObject("created_by", UUID.class),
                            rs.getObject("created_at", OffsetDateTime.class)));
                }, farmId);

        Map<UUID, LocalDate> lastTreatments = new HashMap<>();
        jdbc.query("select e.group_id, max((e.observed_at at time zone f.timezone)::date) as last_date"
                        + " from livestock_events e"
                        + " join farms f on f.id = e.farm_id"
                        + " where e.farm_id = ? and e.event_type = 'treatment' and e.group_id is not null"
                        + " group by e.group_id",
                rs -> {
                    Date d = rs.getDate("last_date");
                    if (d != null) {
                        lastTreatments.put(rs.getObject("group_id", UUID.class), d.toLocalDate());
                    }
                }, farmId);

        Map<String, EventRow> latestEvents = new HashMap<>();
        jdbc.query("select distinct on (cue_key) cue_key, action, defer_until, reason, created_at"
                        + " from lvs_parasite_cue_events where farm_id = ?"
                        + " order by cue_key, created_at desc, id desc",
                rs -> {
                    String key = rs.getString("cue_key");
                    Date def = rs.getDate("defer_until");
                    latestEvents.put(key, new EventRow(key, rs.getString("action"),
                            def == null ? null : def.toLocalDate(),
                            rs.getString("reason"), rs.getObject("created_at", OffsetDateTime.class)));
                }, farmId);

        Map<UUID, RotationHintDto> hints = new HashMap<>();
        List<CueRowDto> cues = new ArrayList<>();

        for (HerdRow herd : herds) {
            ScheduleRow sched = schedules.get(herd.id());
            boolean enabled = sched != null && sched.enabled();
            Integer intervalDays = sched == null ? null : sched.intervalDays();
            int dueSoonDays = sched == null ? ParasiteControlMath.DEFAULT_DUE_SOON_DAYS : sched.dueSoonDays();
            String cueKey = ParasiteControlMath.intervalCueKey(farmId, herd.id());
            EventRow ev = latestEvents.get(cueKey);
            LocalDate deferUntil = (ev != null && "defer".equals(ev.action())) ? ev.deferUntil() : null;
            LocalDate lastDate = lastTreatments.get(herd.id());

            IntervalEvaluation eval = ParasiteControlMath.evaluateInterval(
                    enabled, intervalDays, dueSoonDays, lastDate, today, deferUntil);
            RotationHintDto hint = rotationHint(farmId, herd.id());
            hints.put(herd.id(), hint);

            cues.add(new CueRowDto(
                    cueKey,
                    ParasiteControlMath.TYPE_INTERVAL,
                    eval.state(),
                    herd.id(),
                    herd.code(),
                    herd.name(),
                    null,
                    enabled ? intervalDays : null,
                    enabled ? dueSoonDays : null,
                    lastDate,
                    eval.nextDueDate(),
                    eval.daysUntilDue(),
                    eval.deferred(),
                    eval.deferred() ? deferUntil : null,
                    ev != null && "acknowledge".equals(ev.action()),
                    ev == null ? null : ev.action(),
                    ev == null ? null : ev.reason(),
                    hint,
                    sched == null ? null : sched.targetNote()));
        }

        // Surface HealthService / VetFollowUpService follow-up due cues (no new care-case table).
        for (VetFollowUpDto fu : followUps.open(farmId, today, FOLLOW_UP_HORIZON_DAYS)) {
            if (fu.groupId() == null) continue;
            String cueKey = ParasiteControlMath.followUpCueKey(farmId, fu.visitId());
            EventRow ev = latestEvents.get(cueKey);
            LocalDate deferUntil = (ev != null && "defer".equals(ev.action())) ? ev.deferUntil() : null;
            boolean deferred = deferUntil != null && !deferUntil.isBefore(today);
            String state = deferred ? ParasiteControlMath.STATE_DEFERRED : ParasiteControlMath.STATE_FOLLOW_UP_DUE;
            int daysUntil = (int) ChronoUnit.DAYS.between(today, fu.followUpDate());
            RotationHintDto hint = hints.computeIfAbsent(fu.groupId(), gid -> rotationHint(farmId, gid));
            cues.add(new CueRowDto(
                    cueKey,
                    ParasiteControlMath.TYPE_FOLLOW_UP,
                    state,
                    fu.groupId(),
                    fu.groupCode(),
                    fu.groupCode(),
                    fu.visitId(),
                    null,
                    null,
                    null,
                    fu.followUpDate(),
                    daysUntil,
                    deferred,
                    deferred ? deferUntil : null,
                    ev != null && "acknowledge".equals(ev.action()),
                    ev == null ? null : ev.action(),
                    ev == null ? null : ev.reason(),
                    hint,
                    fu.reason()));
        }

        cues.sort(Comparator.comparingInt((CueRowDto c) -> stateRank(c.state()))
                .thenComparing(CueRowDto::nextDueDate, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(CueRowDto::groupCode, Comparator.nullsLast(Comparator.naturalOrder())));

        return new CueListDto(today, zone.getId(), cues);
    }

    private RotationHintDto rotationHint(UUID farmId, UUID groupId) {
        RotationCheckDto check = rotation.previewForHerd(farmId, groupId, null);
        return new RotationHintDto(
                check.modeOfActionGroup(),
                check.consecutiveCount(),
                check.warned(),
                check.warned() ? ResistanceRotationMath.ALERT_CODE : null);
    }

    private HerdRow requireHerd(UUID farmId, UUID groupId) {
        List<HerdRow> rows = jdbc.query(
                "select id, code, name from animal_groups where farm_id = ? and id = ?",
                (rs, i) -> new HerdRow(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name")),
                farmId, groupId);
        if (rows.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        return rows.get(0);
    }

    private CueEventDto mapEvent(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        Date def = rs.getDate("defer_until");
        return new CueEventDto(
                rs.getObject("id", UUID.class),
                rs.getObject("group_id", UUID.class),
                rs.getString("cue_key"),
                rs.getString("action"),
                def == null ? null : def.toLocalDate(),
                rs.getString("reason"),
                rs.getObject("acted_by", UUID.class),
                rs.getObject("created_at", OffsetDateTime.class));
    }

    private static int stateRank(String state) {
        return switch (state) {
            case ParasiteControlMath.STATE_OVERDUE -> 0;
            case ParasiteControlMath.STATE_FOLLOW_UP_DUE -> 1;
            case ParasiteControlMath.STATE_DUE_SOON -> 2;
            case ParasiteControlMath.STATE_DEFERRED -> 3;
            case ParasiteControlMath.STATE_ON_TRACK -> 4;
            default -> 5;
        };
    }

    private static String blankToNull(String s) {
        if (s == null) return null;
        String trimmed = s.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
