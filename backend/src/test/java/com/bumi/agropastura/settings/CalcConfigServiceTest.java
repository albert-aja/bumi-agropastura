package com.bumi.agropastura.settings;

import com.bumi.agropastura.settings.CalcConfigDtos.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CalcConfigServiceTest {

    private static final UUID ORG_A = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    private static final UUID ORG_B = UUID.fromString("a0000000-0000-0000-0000-000000000002");
    private static final UUID MANAGER = UUID.fromString("b0000000-0000-0000-0000-000000000002");
    private static final UUID OPERATOR = UUID.fromString("b0000000-0000-0000-0000-000000000004");

    private static void stubManager(JdbcTemplate jdbc, UUID orgId, UUID userId) {
        when(jdbc.queryForList(contains("role in ('owner', 'manager')"), eq(orgId), eq(userId)))
                .thenReturn(List.of(Map.of("1", 1)));
    }

    @Test
    void nonManagerAndCrossOrg_areRejected() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(contains("role in ('owner', 'manager')"), any(UUID.class), any(UUID.class)))
                .thenReturn(List.of());
        CalcConfigService service = new CalcConfigService(jdbc, new ObjectMapper());

        assertThrows(AccessDeniedException.class, () -> service.listConfigs(OPERATOR, ORG_A));
        assertThrows(AccessDeniedException.class, () -> service.listConfigs(MANAGER, ORG_B));
        assertThrows(AccessDeniedException.class, () -> service.publishConfig(OPERATOR, ORG_A, "fire.dry_day",
                new PublishCalcConfigRequest(LocalDate.of(2027, 1, 1), Map.of("wet_day_mm", 2.0), "test")));
        assertThrows(AccessDeniedException.class, () -> service.getSettings(OPERATOR, ORG_A));
        assertThrows(AccessDeniedException.class, () -> service.updateSettings(MANAGER, ORG_B,
                new UpdateOrgSettingsRequest("PT Example")));
    }

    @Test
    void publishConfig_appendsNewVersionAndRejectsUnknownModule() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        stubManager(jdbc, ORG_A, MANAGER);
        when(jdbc.queryForObject(contains("coalesce(max(version), 0)"), eq(Integer.class), eq("fire.dry_day"), eq(ORG_A)))
                .thenReturn(2);
        CalcConfigSummaryDto returned = new CalcConfigSummaryDto(
                "fire.dry_day", 3, LocalDate.of(2027, 1, 1), false, true,
                Map.of("wet_day_mm", 2.0), "Confirmed by agronomy", OffsetDateTime.now());
        when(jdbc.queryForObject(contains("insert into calc_config_versions"), any(RowMapper.class),
                eq("fire.dry_day"), eq(3), eq(LocalDate.of(2027, 1, 1)), anyString(), eq("Confirmed by agronomy"), eq(ORG_A)))
                .thenReturn(returned);

        CalcConfigService service = new CalcConfigService(jdbc, new ObjectMapper());
        CalcConfigSummaryDto res = service.publishConfig(MANAGER, ORG_A, "fire.dry_day",
                new PublishCalcConfigRequest(LocalDate.of(2027, 1, 1), Map.of("wet_day_mm", 2.0), "Confirmed by agronomy"));
        assertEquals(3, res.version());
        assertTrue(res.orgOverride());
        assertFalse(res.isPlaceholder());

        assertThrows(IllegalArgumentException.class, () -> service.publishConfig(MANAGER, ORG_A, "bogus.module",
                new PublishCalcConfigRequest(LocalDate.of(2027, 1, 1), Map.of("x", 1), null)));
    }

    @Test
    void getSettings_returnsEmptyDefaultsWhenUnset_andUpdateUpsertsBuyerName() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        stubManager(jdbc, ORG_A, MANAGER);
        when(jdbc.query(contains("from org_settings"), any(RowMapper.class), eq(ORG_A)))
                .thenReturn(List.of());

        CalcConfigService service = new CalcConfigService(jdbc, new ObjectMapper());
        OrgSettingsDto empty = service.getSettings(MANAGER, ORG_A);
        assertEquals(ORG_A, empty.organizationId());
        assertNull(empty.defaultHandoffBuyerName());

        OrgSettingsDto updated = new OrgSettingsDto(ORG_A, "PT Buyer Baru", OffsetDateTime.now(), MANAGER);
        when(jdbc.queryForObject(contains("insert into org_settings"), any(RowMapper.class),
                eq(ORG_A), eq("PT Buyer Baru"), eq(MANAGER)))
                .thenReturn(updated);
        OrgSettingsDto saved = service.updateSettings(MANAGER, ORG_A, new UpdateOrgSettingsRequest("  PT Buyer Baru  "));
        assertEquals("PT Buyer Baru", saved.defaultHandoffBuyerName());
    }
}
