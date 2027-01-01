package com.bumi.agropastura.finance;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.bumi.agropastura.engine.modules.costing.CostingBatchModule;
import com.bumi.agropastura.entity.CalcConfigVersion;
import com.bumi.agropastura.finance.CostingBatchDtos.CostingBatchAnalysisDto;
import com.bumi.agropastura.platform.ConfigResolver;
import com.bumi.agropastura.service.ModuleRunRecorder;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class CostingBatchServiceTest {

    private static final UUID FARM = UUID.randomUUID();
    private static final UUID BATCH = UUID.randomUUID();
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-06-15T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void analyze_resolvesConfigByFarmAndAsOfDateAndHonorsPlaceholderAndCurrency() {
        ModuleRunRecorder recorder = mock(ModuleRunRecorder.class);
        ConfigResolver configResolver = mock(ConfigResolver.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        CostingBatchService svc = new CostingBatchService(recorder, configResolver, jdbc, new ObjectMapper(), FIXED_CLOCK, mock(SharedSpaceCostService.class));

        LocalDate from = LocalDate.of(2026, 4, 1);
        LocalDate to = LocalDate.of(2026, 4, 30);

        CalcConfigVersion orgOverride = new CalcConfigVersion();
        orgOverride.setId(UUID.randomUUID());
        orgOverride.setModule(CostingBatchModule.KEY);
        orgOverride.setEffectiveFrom(LocalDate.of(2026, 4, 1));
        orgOverride.setConfig(Map.of("currency", "USD", "default_target_margin_pct", 22.5));
        orgOverride.setNotes("Org override approved");

        when(configResolver.resolveForFarm(CostingBatchModule.KEY, to, FARM)).thenReturn(orgOverride);
        when(jdbc.queryForObject(contains("select timezone from farms"), eq(String.class), eq(FARM)))
                .thenReturn("Asia/Jakarta");
        when(jdbc.queryForObject(anyString(), eq(BigDecimal.class), any(Object[].class)))
                .thenReturn(BigDecimal.ZERO);
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class)))
                .thenReturn(0L);
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());

        CostingBatchAnalysisDto dto = svc.analyze(FARM, "batch", BATCH, from, to, null, null);

        verify(configResolver).resolveForFarm(CostingBatchModule.KEY, to, FARM);
        assertEquals("USD", dto.currency());
        assertFalse(dto.placeholder());
        assertEquals(from, dto.from());
        assertEquals(to, dto.to());
    }

    @Test
    void analyze_marksPlaceholderWhenResolvedConfigNotesIndicatePlaceholder() {
        ModuleRunRecorder recorder = mock(ModuleRunRecorder.class);
        ConfigResolver configResolver = mock(ConfigResolver.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        CostingBatchService svc = new CostingBatchService(recorder, configResolver, jdbc, new ObjectMapper(), FIXED_CLOCK, mock(SharedSpaceCostService.class));

        LocalDate asOf = LocalDate.of(2026, 1, 15);

        CalcConfigVersion globalSeed = new CalcConfigVersion();
        globalSeed.setId(UUID.randomUUID());
        globalSeed.setModule(CostingBatchModule.KEY);
        globalSeed.setEffectiveFrom(LocalDate.of(1970, 1, 1));
        globalSeed.setConfig(Map.of("currency", "IDR", "default_target_margin_pct", 15.0));
        globalSeed.setNotes("PLACEHOLDER pending finance review");

        when(configResolver.resolveForFarm(CostingBatchModule.KEY, asOf, FARM)).thenReturn(globalSeed);
        when(jdbc.queryForObject(contains("select timezone from farms"), eq(String.class), eq(FARM)))
                .thenReturn("Asia/Jakarta");
        when(jdbc.queryForObject(anyString(), eq(BigDecimal.class), any(Object[].class)))
                .thenReturn(BigDecimal.ZERO);
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class)))
                .thenReturn(0L);
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());

        CostingBatchAnalysisDto dto = svc.analyze(FARM, "batch", BATCH, asOf.minusDays(10), asOf, null, null);

        verify(configResolver).resolveForFarm(CostingBatchModule.KEY, asOf, FARM);
        assertEquals("IDR", dto.currency());
        assertTrue(dto.placeholder());
    }
}
