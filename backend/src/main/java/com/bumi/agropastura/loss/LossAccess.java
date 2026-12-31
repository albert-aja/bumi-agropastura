package com.bumi.agropastura.loss;

import com.bumi.agropastura.loss.LossDtos.LossType;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** A photo, a sign-off or a review of a loss needs the scope and module of the loss record itself. */
@Component
@RequiredArgsConstructor
public class LossAccess {

    private final FarmAccessGuard guard;
    private final ModuleConfigService modules;
    private final JdbcTemplate jdbc;

    public void require(UUID user, UUID farmId, LossType type, Role min) {
        switch (type) {
            case CATTLE_DEATH -> require(user, farmId, min, "livestock", "livestock");
            case POND_MORTALITY -> require(user, farmId, min, "aquaculture", "aquaculture");
            // operators do not see harvest results
            case HARVEST_WRITEOFF -> require(user, farmId, min == Role.FIELD_OPERATOR ? Role.SUPERVISOR : min,
                    "crop", "crop_plantation");
            // the same scopes as recording a cold-lot movement, which needs no module
            case COLD_SPOILAGE -> guard.requireAnyScope(user, farmId, min, "inventory", "sensors", "livestock");
        }
    }

    /** The loss types whose records the user may see on this farm. */
    List<LossType> visible(UUID user, UUID farmId) {
        return Arrays.stream(LossType.values()).filter(type -> {
            try {
                require(user, farmId, type, Role.FIELD_OPERATOR);
                return true;
            } catch (AccessDeniedException e) {
                return false;
            }
        }).toList();
    }

    private void require(UUID user, UUID farmId, Role min, String scope, String module) {
        guard.requireScope(user, farmId, min, scope);
        modules.requireEnabled(jdbc.queryForObject("select organization_id from farms where id = ?", UUID.class,
                farmId), module);
    }
}
