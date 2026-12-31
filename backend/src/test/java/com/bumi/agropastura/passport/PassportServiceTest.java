package com.bumi.agropastura.passport;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.health.CareCaseService;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.milestones.MilestoneDtos.MilestoneEstimateDto;
import com.bumi.agropastura.milestones.MilestoneEstimatorService;
import com.bumi.agropastura.passport.PassportDtos.AssetPassportDto;
import com.bumi.agropastura.passport.PassportDtos.PassportCareCaseSummaryDto;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;

class PassportServiceTest {

    private FarmMapper farms;
    private ModuleConfigService modules;
    private CareCaseService careCases;
    private MilestoneEstimatorService milestones;
    private JdbcTemplate jdbc;
    private PassportService service;
    private UUID farmId;
    private UUID orgId;

    @BeforeEach
    void setUp() {
        farms = mock(FarmMapper.class);
        modules = mock(ModuleConfigService.class);
        careCases = mock(CareCaseService.class);
        when(careCases.activeSummariesForPassport(any(), any(), any())).thenReturn(List.of());
        milestones = mock(MilestoneEstimatorService.class);
        when(milestones.forAsset(any(), any(), any(), any(), any())).thenReturn(List.of());
        jdbc = mock(JdbcTemplate.class);
        Clock clock = Clock.fixed(Instant.parse("2026-12-30T03:00:00Z"), ZoneOffset.UTC);
        service = new PassportService(farms, modules, careCases, milestones, jdbc, new ObjectMapper(), clock,
                new com.bumi.agropastura.livestock.MotherCareReader(jdbc));
        farmId = UUID.randomUUID();
        orgId = UUID.randomUUID();
        Farm farm = new Farm();
        farm.setId(farmId);
        farm.setOrganizationId(orgId);
        farm.setName("Estate Alpha");
        farm.setTimezone("UTC");
        when(farms.selectById(farmId)).thenReturn(farm);
    }

    @Test
    void damWithNoMatingOrBirthHasNoMotherStateAndNoNewborns() {
        UUID animalId = UUID.randomUUID();
        when(jdbc.queryForList(contains("from lvs_animals a"), eq(animalId), eq(farmId)))
                .thenReturn(List.of(Map.of("tag", "C-1", "species", "cattle", "status", "active")));

        AssetPassportDto passport = service.getPassport(farmId, "animal", animalId, Role.FIELD_OPERATOR);

        assertNull(passport.motherState());
        assertTrue(passport.newborns().isEmpty());
    }

    @Test
    void rejectsUnsupportedType() {
        assertThrows(IllegalArgumentException.class, () -> PassportService.normalizeType("tractor"));
        assertThrows(IllegalArgumentException.class, () -> PassportService.normalizeType(""));
    }

    @Test
    void crossFarmOrMissingZoneThrowsAccessDenied() {
        UUID missingZone = UUID.randomUUID();
        when(jdbc.queryForList(contains("from zones z"), eq(missingZone), eq(farmId))).thenReturn(List.of());
        assertThrows(AccessDeniedException.class,
                () -> service.getPassport(farmId, "zone", missingZone, Role.OWNER));
    }

    @Test
    @SuppressWarnings("unchecked")
    void masksCostRollupForSupervisorAndDisabledAgBusiness() {
        UUID herdId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        when(jdbc.queryForList(contains("from animal_groups g"), eq(herdId), eq(farmId)))
                .thenReturn(List.of(Map.of(
                        "id", herdId, "code", "H-01", "name", "Cattle Lot 1",
                        "species", "cattle", "pen_id", UUID.randomUUID(),
                        "pen_code", "P1", "pen_name", "Pen 1")));
        when(jdbc.queryForList(contains("from lvs_animals"), eq(farmId), eq(herdId))).thenReturn(List.of());
        when(jdbc.queryForList(contains("from livestock_events"), any(Object[].class))).thenReturn(List.of());
        when(jdbc.queryForList(contains("from quarantine_holds"), eq(farmId), eq(herdId))).thenReturn(List.of());
        when(jdbc.queryForList(contains("from trace_lots"), any(Object[].class))).thenReturn(List.of());
        when(jdbc.queryForList(contains("from calculation_results"), any(Object[].class)))
                .thenReturn(List.of(Map.of(
                        "run_id", runId,
                        "outputs", "{\"unitCostPerKg\":12500,\"totalCost\":2500000,\"breakevenPricePerKg\":14000,\"currency\":\"IDR\"}",
                        "period_end", Date.valueOf(LocalDate.of(2026, 12, 29)))));

        // Supervisor with ag_business enabled -> costRollup MUST be null
        when(modules.isEnabled(orgId, "ag_business")).thenReturn(true);
        AssetPassportDto sup = service.getPassport(farmId, "herd", herdId, Role.SUPERVISOR);
        assertNull(sup.costRollup());

        // Manager with ag_business disabled -> costRollup MUST be null
        when(modules.isEnabled(orgId, "ag_business")).thenReturn(false);
        AssetPassportDto mgrOff = service.getPassport(farmId, "herd", herdId, Role.MANAGER);
        assertNull(mgrOff.costRollup());

        // Manager with ag_business enabled -> costRollup populated
        when(modules.isEnabled(orgId, "ag_business")).thenReturn(true);
        AssetPassportDto mgrOn = service.getPassport(farmId, "herd", herdId, Role.MANAGER);
        assertNotNull(mgrOn.costRollup());
        assertEquals(runId, mgrOn.costRollup().runId());
        assertEquals(0, new BigDecimal("12500").compareTo(mgrOn.costRollup().unitCostPerKg()));
        assertEquals(0, new BigDecimal("2500000").compareTo(mgrOn.costRollup().totalCost()));
    }

