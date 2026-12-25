package com.bumi.agropastura.service;

import com.bumi.agropastura.engine.alert.AlertLifecycle.Action;
import com.bumi.agropastura.engine.alert.AlertLifecycle.Create;
import com.bumi.agropastura.engine.alert.AlertLifecycle.Transition;
import com.bumi.agropastura.engine.alert.AlertLifecycle.Update;
import com.bumi.agropastura.entity.AlertTransition;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.mapper.AlertTransitionMapper;
import com.bumi.agropastura.mapper.AnomalyAlertMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/**
 * Applies AlertLifecycle actions planned by a run. Every state change is an alert_transitions row (the DB trigger
 * validates and applies it), so the history stays audited. Shared by water_balance and the telemetry modules.
 */
@Component
@RequiredArgsConstructor
public class AlertPlanApplier {

    private final AnomalyAlertMapper alerts;
    private final AlertTransitionMapper transitions;

    /**
     * @param dedupKey dedup key of a newly created alert, from its code (e.g. {@code zoneId:code} or
     *                 {@code zoneId:code:deviceId})
     */
    public void apply(UUID farmId, UUID zoneId, LocalDate date, UUID runId, List<Action> actions,
                      Function<String, String> dedupKey) {
        for (Action a : actions) {
            if (a instanceof Create c) {
                AnomalyAlert n = new AnomalyAlert();
                n.setFarmId(farmId);
                n.setZoneId(zoneId);
                n.setDedupKey(dedupKey.apply(c.draft().code()));
                n.setCode(c.draft().code());
                n.setSeverity(c.draft().severity());
                n.setMessage(c.draft().message());
                n.setDetails(c.draft().details());
                n.setFirstSeenDate(date);
                n.setLastSeenDate(date);
                n.setOpenedByRunId(runId);
                n.setLastRunId(runId);
                alerts.insert(n);
                AlertTransition t = new AlertTransition();
                t.setAlertId(n.getId());
                t.setToStatus("OPEN");
                t.setActorType("system");
                t.setRunId(runId);
                t.setReason("raised by run");
                transitions.insert(t);
            } else if (a instanceof Update u) {
                AnomalyAlert cur = alerts.selectById(u.alertId());
                cur.setSeverity(u.severity());
                cur.setMessage(u.message());
                cur.setDetails(u.details());
                cur.setLastSeenDate(date.isAfter(cur.getLastSeenDate()) ? date : cur.getLastSeenDate());
                cur.setOccurrenceCount(cur.getOccurrenceCount() + 1);
                cur.setLastRunId(runId);
                alerts.updateById(cur);
            } else if (a instanceof Transition t) {
                if ("RESOLVED".equals(t.to())
                        && ComplianceAlerts.CODES.contains(alerts.selectById(t.alertId()).getCode())) {
                    continue; // only a person closes these
                }
                AlertTransition row = new AlertTransition();
                row.setAlertId(t.alertId());
                row.setFromStatus(t.from());
                row.setToStatus(t.to());
                row.setActorType(t.actorType());
                row.setRunId(runId);
                row.setReason(t.reason());
                transitions.insert(row); // trigger validates and applies the status change
            }
        }
    }
}
