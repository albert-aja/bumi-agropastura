package com.bumi.agropastura.health;

import com.bumi.agropastura.dto.FieldOpsDtos.ChecklistItemRequest;
import com.bumi.agropastura.dto.FieldOpsDtos.WorkOrderRequest;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.health.CareCaseDtos.CareCaseCreateRequest;
import com.bumi.agropastura.health.CareCaseDtos.CareCaseDto;
import com.bumi.agropastura.health.CareCaseDtos.CareCaseEventRequest;
import com.bumi.agropastura.health.CareCaseDtos.CareChecklistStepRequest;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.passport.PassportDtos.PassportCareCaseSummaryDto;
import com.bumi.agropastura.service.WorkOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Sick Animal Care Plans & Worker Treatment Guides (append-only).
 * Vet/supervisor authored care plans only — never diagnoses or prescribes.
 */
@Service
@RequiredArgsConstructor
public class CareCaseService {

    private static final Set<String> VALID_STATUSES = Set.of("active", "recovering", "cleared", "deceased");

    private static final String BASE_SELECT =
            "select id, farm_id, animal_id, animal_tag, group_id, group_code, group_name, pen_name,"
                    + " condition_name, severity, status, care_instructions, isolation_required,"
                    + " quarantine_active, withdrawal_until_date, vet_visit_id, quarantine_hold_id,"
                    + " work_order_id, work_order_status, opened_on, opened_by, latest_note,"
                    + " last_recorded_at, created_at"
                    + " from current_lvs_care_cases";

    private final JdbcTemplate jdbc;
    private final FarmMapper farms;
    private final WorkOrderService workOrders;
    private final Clock clock;

