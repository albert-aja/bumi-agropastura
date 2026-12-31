package com.bumi.agropastura.health;

import com.bumi.agropastura.mapper.AnomalyAlertMapper;
import com.bumi.agropastura.service.AlertPlanApplier;
import com.bumi.agropastura.service.ModuleConfigService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.PlatformTransactionManager;

import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class VetFollowUpAlertsTest {

    @Test
    @SuppressWarnings("unchecked")
    void oneBrokenFarmDoesNotStopTheOthers() {
        UUID brokenOrg = UUID.randomUUID(), goodOrg = UUID.randomUUID();
        UUID brokenFarm = UUID.randomUUID(), goodFarm = UUID.randomUUID();
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(), any(), any())).thenAnswer(call -> {
            RowMapper<Object> mapper = call.getArgument(1);
            List<Object> targets = new ArrayList<>();
            for (UUID[] pair : new UUID[][]{{brokenOrg, brokenFarm}, {goodOrg, goodFarm}}) {
                ResultSet rs = mock(ResultSet.class);
                when(rs.getObject(1, UUID.class)).thenReturn(pair[0]);
                when(rs.getObject(2, UUID.class)).thenReturn(pair[1]);
                targets.add(mapper.mapRow(rs, targets.size()));
            }
            return targets;
        });
        ModuleConfigService modules = mock(ModuleConfigService.class);
        when(modules.isEnabled(brokenOrg, "health_biosecurity")).thenThrow(new IllegalStateException("broken"));
        when(modules.isEnabled(goodOrg, "health_biosecurity")).thenReturn(true);
        VetFollowUpService followUps = mock(VetFollowUpService.class);
        when(followUps.today(goodFarm)).thenReturn(LocalDate.of(2026, 12, 31));

        new VetFollowUpAlerts(followUps, mock(AnomalyAlertMapper.class), mock(AlertPlanApplier.class), modules, jdbc,
                mock(PlatformTransactionManager.class), true).sweep();

        verify(followUps).open(goodFarm, LocalDate.of(2026, 12, 31), 0);
    }
}
