package com.bumi.agropastura.company;

import com.bumi.agropastura.ops.WorkerRun;
import com.bumi.agropastura.company.DigestDtos.*;
import com.bumi.agropastura.company.DigestExportBuilder.DigestLine;
import com.bumi.agropastura.company.DigestExportBuilder.DigestPayload;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

/**
 * Advisory scheduled CSV/PDF email digest management and delivery runner.
 * Strictly read-only summary data; zero automated purchasing, work-order execution, or actuation.
 */
@Service
@RequiredArgsConstructor
public class OrgDigestService {

    private static final Logger log = LoggerFactory.getLogger(OrgDigestService.class);

    private final JdbcTemplate jdbc;
    private final ModuleConfigService modules;
    private final DigestMailSender mailSender;
    private final Clock clock;

    public List<DigestScheduleDto> list(UUID userId, UUID orgId) {
        requireOrgManager(userId, orgId);
        return jdbc.query("""
                select s.*, f.name as farm_name,
                       (select d.status from org_digest_deliveries d
                         where d.schedule_id = s.id
                         order by d.sent_at desc, d.id desc limit 1) as last_delivery_status
                  from org_digest_schedules s
                  left join farms f on f.id = s.farm_id
                 where s.organization_id = ?
                 order by s.created_at desc, s.name asc
                """, this::mapSchedule, orgId);
    }

    @Transactional
    public DigestScheduleDto create(UUID userId, UUID orgId, CreateDigestScheduleRequest req) {
        requireOrgManager(userId, orgId);
        validateCadence(req.cadence(), req.dayOfWeek());
        if (req.farmId() != null) {
            verifyFarmInOrg(orgId, req.farmId());
        }
        String name = req.name().trim();
        if (name.isEmpty()) throw new IllegalArgumentException("schedule name must not be blank");
        String[] emails = normalizeEmails(req.recipientEmails());
        boolean enabled = req.enabled() == null || req.enabled();

        UUID id = jdbc.queryForObject("""
                insert into org_digest_schedules
                    (organization_id, farm_id, name, format, cadence, send_hour_local, day_of_week,
                     recipient_emails, enabled, created_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                returning id
                """, UUID.class,
                orgId, req.farmId(), name, req.format(), req.cadence(),
                req.sendHourLocal(), "daily".equals(req.cadence()) ? null : req.dayOfWeek(),
                emails, enabled, userId);
        return getById(orgId, id);
    }

    @Transactional
    public DigestScheduleDto update(UUID userId, UUID orgId, UUID scheduleId, UpdateDigestScheduleRequest req) {
        requireOrgManager(userId, orgId);
        DigestScheduleDto current = getById(orgId, scheduleId);
        String name = req.name() == null ? current.name() : req.name().trim();
        if (name.isEmpty()) throw new IllegalArgumentException("schedule name must not be blank");
        String format = req.format() == null ? current.format() : req.format();
        String cadence = req.cadence() == null ? current.cadence() : req.cadence();
        short sendHour = req.sendHourLocal() == null ? current.sendHourLocal() : req.sendHourLocal();
        Short dayOfWeek = req.dayOfWeek() != null ? req.dayOfWeek() : ("daily".equals(cadence) ? null : current.dayOfWeek());
        validateCadence(cadence, dayOfWeek);
        String[] emails = req.recipientEmails() == null
                ? current.recipientEmails().toArray(String[]::new)
                : normalizeEmails(req.recipientEmails());
        boolean enabled = req.enabled() == null ? current.enabled() : req.enabled();

        jdbc.update("""
                update org_digest_schedules
                   set name = ?, format = ?, cadence = ?, send_hour_local = ?, day_of_week = ?,
                       recipient_emails = ?, enabled = ?
                 where id = ? and organization_id = ?
                """, name, format, cadence, sendHour, dayOfWeek, emails, enabled, scheduleId, orgId);
        return getById(orgId, scheduleId);
    }