    public List<CareCaseDto> list(UUID farmId, String statusCsv, UUID animalId, UUID groupId) {
        StringBuilder sql = new StringBuilder(BASE_SELECT + " where farm_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(farmId);

        if (statusCsv != null && !statusCsv.isBlank()) {
            List<String> statuses = new ArrayList<>();
            for (String raw : statusCsv.split(",")) {
                String s = raw.trim().toLowerCase();
                if (!s.isEmpty()) {
                    if (!VALID_STATUSES.contains(s)) {
                        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid status: " + s);
                    }
                    statuses.add(s);
                }
            }
            if (!statuses.isEmpty()) {
                sql.append(" and status in (").append(String.join(",", statuses.stream().map(x -> "?").toList())).append(")");
                args.addAll(statuses);
            }
        }
        if (animalId != null) {
            sql.append(" and animal_id = ?");
            args.add(animalId);
        }
        if (groupId != null) {
            sql.append(" and group_id = ?");
            args.add(groupId);
        }
        sql.append(" order by case severity when 'critical' then 0 when 'moderate' then 1 else 2 end,"
                + " opened_on desc, created_at desc limit 500");
        return jdbc.query(sql.toString(), (rs, i) -> mapRow(rs), args.toArray());
    }

    @Transactional
    public CareCaseDto create(UUID farmId, CareCaseCreateRequest req, UUID user) {
        if (req.animalId() == null && req.groupId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "animalId or groupId is required");
        }
        Farm farm = farms.selectById(farmId);
        if (farm == null) {
            throw new AccessDeniedException("access denied");
        }

        UUID resolvedGroupId = req.groupId();
        String targetLabel = null;
        if (req.animalId() != null) {
            List<AnimalRef> animals = jdbc.query(
                    "select tag, group_id from lvs_animals where id = ? and farm_id = ?",
                    (rs, i) -> new AnimalRef(rs.getString("tag"), rs.getObject("group_id", UUID.class)),
                    req.animalId(), farmId);
            if (animals.isEmpty()) throw new AccessDeniedException("access denied");
            AnimalRef a = animals.get(0);
            targetLabel = a.tag();
            if (resolvedGroupId == null) resolvedGroupId = a.groupId();
        }
        if (req.groupId() != null) {
            List<String> groups = jdbc.queryForList(
                    "select code from animal_groups where id = ? and farm_id = ?",
                    String.class, req.groupId(), farmId);
            if (groups.isEmpty()) throw new AccessDeniedException("access denied");
            if (targetLabel == null) targetLabel = groups.get(0);
        }
        if (req.vetVisitId() != null && !exists("select 1 from vet_visits where id = ? and farm_id = ?", req.vetVisitId(), farmId)) {
            throw new AccessDeniedException("access denied");
        }
        if (req.quarantineHoldId() != null && !exists("select 1 from quarantine_holds where id = ? and farm_id = ?", req.quarantineHoldId(), farmId)) {
            throw new AccessDeniedException("access denied");
        }

        LocalDate openedOn = req.openedOn() != null ? req.openedOn() : todayFor(farm);
        boolean isolation = Boolean.TRUE.equals(req.isolationRequired());
        UUID caseId = req.id() != null ? req.id() : UUID.randomUUID();
        String condition = req.conditionName().trim();
        String instructions = req.careInstructions().trim();

        LocalDate withdrawalUntil = findActiveWithdrawalUntil(farmId, resolvedGroupId, req.animalId(), req.vetVisitId(), todayFor(farm));
        UUID workOrderId = null;
        if (Boolean.TRUE.equals(req.createWorkOrder())) {
            workOrderId = spawnCareWorkOrder(
                    farmId, resolvedGroupId, targetLabel, condition, req.severity(),
                    instructions, isolation, withdrawalUntil, req.assignedTo(),
                    req.dueDate() != null ? req.dueDate() : openedOn,
                    req.checklistItems(), user);
        }

        jdbc.update("insert into lvs_care_cases"
                        + " (id, organization_id, farm_id, animal_id, group_id, condition_name, severity,"
                        + " care_instructions, isolation_required, vet_visit_id, quarantine_hold_id,"
                        + " work_order_id, opened_on, opened_by)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                caseId, farm.getOrganizationId(), farmId, req.animalId(), req.groupId(),
                condition, req.severity(), instructions, isolation,
                req.vetVisitId(), req.quarantineHoldId(), workOrderId,
                Date.valueOf(openedOn), user);

        jdbc.update("insert into lvs_care_case_events"
                        + " (id, care_case_id, farm_id, status, note, recorded_by)"
                        + " values (?,?,?,?,?,?)",
                UUID.randomUUID(), caseId, farmId, "active", null, user);

        return getById(farmId, caseId);
    }

    @Transactional
    public CareCaseDto appendEvent(UUID farmId, UUID caseId, CareCaseEventRequest req, UUID user) {
        CareCaseDto existing = jdbc.query(BASE_SELECT + " where farm_id = ? and id = ?",
                        (rs, i) -> mapRow(rs), farmId, caseId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));

        String instructions = req.updatedInstructions() == null || req.updatedInstructions().isBlank()
                ? null : req.updatedInstructions().trim();
        String note = req.note() == null || req.note().isBlank() ? null : req.note().trim();

        UUID newWorkOrderId = null;
        if (Boolean.TRUE.equals(req.createWorkOrder())) {
            String targetLabel = existing.animalTag() != null ? existing.animalTag()
                    : (existing.groupCode() != null ? existing.groupCode() : existing.groupName());
            String effectiveInstructions = instructions != null ? instructions : existing.careInstructions();
            LocalDate dueDate = req.dueDate() != null ? req.dueDate() : LocalDate.now(clock);
            newWorkOrderId = spawnCareWorkOrder(
                    farmId, existing.groupId(), targetLabel, existing.conditionName(),
                    existing.severity(), effectiveInstructions, existing.isolationRequired(),
                    existing.withdrawalUntilDate(), req.assignedTo(), dueDate,
                    req.checklistItems(), user);
        }

        UUID eventId = req.id() != null ? req.id() : UUID.randomUUID();
        jdbc.update("insert into lvs_care_case_events"
                        + " (id, care_case_id, farm_id, status, note, updated_instructions, work_order_id, recorded_by)"
                        + " values (?,?,?,?,?,?,?,?)",
                eventId, caseId, farmId, req.status(), note, instructions, newWorkOrderId, user);

