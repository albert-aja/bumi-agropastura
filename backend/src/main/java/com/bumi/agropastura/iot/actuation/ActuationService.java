package com.bumi.agropastura.iot.actuation;

import com.bumi.agropastura.iot.actuation.ActuationDtos.*;
import com.bumi.agropastura.iot.actuation.ActuationSafetyService.EvaluationDecision;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ActuationService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final ActuationSafetyService safety;
    private final ActuationPublisher publisher;

    public OverviewDto overview(UUID farmId, boolean moduleEnabled) {
        List<RuleDto> rules = listRules(farmId);
        List<CommandDto> commands = listCommands(farmId, 100);
        List<CommandEventDto> events = listEvents(farmId, 150);
        List<RuleEvaluationDto> evaluations = listEvaluations(farmId, 100);
        OffsetDateTime lastEstop = latestEmergencyStopAt(farmId);
        boolean estopActive = isEmergencyStopActive(farmId);
        int activeRules = (int) rules.stream().filter(RuleDto::enabled).count();
        int blockedCount = (int) commands.stream().filter(c -> "blocked".equals(c.statusAtIssue())).count();
        int anomalyCount = (int) events.stream()
                .filter(e -> "feedback_no_flow".equals(e.eventType()) || "feedback_stuck_on".equals(e.eventType()))
                .count();
        StatusDto status = new StatusDto(
                moduleEnabled,
                estopActive,
                activeRules,
                commands.size(),
                blockedCount,
                anomalyCount,
                publisher.mode(),
                lastEstop
        );
        return new OverviewDto(status, rules, commands, events, evaluations);
    }

    public List<RuleDto> listRules(UUID farmId) {
        return jdbc.query(
                "select * from actuation_rules where farm_id = ? order by created_at desc",
                this::mapRule, farmId
        );
    }

    public List<CommandDto> listCommands(UUID farmId, int limit) {
        int clamped = Math.max(1, Math.min(limit, 500));
        return jdbc.query(
                "select * from actuation_commands where farm_id = ? order by created_at desc limit ?",
                this::mapCommand, farmId, clamped
        );
    }

    public List<CommandEventDto> listEvents(UUID farmId, int limit) {
        int clamped = Math.max(1, Math.min(limit, 500));
        return jdbc.query(
                "select * from actuation_command_events where farm_id = ? order by created_at desc limit ?",
                this::mapEvent, farmId, clamped
        );
    }

    public List<RuleEvaluationDto> listEvaluations(UUID farmId, int limit) {
        int clamped = Math.max(1, Math.min(limit, 500));
        return jdbc.query(
                "select * from actuation_rule_evaluations where farm_id = ? order by evaluated_at desc limit ?",
                this::mapEval, farmId, clamped
        );
    }

    @Transactional
    public RuleDto createRule(UUID orgId, UUID farmId, UUID userId, RuleRequest r) {
        if (r.zoneId() != null) verifyZone(farmId, r.zoneId());
        if (r.targetDeviceId() != null) verifyDevice(farmId, r.targetDeviceId());
        if (r.sourceDeviceId() != null) verifyDevice(farmId, r.sourceDeviceId());
        if (r.feedbackDeviceId() != null) verifyDevice(farmId, r.feedbackDeviceId());

        UUID id = UUID.randomUUID();
        int debounce = r.debounceSec() == null ? 120 : r.debounceSec();
        int cooldown = r.cooldownSec() == null ? 600 : r.cooldownSec();
        int maxRuntime = safety.clampRuntime(r.maxRuntimeSec());
        int staleAfter = r.staleAfterSec() == null ? 300 : r.staleAfterSec();
        boolean reqFeedback = r.requireFeedbackCheck() == null || r.requireFeedbackCheck();
        boolean enabled = Boolean.TRUE.equals(r.enabled());

        jdbc.update("""
                insert into actuation_rules (
                    id, organization_id, farm_id, zone_id, name, source_device_id, channel,
                    operator, threshold_value, target_device_id, action_type,
                    debounce_sec, cooldown_sec, max_runtime_sec, stale_after_sec,
                    require_feedback_check, feedback_device_id, enabled, created_by
                ) values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """,
                id, orgId, farmId, r.zoneId(), r.name().trim(), r.sourceDeviceId(), r.channel().trim(),
                r.operator(), r.thresholdValue(), r.targetDeviceId(), r.actionType(),
                debounce, cooldown, maxRuntime, staleAfter,
                reqFeedback, r.feedbackDeviceId(), enabled, userId
        );
        return jdbc.queryForObject("select * from actuation_rules where id = ? and farm_id = ?", this::mapRule, id, farmId);
    }

    @Transactional
    public RuleDto toggleRule(UUID farmId, UUID ruleId, boolean enabled) {
        int updated = jdbc.update(
                "update actuation_rules set enabled = ?, updated_at = now() where id = ? and farm_id = ?",
                enabled, ruleId, farmId
        );
        if (updated == 0) throw new IllegalArgumentException("actuation rule not found");
        return jdbc.queryForObject("select * from actuation_rules where id = ? and farm_id = ?", this::mapRule, ruleId, farmId);
    }

    @Transactional
    public CommandDto dispatchManual(UUID orgId, UUID farmId, UUID userId, ManualCommandRequest r, String idempotencyKey) {
        if (r.zoneId() != null) verifyZone(farmId, r.zoneId());
        if (r.targetDeviceId() != null) verifyDevice(farmId, r.targetDeviceId());

        boolean stopAction = ActuationSafetyService.isStopAction(r.actionType());
        Integer runtimeSec = stopAction ? null : safety.clampRuntime(r.maxRuntimeSec());
        boolean estopActive = isEmergencyStopActive(farmId);
        boolean phiHold = !stopAction && r.zoneId() != null && hasActivePhiHold(farmId, r.zoneId());
        boolean quarantineHold = !stopAction && hasActiveQuarantineHold(farmId);

        String status = "issued";
        String blockReason = null;
        if (estopActive && !stopAction) {
            status = "blocked";
            blockReason = "emergency_stop_active";
        } else if (phiHold) {
            status = "blocked";
            blockReason = "phi_hold";
        } else if (quarantineHold) {
            status = "blocked";
            blockReason = "quarantine_hold";
        }

        UUID cmdId = insertCommand(
                orgId, farmId, r.zoneId(), r.targetDeviceId(), null,
                r.actionType(), "manual", runtimeSec, status, blockReason,
                r.note(), userId, idempotencyKey
        );

        if ("issued".equals(status)) {
            boolean published = publisher.publish(farmId, cmdId, r.targetDeviceId(), r.actionType(), runtimeSec);
            insertEvent(orgId, farmId, cmdId, published ? "published" : "queued", null,
                    Map.of("mode", publisher.mode(), "trigger", "manual"), userId);
        } else {
            insertEvent(orgId, farmId, cmdId, "cancelled", null,
                    Map.of("blockReason", blockReason), userId);
        }

        return jdbc.queryForObject("select * from actuation_commands where id = ? and farm_id = ?", this::mapCommand, cmdId, farmId);
    }

    @Transactional
    public CommandDto emergencyStop(UUID orgId, UUID farmId, UUID userId, EmergencyStopRequest r, String idempotencyKey) {
        if (r != null && r.zoneId() != null) verifyZone(farmId, r.zoneId());
        if (r != null && r.targetDeviceId() != null) verifyDevice(farmId, r.targetDeviceId());

        String reason = (r == null || r.reason() == null || r.reason().isBlank())
                ? "Manual emergency stop triggered"
                : r.reason().trim();
        UUID cmdId = insertCommand(
                orgId, farmId,
                r == null ? null : r.zoneId(),
                r == null ? null : r.targetDeviceId(),
                null, "emergency_stop", "emergency_stop", null,
                "issued", null, reason, userId, idempotencyKey
        );
        publisher.publish(farmId, cmdId, r == null ? null : r.targetDeviceId(), "emergency_stop", null);
        insertEvent(orgId, farmId, cmdId, "emergency_stopped", null, Map.of("reason", reason), userId);

        // Disable all active automation rules on emergency stop (fail-safe)
        jdbc.update("update actuation_rules set enabled = false, updated_at = now() where farm_id = ? and enabled = true", farmId);

        // Mark all currently unexpired issued commands with an emergency_stopped event
        List<UUID> openCmds = jdbc.queryForList("""
                select c.id from actuation_commands c
                where c.farm_id = ? and c.status_at_issue = 'issued'
                  and c.id <> ?
                  and c.action_type <> 'emergency_stop'
                  and not exists (
                    select 1 from actuation_command_events e
                    where e.command_id = c.id
                      and e.event_type in ('completed', 'cancelled', 'emergency_stopped', 'watchdog_timeout')
                  )
                """, UUID.class, farmId, cmdId);
        for (UUID openId : openCmds) {
            insertEvent(orgId, farmId, openId, "emergency_stopped", null,
                    Map.of("emergencyStopCommandId", cmdId.toString()), userId);
        }

        return jdbc.queryForObject("select * from actuation_commands where id = ? and farm_id = ?", this::mapCommand, cmdId, farmId);
    }

    @Transactional
    public CommandEventDto recordEvent(UUID orgId, UUID farmId, UUID userId, UUID commandId, CommandEventRequest r) {
        Integer exists = jdbc.queryForObject(
                "select count(*) from actuation_commands where id = ? and farm_id = ?",
                Integer.class, commandId, farmId
        );
        if (exists == null || exists == 0) throw new IllegalArgumentException("actuation command not found");
        UUID eventId = insertEvent(orgId, farmId, commandId, r.eventType(), r.telemetryValue(), r.detail(), userId);
        return jdbc.queryForObject("select * from actuation_command_events where id = ? and farm_id = ?", this::mapEvent, eventId, farmId);
    }

    @Transactional
    public RuleEvaluationDto evaluateRule(UUID orgId, UUID farmId, UUID userId, UUID ruleId, boolean moduleEnabled, EvaluateRequest req) {
        RuleDto rule = jdbc.queryForObject(
                "select * from actuation_rules where id = ? and farm_id = ?",
                this::mapRule, ruleId, farmId
        );
        OffsetDateTime now = (req != null && req.now() != null) ? req.now() : OffsetDateTime.now(ZoneOffset.UTC);
        BigDecimal observed = req == null ? null : req.observedValue();
        OffsetDateTime readingTs = req == null ? null : req.sourceReadingTs();
        String quality = (req != null && req.dataQuality() != null)
                ? req.dataQuality()
                : (observed == null ? "missing" : "measured");

        boolean estopActive = isEmergencyStopActive(farmId);
        boolean phiHold = rule.zoneId() != null && hasActivePhiHold(farmId, rule.zoneId());
        boolean quarantineHold = hasActiveQuarantineHold(farmId);
        OffsetDateTime lastTriggered = lastRuleTriggeredAt(farmId, ruleId);
        OffsetDateTime firstBreach = lastPendingBreachAt(farmId, ruleId);

        EvaluationDecision decision = safety.evaluateInterlocks(
                moduleEnabled && rule.enabled(),
                estopActive,
                phiHold,
                quarantineHold,
                observed,
                quality,
                readingTs,
                rule.staleAfterSec(),
                rule.operator(),
                rule.thresholdValue(),
                rule.actionType(),
                lastTriggered,
                rule.cooldownSec(),
                firstBreach,
                rule.debounceSec(),
                now
        );

        UUID cmdId = null;
        if (decision.shouldTrigger()) {
            cmdId = insertCommand(
                    orgId, farmId, rule.zoneId(), rule.targetDeviceId(), rule.id(),
                    rule.actionType(), "rule", rule.maxRuntimeSec(), "issued", null,
                    "Auto-rule " + rule.name(), userId, null
            );
            boolean published = publisher.publish(farmId, cmdId, rule.targetDeviceId(), rule.actionType(), rule.maxRuntimeSec());
            insertEvent(orgId, farmId, cmdId, published ? "published" : "queued", observed,
                    Map.of("ruleId", rule.id().toString(), "mode", publisher.mode()), userId);
        }

        UUID evalId = UUID.randomUUID();
        jdbc.update("""
                insert into actuation_rule_evaluations (
                    id, organization_id, farm_id, rule_id, source_reading_ts,
                    observed_value, data_quality, decision, reason, command_id, evaluated_at
                ) values (?,?,?,?,?,?,?,?,?,?,?)
                """,
                evalId, orgId, farmId, ruleId, readingTs,
                observed, quality, decision.decision(), decision.reason(), cmdId, now
        );
        return jdbc.queryForObject(
                "select * from actuation_rule_evaluations where id = ? and farm_id = ?",
                this::mapEval, evalId, farmId
        );
    }

    @Transactional
    public FeedbackCheckResult reconcileFeedback(UUID orgId, UUID farmId, UUID userId, UUID commandId, BigDecimal telemetryValue) {
        CommandDto cmd = jdbc.queryForObject(
                "select * from actuation_commands where id = ? and farm_id = ?",
                this::mapCommand, commandId, farmId
        );
        String outcome = safety.reconcileOutcome(cmd.actionType(), telemetryValue);
        String detail = switch (outcome) {
            case "feedback_ok" -> "Telemetry confirms command state";
            case "feedback_stuck_on" -> "Positive flow/power persisted after stop command";
            default -> "No flow/power confirmation received after start command";
        };
        insertEvent(orgId, farmId, commandId, outcome, telemetryValue, Map.of("detail", detail), userId);
        return new FeedbackCheckResult(commandId, outcome, telemetryValue, detail);
    }

    // ---------------------------------------------------------------- helpers

    private boolean isEmergencyStopActive(UUID farmId) {
        List<OffsetDateTime> rows = jdbc.queryForList("""
                select created_at from actuation_commands
                where farm_id = ? and action_type = 'emergency_stop' and status_at_issue = 'issued'
                order by created_at desc limit 1
                """, OffsetDateTime.class, farmId);
        return !rows.isEmpty();
    }

    private OffsetDateTime latestEmergencyStopAt(UUID farmId) {
        List<OffsetDateTime> rows = jdbc.queryForList("""
                select created_at from actuation_commands
                where farm_id = ? and action_type = 'emergency_stop'
                order by created_at desc limit 1
                """, OffsetDateTime.class, farmId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private boolean hasActivePhiHold(UUID farmId, UUID zoneId) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        Integer count = jdbc.queryForObject("""
                select count(*) from crop_treatments
                where farm_id = ? and zone_id = ? and phi_until_date >= ?
                """, Integer.class, farmId, zoneId, today);
        return count != null && count > 0;
    }

    private boolean hasActiveQuarantineHold(UUID farmId) {
        Integer count = jdbc.queryForObject("""
                select count(*) from quarantine_holds
                where farm_id = ? and released_at is null
                """, Integer.class, farmId);
        return count != null && count > 0;
    }

    private OffsetDateTime lastRuleTriggeredAt(UUID farmId, UUID ruleId) {
        List<OffsetDateTime> rows = jdbc.queryForList("""
                select created_at from actuation_commands
                where farm_id = ? and rule_id = ? and status_at_issue = 'issued'
                order by created_at desc limit 1
                """, OffsetDateTime.class, farmId, ruleId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private OffsetDateTime lastPendingBreachAt(UUID farmId, UUID ruleId) {
        List<OffsetDateTime> rows = jdbc.queryForList("""
                select evaluated_at from actuation_rule_evaluations
                where farm_id = ? and rule_id = ? and decision = 'debounce_pending'
                order by evaluated_at asc limit 1
                """, OffsetDateTime.class, farmId, ruleId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void verifyZone(UUID farmId, UUID zoneId) {
        Integer ok = jdbc.queryForObject("select count(*) from zones where id = ? and farm_id = ?", Integer.class, zoneId, farmId);
        if (ok == null || ok == 0) throw new IllegalArgumentException("zone not found in farm");
    }

    private void verifyDevice(UUID farmId, UUID deviceId) {
        Integer ok = jdbc.queryForObject("select count(*) from devices where id = ? and farm_id = ?", Integer.class, deviceId, farmId);
        if (ok == null || ok == 0) throw new IllegalArgumentException("device not found in farm");
    }

    private UUID insertCommand(UUID orgId, UUID farmId, UUID zoneId, UUID targetDeviceId, UUID ruleId,
                               String actionType, String triggerSource, Integer maxRuntimeSec,
                               String status, String blockReason, String note, UUID requestedBy, String idemKey) {
        UUID id = UUID.randomUUID();
        OffsetDateTime expiresAt = maxRuntimeSec == null ? null : OffsetDateTime.now(ZoneOffset.UTC).plusSeconds(maxRuntimeSec);
        jdbc.update("""
                insert into actuation_commands (
                    id, organization_id, farm_id, zone_id, target_device_id, rule_id,
                    action_type, trigger_source, max_runtime_sec, status_at_issue,
                    block_reason, note, requested_by, idempotency_key, expires_at
                ) values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """,
                id, orgId, farmId, zoneId, targetDeviceId, ruleId,
                actionType, triggerSource, maxRuntimeSec, status,
                blockReason, note, requestedBy, idemKey, expiresAt
        );
        return id;
    }

    private UUID insertEvent(UUID orgId, UUID farmId, UUID commandId, String eventType,
                             BigDecimal telemetryValue, Map<String, Object> detail, UUID recordedBy) {
        UUID id = UUID.randomUUID();
        String json = null;
        if (detail != null && !detail.isEmpty()) {
            try {
                json = MAPPER.writeValueAsString(detail);
            } catch (Exception ignored) {
                json = "{}";
            }
        }
        jdbc.update("""
                insert into actuation_command_events (
                    id, organization_id, farm_id, command_id, event_type, detail, telemetry_value, recorded_by
                ) values (?,?,?,?,?,?::jsonb,?,?)
                """,
                id, orgId, farmId, commandId, eventType, json, telemetryValue, recordedBy
        );
        return id;
    }

    private RuleDto mapRule(ResultSet rs, int row) throws SQLException {
        return new RuleDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getObject("zone_id", UUID.class),
                rs.getString("name"),
                rs.getObject("source_device_id", UUID.class),
                rs.getString("channel"),
                rs.getString("operator"),
                rs.getBigDecimal("threshold_value"),
                rs.getObject("target_device_id", UUID.class),
                rs.getString("action_type"),
                rs.getInt("debounce_sec"),
                rs.getInt("cooldown_sec"),
                rs.getInt("max_runtime_sec"),
                rs.getInt("stale_after_sec"),
                rs.getBoolean("require_feedback_check"),
                rs.getObject("feedback_device_id", UUID.class),
                rs.getBoolean("enabled"),
                rs.getObject("created_by", UUID.class),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class)
        );
    }

    private CommandDto mapCommand(ResultSet rs, int row) throws SQLException {
        Integer runtime = (Integer) rs.getObject("max_runtime_sec");
        return new CommandDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getObject("zone_id", UUID.class),
                rs.getObject("target_device_id", UUID.class),
                rs.getObject("rule_id", UUID.class),
                rs.getString("action_type"),
                rs.getString("trigger_source"),
                runtime,
                rs.getString("status_at_issue"),
                rs.getString("block_reason"),
                rs.getString("note"),
                rs.getObject("requested_by", UUID.class),
                rs.getObject("expires_at", OffsetDateTime.class),
                rs.getObject("created_at", OffsetDateTime.class)
        );
    }

    private CommandEventDto mapEvent(ResultSet rs, int row) throws SQLException {
        Map<String, Object> detail = null;
        String raw = rs.getString("detail");
        if (raw != null && !raw.isBlank()) {
            try {
                detail = MAPPER.readValue(raw, MAP_TYPE);
            } catch (Exception ignored) {
                detail = Map.of();
            }
        }
        return new CommandEventDto(
                rs.getObject("id", UUID.class),
                rs.getObject("command_id", UUID.class),
                rs.getString("event_type"),
                rs.getBigDecimal("telemetry_value"),
                detail,
                rs.getObject("recorded_by", UUID.class),
                rs.getObject("created_at", OffsetDateTime.class)
        );
    }

    private RuleEvaluationDto mapEval(ResultSet rs, int row) throws SQLException {
        return new RuleEvaluationDto(
                rs.getObject("id", UUID.class),
                rs.getObject("rule_id", UUID.class),
                rs.getObject("source_reading_ts", OffsetDateTime.class),
                rs.getBigDecimal("observed_value"),
                rs.getString("data_quality"),
                rs.getString("decision"),
                rs.getString("reason"),
                rs.getObject("command_id", UUID.class),
                rs.getObject("evaluated_at", OffsetDateTime.class)
        );
    }
}
