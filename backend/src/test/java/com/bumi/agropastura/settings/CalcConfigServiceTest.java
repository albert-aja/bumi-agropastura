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
        when(jdbc.queryForList(contains("where module = ? and organization_id = ? and effective_from = ?"),
                eq("fire.dry_day"), eq(ORG_A), eq(LocalDate.of(2027, 1, 1))))
                .thenReturn(List.of());
        CalcConfigSummaryDto returned = new CalcConfigSummaryDto(
                "fire.dry_day", 3, 1, null, LocalDate.of(2027, 1, 1), false, true,
                Map.of("wet_day_mm", 2.0), "Confirmed by agronomy", OffsetDateTime.now());
        when(jdbc.queryForObject(contains("insert into calc_config_versions"), any(RowMapper.class),
                eq("fire.dry_day"), eq(3), eq(1), isNull(), eq(1), eq(LocalDate.of(2027, 1, 1)), anyString(), eq("Confirmed by agronomy"), eq(ORG_A)))
                .thenReturn(returned);

        CalcConfigService service = new CalcConfigService(jdbc, new ObjectMapper());
        CalcConfigSummaryDto res = service.publishConfig(MANAGER, ORG_A, "fire.dry_day",
                new PublishCalcConfigRequest(LocalDate.of(2027, 1, 1), Map.of("wet_day_mm", 2.0), "Confirmed by agronomy"));
        assertEquals(3, res.version());
        assertEquals(1, res.revision());
        assertNull(res.supersedesId());
        assertTrue(res.orgOverride());
        assertFalse(res.isPlaceholder());

        assertThrows(IllegalArgumentException.class, () -> service.publishConfig(MANAGER, ORG_A, "bogus.module",
                new PublishCalcConfigRequest(LocalDate.of(2027, 1, 1), Map.of("x", 1), null)));
    }

    @Test
    void publishConfig_validatesCareCueSettings() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        stubManager(jdbc, ORG_A, MANAGER);
        CalcConfigService service = new CalcConfigService(jdbc, new ObjectMapper());

        for (Map<String, Object> config : List.<Map<String, Object>>of(
                Map.of("recent_spray_hours", "24"),
                Map.of("horizon_days", 14),
                Map.of("recent_spray_hours", 0),
                Map.of("recent_spray_hours", 1.5),
                Map.of("recent_spray_hours", 24, "horizon_days", "14"),
                Map.of("recent_spray_hours", 24, "fasting_days_before", 1),
                Map.of("recent_spray_hours", 24, "fasting_days_before", Map.of("livestock", "1")),
                Map.of("recent_spray_hours", 24, "flock", Map.of("BROILER", Map.of("grower_from_day", "15"))))) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> service.publishConfig(MANAGER, ORG_A, "care.cues",
                            new PublishCalcConfigRequest(LocalDate.of(2027, 1, 1), config, null)), config.toString());
            assertFalse(e.getMessage().startsWith("unknown"), e.getMessage());
        }
        verify(jdbc, never()).queryForObject(contains("insert into calc_config_versions"), any(RowMapper.class),
                any(Object[].class));

        // the shape 125 seeds, with its unknown values left empty
        Map<String, Object> harvest = new java.util.HashMap<>();
        harvest.put("fish", null);
        assertDoesNotThrow(() -> service.publishConfig(MANAGER, ORG_A, "care.cues",
                new PublishCalcConfigRequest(LocalDate.of(2027, 1, 1), Map.of("recent_spray_hours", 24,
                        "horizon_days", 14, "fasting_days_before", Map.of("livestock", 1), "flock", Map.of(),
                        "harvest_target_hours", harvest), null)));
    }

    @Test
    void publishConfig_sameEffectiveDateIncrementsRevisionAndSetsSupersedesId() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        stubManager(jdbc, ORG_A, MANAGER);
        UUID priorId = UUID.fromString("d0000000-0000-0000-0000-000000000001");
        LocalDate sameDate = LocalDate.of(2027, 1, 1);

        when(jdbc.queryForObject(contains("coalesce(max(version), 0)"), eq(Integer.class), eq("fire.dry_day"), eq(ORG_A)))
                .thenReturn(1);
        when(jdbc.queryForList(contains("where module = ? and organization_id = ? and effective_from = ?"),
                eq("fire.dry_day"), eq(ORG_A), eq(sameDate)))
                .thenReturn(List.of(Map.of("id", priorId, "revision", 1)));

        CalcConfigSummaryDto returned = new CalcConfigSummaryDto(
                "fire.dry_day", 2, 2, priorId, sameDate, false, true,
                Map.of("wet_day_mm", 2.5), "Same-day correction", OffsetDateTime.now());
        when(jdbc.queryForObject(contains("insert into calc_config_versions"), any(RowMapper.class),
                eq("fire.dry_day"), eq(2), eq(2), eq(priorId), eq(1), eq(sameDate), anyString(), eq("Same-day correction"), eq(ORG_A)))
                .thenReturn(returned);

        CalcConfigService service = new CalcConfigService(jdbc, new ObjectMapper());
        CalcConfigSummaryDto res = service.publishConfig(MANAGER, ORG_A, "fire.dry_day",
                new PublishCalcConfigRequest(sameDate, Map.of("wet_day_mm", 2.5), "Same-day correction"));

        assertEquals(2, res.version());
        assertEquals(2, res.revision());
        assertEquals(priorId, res.supersedesId());
        verify(jdbc, never()).update(contains("update calc_config_versions"));
        verify(jdbc, never()).update(contains("delete from calc_config_versions"));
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