        return getById(farmId, caseId);
    }

    public List<PassportCareCaseSummaryDto> activeSummariesForPassport(UUID farmId, UUID groupId, UUID animalId) {
        if (groupId == null && animalId == null) {
            return List.of();
        }
        String sql;
        Object[] args;
        if (animalId != null) {
            sql = BASE_SELECT
                    + " where farm_id = ? and status in ('active','recovering')"
                    + " and (animal_id = ? or (group_id = ? and animal_id is null))"
                    + " order by case severity when 'critical' then 0 when 'moderate' then 1 else 2 end,"
                    + " opened_on desc, created_at desc limit 20";
            args = new Object[]{farmId, animalId, groupId};
        } else {
            sql = BASE_SELECT
                    + " where farm_id = ? and status in ('active','recovering')"
                    + " and group_id = ?"
                    + " order by case severity when 'critical' then 0 when 'moderate' then 1 else 2 end,"
                    + " opened_on desc, created_at desc limit 20";
            args = new Object[]{farmId, groupId};
        }
        return jdbc.query(sql, (rs, i) -> new PassportCareCaseSummaryDto(
                rs.getObject("id", UUID.class),
                rs.getString("condition_name"),
                rs.getString("severity"),
                rs.getString("status"),
                rs.getBoolean("isolation_required"),
                rs.getString("care_instructions"),
                rs.getObject("opened_on", LocalDate.class),
                rs.getObject("withdrawal_until_date", LocalDate.class),
                rs.getObject("work_order_id", UUID.class),
                rs.getString("work_order_status")), args);
    }

    private CareCaseDto getById(UUID farmId, UUID caseId) {
        return jdbc.queryForObject(BASE_SELECT + " where farm_id = ? and id = ?",
                (rs, i) -> mapRow(rs), farmId, caseId);
    }

    private UUID spawnCareWorkOrder(
            UUID farmId, UUID groupId, String targetLabel, String condition, String severity,
            String instructions, boolean isolation, LocalDate withdrawalUntil,
            UUID assignedTo, LocalDate dueDate, List<CareChecklistStepRequest> customSteps, UUID user) {
        String label = targetLabel == null || targetLabel.isBlank() ? "Animal" : targetLabel;
        String title = truncate("Care: " + condition + " (" + label + ")", 200);
        String defaultWatchOut = buildWatchOut(isolation, withdrawalUntil);

        StringBuilder desc = new StringBuilder();
        desc.append("Vet / Supervisor Care Plan (").append(severity).append("): ").append(instructions);
        if (defaultWatchOut != null) {
            desc.append("\nWatch out: ").append(defaultWatchOut);
        }

        List<ChecklistItemRequest> checklist = new ArrayList<>();
        if (customSteps != null && !customSteps.isEmpty()) {
            for (CareChecklistStepRequest step : customSteps) {
                String wo = step.watchOut() != null && !step.watchOut().isBlank()
                        ? truncate(step.watchOut().trim(), 200)
                        : defaultWatchOut;
                checklist.add(new ChecklistItemRequest(truncate(step.label().trim(), 200),
                        step.required() == null || step.required(), wo));
            }
        } else {
            checklist.add(new ChecklistItemRequest(
                    truncate("Follow care plan for " + label + " (" + condition + ")", 200),
                    true, defaultWatchOut));
        }

        String priority = "critical".equals(severity) ? "high" : ("moderate".equals(severity) ? "normal" : "low");
        WorkOrderRequest woReq = new WorkOrderRequest(
                null, null, groupId, title, truncate(desc.toString(), 2000),
                priority, assignedTo, dueDate, checklist, null);
        return workOrders.create(farmId, woReq, user);
    }

    private String buildWatchOut(boolean isolation, LocalDate withdrawalUntil) {
        List<String> parts = new ArrayList<>();
        if (isolation) parts.add("Isolation required");
        if (withdrawalUntil != null) parts.add("Withdrawal hold until " + withdrawalUntil);
        if (parts.isEmpty()) return null;
        return truncate(String.join(" · ", parts), 200);
    }

    private LocalDate findActiveWithdrawalUntil(
            UUID farmId, UUID groupId, UUID animalId, UUID vetVisitId, LocalDate today) {
        List<String> eventMatches = new ArrayList<>();
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        if (animalId != null) {
            eventMatches.add("e.animal_id = ?");
            args.add(animalId);
        }
        if (groupId != null) {
            eventMatches.add("(e.group_id = ? and e.animal_id is null)");
            args.add(groupId);
        }

        List<String> visitMatches = new ArrayList<>();
        args.add(farmId);
        if (animalId != null) {
            visitMatches.add("v.animal_id = ?");
            args.add(animalId);
        }
        if (groupId != null) {
            visitMatches.add("(v.group_id = ? and v.animal_id is null)");
            args.add(groupId);
        }
        if (vetVisitId != null) {
            visitMatches.add("v.id = ?");
            args.add(vetVisitId);
        }

        if (eventMatches.isEmpty() && visitMatches.isEmpty()) {
            return null;
        }
        String eventFilter = eventMatches.isEmpty() ? "false" : "(" + String.join(" or ", eventMatches) + ")";
        String visitFilter = visitMatches.isEmpty() ? "false" : "(" + String.join(" or ", visitMatches) + ")";
        args.add(Date.valueOf(today));

        List<LocalDate> dates = jdbc.query(
                "select max(d.until_date) as until_date from ("
                        + " select ((e.observed_at at time zone f.timezone)::date + e.withdrawal_days) as until_date"
                        + " from livestock_events e join farms f on f.id = e.farm_id"
                        + " where e.farm_id = ? and e.event_type = 'treatment' and e.withdrawal_days > 0"
                        + " and " + eventFilter
                        + " union all"
                        + " select (v.visit_date + v.withdrawal_days) as until_date"
                        + " from current_vet_visits v"
                        + " where v.farm_id = ? and v.withdrawal_days > 0"
                        + " and " + visitFilter
                        + ") d where d.until_date >= ?",
                (rs, i) -> rs.getObject("until_date", LocalDate.class),
                args.toArray());
        return dates.isEmpty() ? null : dates.get(0);
    }

    private LocalDate todayFor(Farm farm) {
        ZoneId zone;
        try {
            zone = farm.getTimezone() == null ? ZoneId.of("UTC") : ZoneId.of(farm.getTimezone());
        } catch (Exception e) {
            zone = ZoneId.of("UTC");
        }
        return clock.instant().atZone(zone).toLocalDate();
    }

    private boolean exists(String sql, Object... args) {
        return !jdbc.queryForList(sql, Integer.class, args).isEmpty();
    }

    private static String truncate(String s, int max) {
        if (s == null || s.length() <= max) return s;
        return s.substring(0, max);
    }

    private static CareCaseDto mapRow(ResultSet rs) throws SQLException {
        return new CareCaseDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getObject("animal_id", UUID.class),
                rs.getString("animal_tag"),
                rs.getObject("group_id", UUID.class),
                rs.getString("group_code"),
                rs.getString("group_name"),
                rs.getString("pen_name"),
                rs.getString("condition_name"),
                rs.getString("severity"),
                rs.getString("status"),
                rs.getString("care_instructions"),
                rs.getBoolean("isolation_required"),
                rs.getBoolean("quarantine_active"),
                rs.getObject("withdrawal_until_date", LocalDate.class),
                rs.getObject("vet_visit_id", UUID.class),
                rs.getObject("quarantine_hold_id", UUID.class),
                rs.getObject("work_order_id", UUID.class),
                rs.getString("work_order_status"),
                rs.getObject("opened_on", LocalDate.class),
                rs.getObject("opened_by", UUID.class),
                rs.getString("latest_note"),
                rs.getObject("last_recorded_at", OffsetDateTime.class),
                rs.getObject("created_at", OffsetDateTime.class));
    }

    private record AnimalRef(String tag, UUID groupId) {}
}