    @Test
    void herdPassportIncludesActiveCareCases() {
        UUID herdId = UUID.randomUUID();
        UUID caseId = UUID.randomUUID();
        UUID woId = UUID.randomUUID();
        when(jdbc.queryForList(contains("from animal_groups g"), eq(herdId), eq(farmId)))
                .thenReturn(List.of(Map.of(
                        "id", herdId, "code", "H-01", "name", "Cattle Lot 1",
                        "species", "cattle", "pen_id", UUID.randomUUID(),
                        "pen_code", "P1", "pen_name", "Pen 1")));
        when(jdbc.queryForList(contains("from lvs_animals"), eq(farmId), eq(herdId))).thenReturn(List.of());
        when(jdbc.queryForList(contains("from livestock_events"), any(Object[].class))).thenReturn(List.of());
        when(jdbc.queryForList(contains("from quarantine_holds"), eq(farmId), eq(herdId))).thenReturn(List.of());
        when(jdbc.queryForList(contains("from trace_lots"), any(Object[].class))).thenReturn(List.of());
        when(careCases.activeSummariesForPassport(farmId, herdId, null)).thenReturn(List.of(
                new PassportCareCaseSummaryDto(
                        caseId, "Mastitis", "critical", "active", true,
                        "Isolate and apply vet ointment twice daily.",
                        LocalDate.of(2026, 12, 29), LocalDate.of(2027, 1, 5),
                        woId, "assigned")));

        AssetPassportDto dto = service.getPassport(farmId, "herd", herdId, Role.FIELD_OPERATOR);
        assertEquals(1, dto.activeCareCases().size());
        assertEquals("Mastitis", dto.activeCareCases().get(0).conditionName());
        assertEquals("critical", dto.activeCareCases().get(0).severity());
        assertTrue(dto.activeCareCases().get(0).isolationRequired());
        assertEquals(woId, dto.activeCareCases().get(0).workOrderId());
    }

    @Test
    void waterUnitAssemblesCohortAndWithdrawalHold() {
        UUID unitId = UUID.randomUUID();
        UUID cohortId = UUID.randomUUID();
        when(jdbc.queryForList(contains("from water_units"), eq(unitId), eq(farmId)))
                .thenReturn(List.of(Map.of(
                        "id", unitId, "code", "P-01", "name", "Pond 1",
                        "unit_type", "earthen_pond", "water_type", "freshwater", "is_active", true)));
        when(jdbc.queryForList(contains("from aqua_cohorts"), eq(farmId), eq(unitId)))
                .thenReturn(List.of(Map.of(
                        "id", cohortId, "code", "COH-1", "status", "active",
                        "withdrawal_until_date", Date.valueOf(LocalDate.of(2027, 1, 5)),
                        "species_name", "Vannamei")));
        when(jdbc.queryForList(contains("from aqua_cohort_events"), any(Object[].class))).thenReturn(List.of());
        when(jdbc.queryForList(contains("from trace_lots"), any(Object[].class))).thenReturn(List.of());
        when(modules.isEnabled(orgId, "ag_business")).thenReturn(false);
        MilestoneEstimateDto est = new MilestoneEstimateDto(
                "aquaculture", "pond_target_size", "water_unit", unitId,
                "P-01", "Pond 1", "COH-1 · VANNAMEI", LocalDate.of(2027, 1, 20), 21,
                "upcoming", null, true, "12.0 g → 20 g");
        when(milestones.forAsset(farmId, orgId, "water_unit", unitId, LocalDate.of(2026, 12, 30)))
                .thenReturn(List.of(est));

        AssetPassportDto dto = service.getPassport(farmId, "water_unit", unitId, Role.FIELD_OPERATOR);
        assertEquals("water_unit", dto.assetType());
        assertEquals("P-01", dto.code());
        assertEquals("Vannamei", dto.activeProfileName());
        assertEquals(1, dto.activeHolds().size());
        assertEquals("WITHDRAWAL_HOLD_ACTIVE", dto.activeHolds().get(0).reasonCode());
        assertNull(dto.costRollup());
        assertTrue(dto.growthCurve().isEmpty());
        assertEquals(1, dto.milestones().size());
        assertEquals("pond_target_size", dto.milestones().get(0).milestoneCode());
    }
}