    @Transactional
    public void delete(UUID userId, UUID orgId, UUID scheduleId) {
        requireOrgManager(userId, orgId);
        int deleted = jdbc.update(
                "delete from org_digest_schedules where id = ? and organization_id = ?",
                scheduleId, orgId);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "digest schedule not found");
        }
    }

    public List<DigestDeliveryDto> deliveries(UUID userId, UUID orgId, UUID scheduleId) {
        requireOrgManager(userId, orgId);
        getById(orgId, scheduleId);
        return jdbc.query("""
                select id, schedule_id, sent_at, status, error_message
                  from org_digest_deliveries
                 where schedule_id = ?
                 order by sent_at desc, id desc
                 limit 50
                """, (rs, i) -> new DigestDeliveryDto(
                rs.getObject("id", UUID.class),
                rs.getObject("schedule_id", UUID.class),
                toUtcOffset(rs.getTimestamp("sent_at")),
                rs.getString("status"),
                rs.getString("error_message")), scheduleId);
    }

    @Transactional
    public DigestDeliveryDto runNow(UUID userId, UUID orgId, UUID scheduleId) {
        requireOrgManager(userId, orgId);
        DigestScheduleDto schedule = getById(orgId, scheduleId);
        return executeSchedule(schedule, Instant.now(clock));
    }

    /** Evaluates all enabled schedules in farm/org local timezone and runs any that are due. */
    public int runDueSchedules() {
        Instant now = Instant.now(clock);
        List<DigestScheduleDto> enabled = jdbc.query("""
                select s.*, f.name as farm_name,
                       (select d.status from org_digest_deliveries d
                         where d.schedule_id = s.id
                         order by d.sent_at desc, d.id desc limit 1) as last_delivery_status
                  from org_digest_schedules s
                  left join farms f on f.id = s.farm_id
                 where s.enabled = true
                """, this::mapSchedule);
        int executed = 0;
        for (DigestScheduleDto s : enabled) {
            ZoneId tz = resolveTimezone(s.organizationId(), s.farmId());
            if (isDue(s, now, tz)) {
                try {
                    executeSchedule(s, now);
                    executed++;
                } catch (Exception ex) {
                    WorkerRun.failed(ex);
                    log.error("Digest schedule {} for org {} failed", s.id(), s.organizationId(), ex);
                }
            }
        }
        return executed;
    }

    public static boolean isDue(DigestScheduleDto s, Instant now, ZoneId tz) {
        if (!s.enabled()) return false;
        ZonedDateTime localNow = ZonedDateTime.ofInstant(now, tz);
        if (localNow.getHour() != s.sendHourLocal()) return false;
        if ("weekly".equals(s.cadence())) {
            int isoDay = localNow.getDayOfWeek().getValue(); // 1=Mon..7=Sun
            if (s.dayOfWeek() == null || isoDay != s.dayOfWeek()) return false;
        }
        if (s.lastSentAt() != null) {
            LocalDate lastLocalDate = ZonedDateTime.ofInstant(s.lastSentAt().toInstant(), tz).toLocalDate();
            if (!lastLocalDate.isBefore(localNow.toLocalDate())) {
                return false;
            }
        }
        return true;
    }

    private DigestDeliveryDto executeSchedule(DigestScheduleDto schedule, Instant now) {
        List<DigestLine> lines = buildSummaryLines(schedule.organizationId(), schedule.farmId(), now);
        DigestPayload payload = DigestExportBuilder.build(schedule.name(), schedule.format(), lines);

        String status;
        String errorMessage = null;
        if (!mailSender.isConfigured()) {
            status = "skipped_no_smtp";
            errorMessage = "SMTP not configured";
        } else {
            try {
                mailSender.send(
                        schedule.recipientEmails(),
                        "[Bumi Agropastura] " + schedule.name(),
                        "Attached is your scheduled advisory operational digest (read-only).",
                        payload);
                status = "sent";
            } catch (Exception ex) {
                WorkerRun.failed(ex);
                status = "failed";
                String m = ex.getMessage();
                errorMessage = m == null || m.isBlank() ? ex.getClass().getSimpleName() : m;
            }
        }

        Timestamp ts = Timestamp.from(now);
        UUID deliveryId = jdbc.queryForObject("""
                insert into org_digest_deliveries (schedule_id, sent_at, status, error_message)
                values (?, ?, ?, ?)
                returning id
                """, UUID.class, schedule.id(), ts, status, errorMessage);
        jdbc.update("update org_digest_schedules set last_sent_at = ? where id = ?", ts, schedule.id());
        return new DigestDeliveryDto(deliveryId, schedule.id(), now.atOffset(ZoneOffset.UTC), status, errorMessage);
    }

    private List<DigestLine> buildSummaryLines(UUID orgId, UUID farmId, Instant now) {
        List<DigestLine> lines = new ArrayList<>();
        lines.add(new DigestLine("Meta", "Generated At (UTC)", now.toString(), "Advisory read-only digest"));
        Integer farmCount = jdbc.queryForObject(
                farmId == null
                        ? "select count(*) from farms where organization_id = ?"
                        : "select count(*) from farms where organization_id = ? and id = ?",
                Integer.class,
                farmId == null ? new Object[]{orgId} : new Object[]{orgId, farmId});
        lines.add(new DigestLine("Scope", "Farms Covered", String.valueOf(farmCount == null ? 0 : farmCount), ""));

        Integer openWo = jdbc.queryForObject(
                farmId == null
                        ? "select count(*) from work_orders w join farms f on f.id = w.farm_id where f.organization_id = ? and w.status in ('assigned', 'in_progress')"
                        : "select count(*) from work_orders where farm_id = ? and status in ('assigned', 'in_progress')",
                Integer.class,
                farmId == null ? orgId : farmId);
        lines.add(new DigestLine("Operations", "Open Work Orders", String.valueOf(openWo == null ? 0 : openWo), "Advisory"));

        Integer openAlerts = jdbc.queryForObject(
                farmId == null
                        ? "select count(*) from anomaly_alerts a join farms f on f.id = a.farm_id where f.organization_id = ? and a.status = 'OPEN'"
                        : "select count(*) from anomaly_alerts where farm_id = ? and status = 'OPEN'",
                Integer.class,
                farmId == null ? orgId : farmId);
        lines.add(new DigestLine("Alerts", "Open Alerts", String.valueOf(openAlerts == null ? 0 : openAlerts), "Advisory"));

        if (modules.isEnabled(orgId, "inventory")) {
            Integer lowStockItems = jdbc.queryForObject(
                    farmId == null
                            ? "select count(*) from inv_items where organization_id = ? and reorder_threshold is not null"
                            : "select count(*) from inv_items where organization_id = ? and reorder_threshold is not null",
                    Integer.class, orgId);
            lines.add(new DigestLine("Inventory", "Items With Reorder Threshold", String.valueOf(lowStockItems == null ? 0 : lowStockItems), ""));
        }
        return lines;
    }

    private ZoneId resolveTimezone(UUID orgId, UUID farmId) {
        String tzStr = null;
        if (farmId != null) {
            List<String> rows = jdbc.queryForList("select timezone from farms where id = ?", String.class, farmId);
            if (!rows.isEmpty()) tzStr = rows.get(0);
        }
        if (tzStr == null || tzStr.isBlank()) {
            List<String> rows = jdbc.queryForList(
                    "select timezone from farms where organization_id = ? order by created_at asc limit 1",
                    String.class, orgId);
            if (!rows.isEmpty()) tzStr = rows.get(0);
        }
        if (tzStr == null || tzStr.isBlank()) return ZoneOffset.UTC;
        try {
            return ZoneId.of(tzStr);
        } catch (Exception e) {
            return ZoneOffset.UTC;
        }
    }

    private DigestScheduleDto getById(UUID orgId, UUID scheduleId) {
        List<DigestScheduleDto> rows = jdbc.query("""
                select s.*, f.name as farm_name,
                       (select d.status from org_digest_deliveries d
                         where d.schedule_id = s.id
                         order by d.sent_at desc, d.id desc limit 1) as last_delivery_status
                  from org_digest_schedules s
                  left join farms f on f.id = s.farm_id
                 where s.organization_id = ? and s.id = ?
                """, this::mapSchedule, orgId, scheduleId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "digest schedule not found");
        }
        return rows.get(0);
    }

    private DigestScheduleDto mapSchedule(ResultSet rs, int rowNum) throws SQLException {
        Array arr = rs.getArray("recipient_emails");
        List<String> emails = arr == null ? List.of() : Arrays.asList((String[]) arr.getArray());
        Short dow = rs.getObject("day_of_week") == null ? null : rs.getShort("day_of_week");
        return new DigestScheduleDto(
                rs.getObject("id", UUID.class),
                rs.getObject("organization_id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getString("farm_name"),
                rs.getString("name"),
                rs.getString("format"),
                rs.getString("cadence"),
                rs.getShort("send_hour_local"),
                dow,
                emails,
                rs.getBoolean("enabled"),
                toUtcOffset(rs.getTimestamp("last_sent_at")),
                rs.getObject("created_by", UUID.class),
                toUtcOffset(rs.getTimestamp("created_at")),
                rs.getString("last_delivery_status"));
    }

    private void requireOrgManager(UUID userId, UUID orgId) {
        List<String> roles = jdbc.queryForList("""
                select role from organization_memberships
                 where organization_id = ? and user_id = ? and revoked_at is null
                """, String.class, orgId, userId);
        if (roles.isEmpty() || !Role.fromDb(roles.get(0)).atLeast(Role.MANAGER)) {
            throw new AccessDeniedException("access denied");
        }
    }

    private void verifyFarmInOrg(UUID orgId, UUID farmId) {
        Integer count = jdbc.queryForObject(
                "select count(*) from farms where id = ? and organization_id = ?",
                Integer.class, farmId, orgId);
        if (count == null || count == 0) {
            throw new AccessDeniedException("access denied");
        }
    }

    private static void validateCadence(String cadence, Short dayOfWeek) {
        if ("weekly".equals(cadence) && (dayOfWeek == null || dayOfWeek < 1 || dayOfWeek > 7)) {
            throw new IllegalArgumentException("dayOfWeek (1-7) is required for weekly cadence");
        }
        if ("daily".equals(cadence) && dayOfWeek != null) {
            throw new IllegalArgumentException("dayOfWeek must be null for daily cadence");
        }
    }

    private static String[] normalizeEmails(List<String> emails) {
        if (emails == null || emails.isEmpty()) {
            throw new IllegalArgumentException("at least one recipient email is required");
        }
        return emails.stream()
                .map(s -> s == null ? "" : s.trim().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .distinct()
                .toArray(String[]::new);
    }

    private static OffsetDateTime toUtcOffset(Timestamp ts) {
        return ts == null ? null : ts.toInstant().atOffset(ZoneOffset.UTC);
    }
}
