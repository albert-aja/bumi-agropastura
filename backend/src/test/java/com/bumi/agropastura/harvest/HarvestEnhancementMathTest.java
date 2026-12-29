package com.bumi.agropastura.harvest;

import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.CalculationEngine;
import com.bumi.agropastura.engine.modules.harvest.TripModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import com.bumi.agropastura.entity.CalcConfigVersion;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.CalcConfigVersionMapper;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.platform.ConfigResolver;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Pure unit tests for Domain Follow-Up #2 oil palm harvest & mill delivery enhancements. */
class HarvestEnhancementMathTest {

    @Test
    void splitTicketSumMatchesExpectedWeightInTripModule() {
        double ticket1NetKg = 4100.0;
        double ticket2NetKg = 3900.0;
        double combinedNetKg = ticket1NetKg + ticket2NetKg; // 8000 kg across 2 split tickets

        TripModule.Input input = new TripModule.Input(
                UUID.randomUUID(),
                false,
                List.of(new TripModule.Line(UUID.randomUUID(), "Z-A1", 400, 20.0)), // 8000 kg expected
                combinedNetKg,
                4.0,
                false,
                Map.of("gap_pct_limit", 3, "critical_pct", 10, "ticket_hours", 24, "independence_days", 2));

        TripModule m = new TripModule(input);
        CalculationContext ctx = new CalculationEngine().run(m, m.newContext());
        TelemetryResult result = m.resultOf(ctx);
        assertEquals(8000.0, ((Number) result.outputs().get("netKg")).doubleValue(), 0.001);
        assertEquals(0.0, ((Number) result.outputs().get("gapPct")).doubleValue(), 0.001);
        assertTrue(ctx.alerts().isEmpty());
    }

    @Test
    void withholdingTaxAndNetPayoutPreserveNullsAndApplyPrecedence() {
        BigDecimal gross = new BigDecimal("10000000.00");

        // Missing deductions stay null; net payout equals gross
        assertNull(DeliveryMath.withholdingTax(gross, null, null));
        assertEquals(new BigDecimal("10000000.00"), DeliveryMath.netPayout(gross, null, null));

        // Percentage tax applied when IDR is null
        BigDecimal pctTax = DeliveryMath.withholdingTax(gross, null, new BigDecimal("0.25"));
        assertEquals(new BigDecimal("25000.00"), pctTax);
        assertEquals(new BigDecimal("9475000.00"),
                DeliveryMath.netPayout(gross, new BigDecimal("500000.00"), pctTax));

        // Explicit IDR tax overrides percentage
        BigDecimal explicitTax = DeliveryMath.withholdingTax(gross, new BigDecimal("30000.00"), new BigDecimal("0.25"));
        assertEquals(new BigDecimal("30000.00"), explicitTax);
        assertEquals(new BigDecimal("9470000.00"),
                DeliveryMath.netPayout(gross, new BigDecimal("500000.00"), explicitTax));

        // Missing gross keeps everything null
        assertNull(DeliveryMath.withholdingTax(null, new BigDecimal("100"), new BigDecimal("1")));
        assertNull(DeliveryMath.netPayout(null, new BigDecimal("500"), new BigDecimal("100")));
    }

    @Test
    void settlementVarianceStatuses() {
        assertEquals("matched", DeliveryMath.settlementStatus(new BigDecimal("0.00")));
        assertEquals("short", DeliveryMath.settlementStatus(new BigDecimal("-15000.00")));
        assertEquals("over", DeliveryMath.settlementStatus(new BigDecimal("2500.00")));
    }

    @Test
    void effectivePricePerKgHandlesMissingAndZeroDenominator() {
        assertNull(DeliveryMath.effectivePricePerKg(null, new BigDecimal("5000")));
        assertNull(DeliveryMath.effectivePricePerKg(new BigDecimal("1000000"), null));
        assertNull(DeliveryMath.effectivePricePerKg(new BigDecimal("1000000"), BigDecimal.ZERO));
        assertEquals(new BigDecimal("2250.0000"),
                DeliveryMath.effectivePricePerKg(new BigDecimal("9000000.00"), new BigDecimal("4000.000")));
    }

    @Test
    void peatDepthAdvisoryFlagsAboveThreshold() {
        BigDecimal threshold = new BigDecimal("40.0");
        assertFalse(DeliveryMath.isPeatDepthAdvisory(null, threshold));
        assertFalse(DeliveryMath.isPeatDepthAdvisory(new BigDecimal("35.0"), threshold));
        assertFalse(DeliveryMath.isPeatDepthAdvisory(new BigDecimal("40.0"), threshold));
        assertTrue(DeliveryMath.isPeatDepthAdvisory(new BigDecimal("40.1"), threshold));
        assertTrue(DeliveryMath.isPeatDepthAdvisory(new BigDecimal("65.5"), threshold));
    }

    @Test
    void configResolverPrefersOrgScopedOverrideForHarvestTrip() {
        CalcConfigVersionMapper configMapper = mock(CalcConfigVersionMapper.class);
        FarmMapper farmMapper = mock(FarmMapper.class);
        UUID orgId = UUID.randomUUID();
        UUID farmId = UUID.randomUUID();

        Farm farm = new Farm();
        farm.setId(farmId);
        farm.setOrganizationId(orgId);
        when(farmMapper.selectById(farmId)).thenReturn(farm);

        CalcConfigVersion orgOverride = new CalcConfigVersion();
        orgOverride.setModule("harvest.trip");
        orgOverride.setOrganizationId(orgId);
        orgOverride.setConfig(Map.of("gap_pct_limit", 5, "critical_pct", 12, "ticket_hours", 48, "independence_days", 3));
        when(configMapper.selectOne(any())).thenReturn(orgOverride);

        ConfigResolver resolver = new ConfigResolver(configMapper, farmMapper);
        CalcConfigVersion resolved = resolver.resolveForFarm("harvest.trip", LocalDate.of(2026, 12, 1), farmId);

        assertEquals(orgId, resolved.getOrganizationId());
        assertEquals(5, ((Number) resolved.getConfig().get("gap_pct_limit")).intValue());
        assertEquals(48, ((Number) resolved.getConfig().get("ticket_hours")).intValue());
    }
}
