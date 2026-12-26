package com.bumi.agropastura.forecast;

import com.bumi.agropastura.forecast.ForecastDtos.StreamForecastDto;
import com.bumi.agropastura.forecast.ForecastDtos.UnusualValueFlagDto;
import com.bumi.agropastura.forecast.ForecastService.DatedValue;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Pure offline unit tests for H3 Slice 10 forecast math and risk flags. */
class ForecastMathTest {

    @Test
    void insufficientHistoryReturnsNullEstimates() {
        LocalDate base = LocalDate.of(2026, 12, 1);
        List<DatedValue> few = List.of(
                new DatedValue(base, new BigDecimal("100"), "LOT-1", UUID.randomUUID()),
                new DatedValue(base.plusDays(7), new BigDecimal("110"), "LOT-2", UUID.randomUUID()));
        StreamForecastDto dto = ForecastService.buildStreamForecast("crop_yield", "kg", 180, 30, few);
        assertFalse(dto.sufficientData());
        assertEquals("insufficient_history", dto.reason());
        assertNull(dto.lowEstimate());
        assertNull(dto.midEstimate());
        assertNull(dto.highEstimate());
        assertNull(dto.trendPct());
    }

    @Test
    void sufficientHistoryProducesOrderedRangeAndTrend() {
        LocalDate base = LocalDate.of(2026, 10, 1);
        List<DatedValue> pts = List.of(
                new DatedValue(base, new BigDecimal("100"), "L1", UUID.randomUUID()),
                new DatedValue(base.plusDays(7), new BigDecimal("120"), "L2", UUID.randomUUID()),
                new DatedValue(base.plusDays(14), new BigDecimal("140"), "L3", UUID.randomUUID()),
                new DatedValue(base.plusDays(21), new BigDecimal("160"), "L4", UUID.randomUUID()),
                new DatedValue(base.plusDays(28), new BigDecimal("180"), "L5", UUID.randomUUID()),
                new DatedValue(base.plusDays(35), new BigDecimal("200"), "L6", UUID.randomUUID()));
        StreamForecastDto dto = ForecastService.buildStreamForecast("milk", "L", 180, 28, pts);
        assertTrue(dto.sufficientData());
        assertNull(dto.reason());
        assertTrue(dto.lowEstimate().compareTo(BigDecimal.ZERO) >= 0);
        assertTrue(dto.lowEstimate().compareTo(dto.midEstimate()) <= 0);
        assertTrue(dto.midEstimate().compareTo(dto.highEstimate()) <= 0);
        assertTrue(dto.trendPct().compareTo(BigDecimal.ZERO) > 0);
    }

    @Test
    void rejectRateFlagsWarningAndCritical() {
        LocalDate d = LocalDate.of(2026, 12, 20);
        assertNull(ForecastService.rejectRateFlag(UUID.randomUUID(), "L0", d, new BigDecimal("90"), new BigDecimal("10")));

        UnusualValueFlagDto warn = ForecastService.rejectRateFlag(UUID.randomUUID(), "L1", d, new BigDecimal("80"), new BigDecimal("20"));
        assertNotNull(warn);
        assertEquals("WARNING", warn.severity());
        assertEquals("HIGH_REJECT_RATE", warn.code());

        UnusualValueFlagDto crit = ForecastService.rejectRateFlag(UUID.randomUUID(), "L2", d, new BigDecimal("60"), new BigDecimal("40"));
        assertNotNull(crit);
        assertEquals("CRITICAL", crit.severity());
    }

    @Test
    void outlierDetectionFlagsExtremeSpike() {
        LocalDate d = LocalDate.of(2026, 11, 1);
        List<DatedValue> pts = List.of(
                new DatedValue(d, new BigDecimal("100"), "L1", UUID.randomUUID()),
                new DatedValue(d.plusDays(1), new BigDecimal("101"), "L2", UUID.randomUUID()),
                new DatedValue(d.plusDays(2), new BigDecimal("99"), "L3", UUID.randomUUID()),
                new DatedValue(d.plusDays(3), new BigDecimal("100"), "L4", UUID.randomUUID()),
                new DatedValue(d.plusDays(4), new BigDecimal("102"), "L5", UUID.randomUUID()),
                new DatedValue(d.plusDays(5), new BigDecimal("98"), "L6", UUID.randomUUID()),
                new DatedValue(d.plusDays(6), new BigDecimal("100"), "L7", UUID.randomUUID()),
                new DatedValue(d.plusDays(7), new BigDecimal("100"), "L8", UUID.randomUUID()),
                new DatedValue(d.plusDays(8), new BigDecimal("100"), "L9", UUID.randomUUID()),
                new DatedValue(d.plusDays(9), new BigDecimal("500"), "SPIKE", UUID.randomUUID()));
        List<UnusualValueFlagDto> flags = ForecastService.outlierFlags("egg", "piece", pts);
        assertEquals(1, flags.size());
        assertEquals("OUTPUT_OUTLIER_HIGH", flags.get(0).code());
        assertEquals("SPIKE", flags.get(0).entityLabel());
    }
}
