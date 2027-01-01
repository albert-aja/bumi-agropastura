package com.bumi.agropastura.bioconversion;

import com.bumi.agropastura.bioconversion.BioconversionSubstrateDtos.*;
import com.bumi.agropastura.bioconversion.BioconversionSubstrateService.Targets;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BioconversionSubstrateTest {

    private static Authentication authFor(UUID userId) {
        Jwt jwt = new Jwt("tok", Instant.now(), Instant.now().plusSeconds(60),
                Map.of("alg", "none"), Map.of("sub", userId.toString()));
        return new UsernamePasswordAuthenticationToken(jwt, "n/a", List.of());
    }

    @Test
    void conversionRatio_returnsNullWhenInputMissingOrZero() {
        assertNull(BioconversionSubstrateService.computeConversionRatio(new BigDecimal("12.5"), null));
        assertNull(BioconversionSubstrateService.computeConversionRatio(new BigDecimal("12.5"), BigDecimal.ZERO));
        assertNull(BioconversionSubstrateService.computeConversionRatio(null, new BigDecimal("100")));
        assertEquals(0, new BigDecimal("0.2000").compareTo(
                BioconversionSubstrateService.computeConversionRatio(new BigDecimal("20"), new BigDecimal("100"))));
    }

    @Test
    void advisoryFlags_leaveNullTargetsAndNullReadingsSilent() {
        Targets targets = new Targets(
                new BigDecimal("25"), new BigDecimal("32"),
                new BigDecimal("60"), new BigDecimal("80"),
                new BigDecimal("1200"),
                new BigDecimal("60"), new BigDecimal("75")
        );
        // All null readings produce zero flags (no coercion to 0)
        assertTrue(BioconversionSubstrateService.evaluateAdvisoryFlags(null, null, null, null, targets).isEmpty());
        // Null targets produce zero flags
        Targets emptyTargets = new Targets(null, null, null, null, null, null, null);
        assertTrue(BioconversionSubstrateService.evaluateAdvisoryFlags(
                new BigDecimal("10"), new BigDecimal("20"), new BigDecimal("5000"), new BigDecimal("10"), emptyTargets).isEmpty());
        // Out-of-band readings return exact advisory flags
        List<String> flags = BioconversionSubstrateService.evaluateAdvisoryFlags(
                new BigDecimal("35"), new BigDecimal("50"), new BigDecimal("1500"), new BigDecimal("80"), targets);
        assertEquals(List.of("TEMP_ABOVE_TARGET", "RH_BELOW_TARGET", "CO2_ABOVE_TARGET", "MOISTURE_ABOVE_TARGET"), flags);
    }

    @Test
    void moduleDisabled_returnsAccessDenied() {
        UUID userId = UUID.randomUUID();
        UUID farmId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        Farm farm = new Farm();
        farm.setId(farmId);
        farm.setOrganizationId(orgId);

        FarmAccessGuard guard = mock(FarmAccessGuard.class);
        ModuleConfigService modules = mock(ModuleConfigService.class);
        FarmMapper farms = mock(FarmMapper.class);
        BioconversionSubstrateService service = mock(BioconversionSubstrateService.class);
        IdempotencyService idempotency = mock(IdempotencyService.class);

        when(farms.selectById(farmId)).thenReturn(farm);
        doThrow(new AccessDeniedException("module not enabled: bioconversion_substrate"))
                .when(modules).requireEnabled(orgId, "bioconversion_substrate");

        BioconversionSubstrateController ctrl =
                new BioconversionSubstrateController(guard, modules, farms, service, idempotency);

        assertThrows(AccessDeniedException.class, () -> ctrl.listBatches(authFor(userId), farmId, null));
        verify(guard).requireScope(userId, farmId, Role.FIELD_OPERATOR, "bioconversion");
        verify(service, never()).listBatches(any(), any());
    }

    @Test
    void crossFarmOrMissingScope_returnsAccessDenied() {
        UUID userId = UUID.randomUUID();
        UUID farmId = UUID.randomUUID();

        FarmAccessGuard guard = mock(FarmAccessGuard.class);
        ModuleConfigService modules = mock(ModuleConfigService.class);
        FarmMapper farms = mock(FarmMapper.class);
        BioconversionSubstrateService service = mock(BioconversionSubstrateService.class);
        IdempotencyService idempotency = mock(IdempotencyService.class);

        doThrow(new AccessDeniedException("access denied"))
                .when(guard).requireScope(userId, farmId, Role.FIELD_OPERATOR, "bioconversion");

        BioconversionSubstrateController ctrl =
                new BioconversionSubstrateController(guard, modules, farms, service, idempotency);

        assertThrows(AccessDeniedException.class, () -> ctrl.listUnits(authFor(userId), farmId));
        verify(modules, never()).requireEnabled(any(), any());
    }

    @Test
    void climateReading_allNullRejected() {
        UUID farmId = UUID.randomUUID();
        UUID unitId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        org.springframework.jdbc.core.JdbcTemplate jdbc = mock(org.springframework.jdbc.core.JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(unitId), eq(farmId))).thenReturn(1);

        BioconversionSubstrateService service = new BioconversionSubstrateService(jdbc, null, null);
        RecordSubstrateClimateRequest empty = new RecordSubstrateClimateRequest(
                OffsetDateTime.now(), null, null, null, null);
        assertThrows(IllegalArgumentException.class, () -> service.recordClimate(farmId, userId, unitId, empty));
    }
}
