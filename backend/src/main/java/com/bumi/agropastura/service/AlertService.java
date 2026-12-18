package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.dto.ApiDtos.AnomalyAlertDto;
import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.entity.AlertTransition;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.mapper.AlertTransitionMapper;
import com.bumi.agropastura.mapper.AnomalyAlertMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** User-driven alert state changes. The DB trigger re-validates and applies each transition. */
@Service
@RequiredArgsConstructor
public class AlertService {

    private final AnomalyAlertMapper alerts;
    private final AlertTransitionMapper transitions;

    public AnomalyAlert get(UUID id) {
        AnomalyAlert a = alerts.selectById(id);
        if (a == null) throw new org.springframework.security.access.AccessDeniedException("access denied");
        return a;
    }

    public List<AnomalyAlertDto> list(Collection<UUID> farmIds, UUID zoneId, boolean includeResolved) {
        if (farmIds.isEmpty()) return List.of();
        LambdaQueryWrapper<AnomalyAlert> q = new LambdaQueryWrapper<AnomalyAlert>()
                .in(AnomalyAlert::getFarmId, farmIds)
                .orderByDesc(AnomalyAlert::getLastSeenDate).orderByDesc(AnomalyAlert::getCreatedAt).last("limit 200");
        if (zoneId != null) q.eq(AnomalyAlert::getZoneId, zoneId);
        if (!includeResolved) q.in(AnomalyAlert::getStatus, "OPEN", "ACKNOWLEDGED");
        return alerts.selectList(q).stream().map(RunService::toDto).toList();
    }

    /** target: ACKNOWLEDGED or RESOLVED. */
    @Transactional
    public AnomalyAlertDto transition(UUID alertId, String target, UUID userId, String reason) {
        AnomalyAlert a = alerts.selectById(alertId);
        if (!AlertLifecycle.isAllowed(a.getStatus(), target, "user")) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "alert is " + a.getStatus() + "; cannot move to " + target);
        }
        AlertTransition t = new AlertTransition();
        t.setAlertId(alertId);
        t.setFromStatus(a.getStatus());
        t.setToStatus(target);
        t.setActorType("user");
        t.setActorUserId(userId);
        t.setReason(reason);
        transitions.insert(t);
        return RunService.toDto(alerts.selectById(alertId));
    }
}
