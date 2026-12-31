package com.bumi.agropastura.compliance;

import com.bumi.agropastura.compliance.ComplianceDtos.ComplianceConflictDto;
import com.bumi.agropastura.compliance.ComplianceDtos.ComplianceConflictsResponseDto;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ComplianceControllerTest {

    private static Authentication authFor(UUID userId) {
        return new UsernamePasswordAuthenticationToken(userId.toString(), null, List.of());
    }

    @Test
    void listConflicts_deniesForeignFarmAccess() {
        FarmAccessGuard guard = Mockito.mock(FarmAccessGuard.class);
        ComplianceService service = Mockito.mock(ComplianceService.class);
        ComplianceController controller = new ComplianceController(guard, service);

        UUID userId = UUID.randomUUID();
        UUID farmId = UUID.randomUUID();
        doThrow(new AccessDeniedException("access denied"))
                .when(guard).require(userId, farmId, Role.FIELD_OPERATOR);

        assertThrows(AccessDeniedException.class,
                () -> controller.listConflicts(authFor(userId), farmId, null, null, null, null, 50, 0));
        verifyNoInteractions(service);
    }

    @Test
    void listConflicts_aggregatesFiltersAndPaginates() {
        JdbcTemplate jdbc = Mockito.mock(JdbcTemplate.class);
        FarmMapper farms = Mockito.mock(FarmMapper.class);
        UUID farmId = UUID.randomUUID();
        Farm farm = new Farm();
        farm.setId(farmId);
        farm.setTimezone("UTC");
        when(farms.selectById(farmId)).thenReturn(farm);

        OffsetDateTime now = OffsetDateTime.now();
        ComplianceConflictDto phi = new ComplianceConflictDto(
                UUID.randomUUID(), "RETROACTIVE_PHI_CONFLICT", "compliance_conflicts", "crop",
                "active", "zone", UUID.randomUUID(), "Z-1", "RETROACTIVE_PHI_CONFLICT",
                "Fungicide X", LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 24),
                null, "LOT-1", "INV-1", now);
        ComplianceConflictDto wd = new ComplianceConflictDto(
                UUID.randomUUID(), "WITHDRAWAL_HOLD_ACTIVE", "livestock_events", "livestock",
                "resolved", "animal_group", UUID.randomUUID(), "G-1", "WITHDRAWAL_HOLD_ACTIVE",
                "Antibiotic Y", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 15),
                null, null, null, now.minusDays(5));

        when(jdbc.query(anyString(), any(RowMapper.class), eq(farmId))).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            if (sql.contains("from compliance_conflicts")) return List.of(phi);
            if (sql.contains("from livestock_events")) return List.of(wd);
            return List.of();
        });

        com.bumi.agropastura.service.ModuleConfigService modules = mock(com.bumi.agropastura.service.ModuleConfigService.class);
        when(modules.isEnabled(any(), anyString())).thenReturn(true);
        ComplianceService service = new ComplianceService(jdbc, farms, modules);

        ComplianceConflictsResponseDto all = service.listConflicts(
                farmId, Set.of("all"), null, null, null, null, 50, 0);
        assertEquals(2, all.total());
        assertEquals(2, all.items().size());

        ComplianceConflictsResponseDto activeOnly = service.listConflicts(
                farmId, Set.of("all"), null, "active", null, null, 50, 0);
        assertEquals(1, activeOnly.total());
        assertEquals("RETROACTIVE_PHI_CONFLICT", activeOnly.items().get(0).conflictType());

        ComplianceConflictsResponseDto typeFiltered = service.listConflicts(
                farmId, Set.of("all"), "WITHDRAWAL_HOLD_ACTIVE", null, null, null, 50, 0);
        assertEquals(1, typeFiltered.total());
        assertEquals("G-1", typeFiltered.items().get(0).targetCode());

        ComplianceConflictsResponseDto dateFiltered = service.listConflicts(
                farmId, Set.of("all"), null, null, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), 50, 0);
        assertEquals(1, dateFiltered.total());
        assertEquals("Z-1", dateFiltered.items().get(0).targetCode());

        // Scope isolation: livestock-only user does not see crop PHI conflicts
        ComplianceConflictsResponseDto livestockOnly = service.listConflicts(
                farmId, Set.of("livestock"), null, null, null, null, 50, 0);
        assertEquals(1, livestockOnly.total());
        assertEquals("livestock", livestockOnly.items().get(0).domain());
    }
}
