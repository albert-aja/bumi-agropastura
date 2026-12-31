package com.bumi.agropastura.livestock.vaccine;

import com.bumi.agropastura.ops.WorkerRun;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.livestock.vaccine.VaccinationDtos.DueRowDto;
import com.bumi.agropastura.livestock.vaccine.VaccineRules.State;
import com.bumi.agropastura.mapper.AnomalyAlertMapper;
import com.bumi.agropastura.service.AlertPlanApplier;
import com.bumi.agropastura.service.HerdEventService;
import com.bumi.agropastura.service.ModuleConfigService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Farm-level alerts for shots that are late, due soon or partly done. One live alert per herd and disease; it
 * resolves once nothing in the herd is due, also when the schedule is turned off or the herd is empty. Unknown and
 * postponed rows raise nothing.
 */
@Slf4j
@Component
public class VaccinationAlerts {

    static final String CODE = "VACCINATION_DUE";

    private final VaccinationService vaccinations;
    private final HerdEventService herds;
    private final AnomalyAlertMapper alerts;
    private final AlertPlanApplier applier;
    private final ModuleConfigService modules;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final boolean enabled;

    public VaccinationAlerts(VaccinationService vaccinations, HerdEventService herds, AnomalyAlertMapper alerts,
                             AlertPlanApplier applier, ModuleConfigService modules, JdbcTemplate jdbc,
                             PlatformTransactionManager transactions,
                             @Value("${bumi.jobs.enabled:true}") boolean enabled) {
        this.vaccinations = vaccinations;
        this.herds = herds;
        this.alerts = alerts;
        this.applier = applier;
        this.modules = modules;
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactions);
        this.enabled = enabled;
    }

    private record Target(UUID organizationId, UUID farmId) {
    }

    @Scheduled(cron = "0 35 * * * *")
    void scheduled() {
        if (enabled) sweep();
    }

    void sweep() {
        // schedule rows are never deleted, so a farm whose alerts may now clear is always among these
        List<Target> targets = jdbc.query("select f.organization_id, f.id from farms f"
                        + " where exists (select 1 from lvs_vaccine_schedules s where s.farm_id = f.id)",
                (rs, i) -> new Target(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)));
        for (Target t : targets) {
            try {
                if (modules.isEnabled(t.organizationId(), "livestock")) {
                    tx.executeWithoutResult(s -> check(t.farmId()));
                }
            } catch (RuntimeException e) {
                WorkerRun.failed(e);
                log.warn("vaccination check failed for farm {}", t.farmId(), e);
            }
        }
    }

    private void check(UUID farmId) {
        // in id order like a move between herds; no double raise across instances, and no shot saved meanwhile
        new TreeSet<>(jdbc.queryForList("select id from animal_groups where farm_id = ?", UUID.class, farmId))
                .forEach(herd -> herds.lockGroup(farmId, herd));
        Map<String, AnomalyAlert> live = alerts.selectList(new LambdaQueryWrapper<AnomalyAlert>()
                        .eq(AnomalyAlert::getFarmId, farmId)
                        .eq(AnomalyAlert::getCode, CODE)
                        .in(AnomalyAlert::getStatus, AlertLifecycle.OPEN, AlertLifecycle.ACKNOWLEDGED))
                .stream().collect(Collectors.toMap(AnomalyAlert::getDedupKey, Function.identity()));
        VaccinationDtos.DueListDto due = vaccinations.due(farmId);
        Map<String, AlertDraft> fired = drafts(farmId, due.rows());

        Set<String> keys = new TreeSet<>(live.keySet());
        keys.addAll(fired.keySet());
        for (String key : keys) {
            apply(farmId, due.asOf(), key, live.get(key), fired.get(key));
        }
    }

    private void apply(UUID farmId, LocalDate today, String dedupKey, AnomalyAlert live, AlertDraft fired) {
        // seen today with the same severity: hourly runs do not inflate the count, only new numbers are written
        if (live != null && fired != null && live.getLastSeenDate().equals(today)
                && live.getSeverity().equals(fired.severity())) {
            if (!live.getMessage().equals(fired.message())) {
                // empty fields are not written, so a status a person changed meanwhile stays
                AnomalyAlert numbers = new AnomalyAlert();
                numbers.setId(live.getId());
                numbers.setMessage(fired.message());
                numbers.setDetails(fired.details());
                alerts.updateById(numbers);
            }
            return;
        }
        List<AlertLifecycle.LiveAlert> current = live == null ? List.of()
                : List.of(new AlertLifecycle.LiveAlert(live.getId(), CODE, live.getSeverity(), live.getStatus()));
        applier.apply(farmId, null, today, null,
                AlertLifecycle.plan(current, fired == null ? List.of() : List.of(fired), true), code -> dedupKey);
    }

    /** By dedup key; herds with nothing to do now are left out. */
    private static Map<String, AlertDraft> drafts(UUID farmId, List<DueRowDto> rows) {
        Map<String, List<DueRowDto>> byHerd = rows.stream().collect(Collectors.groupingBy(
                row -> farmId + ":" + CODE + ":" + row.groupId() + ":" + row.disease()));
        Map<String, AlertDraft> drafts = new HashMap<>();
        byHerd.forEach((key, herdRows) -> {
            int overdue = count(herdRows, State.OVERDUE);
            int dueSoon = count(herdRows, State.DUE_SOON);
            int partlyDone = count(herdRows, State.PARTLY_DONE);
            if (overdue + dueSoon + partlyDone == 0) return;
            DueRowDto first = herdRows.get(0);
            String message = first.disease() + " vaccination in " + first.groupName() + ": " + overdue + " overdue, "
                    + dueSoon + " due within " + VaccineRules.SOON_DAYS + " days, " + partlyDone + " partly done.";
            drafts.put(key, new AlertDraft(CODE, overdue > 0 ? AlertDraft.CRITICAL : AlertDraft.WARNING, message,
                    Map.of("groupId", first.groupId().toString(), "groupName", first.groupName(),
                            "disease", first.disease(), "overdue", overdue, "dueSoon", dueSoon,
                            "partlyDone", partlyDone)));
        });
        return drafts;
    }

    private static int count(List<DueRowDto> rows, State state) {
        return (int) rows.stream().filter(row -> row.state().equals(state.name())).count();
    }
}
