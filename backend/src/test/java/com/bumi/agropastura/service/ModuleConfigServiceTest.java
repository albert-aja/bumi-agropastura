package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.bumi.agropastura.entity.OrgModuleConfig;
import com.bumi.agropastura.mapper.OrgModuleConfigMapper;
import com.bumi.agropastura.service.ModuleConfigService.OrgModuleConfigDto;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ModuleConfigServiceTest {

    private static final UUID ORG_A = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    private static final UUID ORG_B = UUID.fromString("a0000000-0000-0000-0000-000000000002");
    private static final UUID OWNER = UUID.fromString("b0000000-0000-0000-0000-000000000001");
    private static final UUID MANAGER = UUID.fromString("b0000000-0000-0000-0000-000000000002");
    private static final UUID SUPERVISOR = UUID.fromString("b0000000-0000-0000-0000-000000000003");
    private static final UUID OPERATOR = UUID.fromString("b0000000-0000-0000-0000-000000000004");

    private static OrgModuleConfig row(UUID orgId, String key, boolean enabled, OffsetDateTime updatedAt, UUID updatedBy) {
        OrgModuleConfig c = new OrgModuleConfig();
        c.setOrganizationId(orgId);
        c.setModuleKey(key);
        c.setEnabled(enabled);
        c.setUpdatedAt(updatedAt);
        c.setUpdatedBy(updatedBy);
        return c;
    }

    @Test
    void listModules_allowsOwnerAndManager_andMarksDefaultEnabled() {
        OrgModuleConfigMapper mapper = mock(OrgModuleConfigMapper.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(contains("role in ('owner', 'manager')"), eq(ORG_A), eq(MANAGER)))
                .thenReturn(List.of(java.util.Map.of("1", 1)));
        OffsetDateTime ts = OffsetDateTime.parse("2026-12-28T00:00:00Z");
        when(mapper.selectList(any(Wrapper.class))).thenReturn(List.of(
                row(ORG_A, "ag_business", true, ts, OWNER),
                row(ORG_A, "aquaculture", false, null, null),
                row(ORG_A, "post_production", false, null, null)
        ));

        ModuleConfigService service = new ModuleConfigService(mapper, jdbc);
        List<OrgModuleConfigDto> result = service.listModules(MANAGER, ORG_A);

        assertEquals(3, result.size());
        assertEquals("ag_business", result.get(0).moduleKey());
        assertTrue(result.get(0).enabled());
        assertTrue(result.get(0).defaultEnabled());
        assertEquals(ts, result.get(0).updatedAt());
        assertEquals(OWNER, result.get(0).updatedBy());

        assertEquals("aquaculture", result.get(1).moduleKey());
        assertFalse(result.get(1).enabled());
        assertFalse(result.get(1).defaultEnabled());
        assertNull(result.get(1).updatedAt());
    }

    @Test
    void listModules_rejectsLowerRolesAndCrossOrg() {
        OrgModuleConfigMapper mapper = mock(OrgModuleConfigMapper.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq(ORG_A), eq(SUPERVISOR))).thenReturn(List.of());
        when(jdbc.queryForList(anyString(), eq(ORG_A), eq(OPERATOR))).thenReturn(List.of());
        when(jdbc.queryForList(anyString(), eq(ORG_B), eq(OWNER))).thenReturn(List.of());

        ModuleConfigService service = new ModuleConfigService(mapper, jdbc);
        assertThrows(AccessDeniedException.class, () -> service.listModules(SUPERVISOR, ORG_A));
        assertThrows(AccessDeniedException.class, () -> service.listModules(OPERATOR, ORG_A));
        assertThrows(AccessDeniedException.class, () -> service.listModules(OWNER, ORG_B));
    }

    @Test
    void setEnabled_allowsOwner_andReturnsUpdatedDto() {
        OrgModuleConfigMapper mapper = mock(OrgModuleConfigMapper.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        OffsetDateTime ts = OffsetDateTime.parse("2026-12-28T01:00:00Z");

        when(jdbc.queryForList(contains("role = 'owner'"), eq(ORG_A), eq(OWNER)))
                .thenReturn(List.of(java.util.Map.of("1", 1)));
        when(jdbc.update(contains("update org_module_configs"), eq(true), eq(OWNER), eq(ORG_A), eq("aquaculture")))
                .thenReturn(1);
        when(mapper.selectOne(any(Wrapper.class)))
                .thenReturn(row(ORG_A, "aquaculture", true, ts, OWNER));

        ModuleConfigService service = new ModuleConfigService(mapper, jdbc);
        OrgModuleConfigDto updated = service.setEnabled(OWNER, ORG_A, "aquaculture", true);

        assertEquals("aquaculture", updated.moduleKey());
        assertTrue(updated.enabled());
        assertFalse(updated.defaultEnabled());
        assertEquals(ts, updated.updatedAt());
        assertEquals(OWNER, updated.updatedBy());
    }

    @Test
    void setEnabled_rejectsManagerSupervisorOperatorAndCrossOrg() {
        OrgModuleConfigMapper mapper = mock(OrgModuleConfigMapper.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(contains("role = 'owner'"), any(UUID.class), any(UUID.class))).thenReturn(List.of());

        ModuleConfigService service = new ModuleConfigService(mapper, jdbc);
        assertThrows(AccessDeniedException.class, () -> service.setEnabled(MANAGER, ORG_A, "aquaculture", true));
        assertThrows(AccessDeniedException.class, () -> service.setEnabled(SUPERVISOR, ORG_A, "aquaculture", true));
        assertThrows(AccessDeniedException.class, () -> service.setEnabled(OPERATOR, ORG_A, "aquaculture", true));
        assertThrows(AccessDeniedException.class, () -> service.setEnabled(OWNER, ORG_B, "aquaculture", true));
        verify(jdbc, never()).update(anyString(), any(), any(), any(), any());
    }

    @Test
    void setEnabled_rejectsUnknownModuleKey() {
        OrgModuleConfigMapper mapper = mock(OrgModuleConfigMapper.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(contains("role = 'owner'"), eq(ORG_A), eq(OWNER)))
                .thenReturn(List.of(java.util.Map.of("1", 1)));
        when(jdbc.update(anyString(), eq(true), eq(OWNER), eq(ORG_A), eq("not_a_module")))
                .thenReturn(0);

        ModuleConfigService service = new ModuleConfigService(mapper, jdbc);
        assertThrows(IllegalArgumentException.class, () -> service.setEnabled(OWNER, ORG_A, "not_a_module", true));
    }
}
