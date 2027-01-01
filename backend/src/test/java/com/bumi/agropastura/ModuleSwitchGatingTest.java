package com.bumi.agropastura;

import com.bumi.agropastura.controller.CoreOpsController;
import com.bumi.agropastura.dto.CoreOpsDtos.QuarantineRequest;
import com.bumi.agropastura.dto.CoreOpsDtos.ReleaseRequest;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.health.CareCaseService;
import com.bumi.agropastura.health.GateLogController;
import com.bumi.agropastura.health.GateLogDtos.GateCheckOutRequest;
import com.bumi.agropastura.health.GateLogDtos.GateLogRequest;
import com.bumi.agropastura.health.GateLogService;
import com.bumi.agropastura.health.HealthController;
import com.bumi.agropastura.health.HealthService;
import com.bumi.agropastura.iot.DeviceController;
import com.bumi.agropastura.iot.DeviceHealthService;
import com.bumi.agropastura.iot.DeviceService;
import com.bumi.agropastura.iot.PlaceController;
import com.bumi.agropastura.iot.PlaceService;
import com.bumi.agropastura.iot.PositionController;
import com.bumi.agropastura.iot.PositionViewService;
import com.bumi.agropastura.iot.SensorController;
import com.bumi.agropastura.iot.SensorViewService;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.CropOpsService;
import com.bumi.agropastura.service.CropTreatmentService;
import com.bumi.agropastura.service.FaunaAnalyticsService;
import com.bumi.agropastura.service.FaunaRationService;
import com.bumi.agropastura.service.HerdEventService;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Unit tests verifying water_iot and health_biosecurity org module switches actively gate controllers. */
class ModuleSwitchGatingTest {

    private static final UUID USER = UUID.randomUUID();
    private static final UUID ORG = UUID.randomUUID();
    private static final UUID FARM = UUID.randomUUID();
    private static final UUID GROUP = UUID.randomUUID();
    private static final UUID TARGET = UUID.randomUUID();

    private Authentication auth;
    private FarmAccessGuard guard;
    private FarmMapper farms;
    private ModuleConfigService modules;

    @BeforeEach
    void setup() {
        Jwt jwt = new Jwt("tok", Instant.now(), Instant.now().plusSeconds(3600),
                Map.of("alg", "none"), Map.of("sub", USER.toString()));
        auth = new TestingAuthenticationToken(jwt, null);

        guard = mock(FarmAccessGuard.class);
        farms = mock(FarmMapper.class);
        modules = mock(ModuleConfigService.class);

        Farm farm = new Farm();
        farm.setId(FARM);
        farm.setOrganizationId(ORG);
        when(farms.selectById(FARM)).thenReturn(farm);
        when(guard.accessibleFarms(USER)).thenReturn(List.of(farm));
        when(guard.requireAnyScope(eq(USER), eq(FARM), any(Role.class), any(String[].class)))
                .thenReturn(Role.MANAGER);
        when(guard.requireScope(eq(USER), eq(FARM), any(Role.class), anyString()))
                .thenReturn(Role.MANAGER);
    }

    @Test
    void waterIotSwitch_gatesDeviceSensorPositionAndPlaceEndpoints() {
        DeviceController devices = new DeviceController(
                guard, mock(DeviceService.class), mock(DeviceHealthService.class), farms, modules);
        SensorController sensors = new SensorController(guard, farms, modules, mock(SensorViewService.class));
        PositionController positions = new PositionController(guard, farms, modules, mock(PositionViewService.class));
        PlaceController places = new PlaceController(guard, farms, modules, mock(PlaceService.class));

        doThrow(new AccessDeniedException("module not enabled: water_iot"))
                .when(modules).requireEnabled(ORG, "water_iot");

        assertThrows(AccessDeniedException.class, () -> devices.list(auth, FARM, null));
        assertThrows(AccessDeniedException.class, () -> devices.health(auth, FARM));
        assertThrows(AccessDeniedException.class, () -> sensors.places(auth, FARM));
        assertThrows(AccessDeniedException.class, () -> sensors.history(auth, FARM, "zone", TARGET, "moisture", "24h"));
        assertThrows(AccessDeniedException.class, () -> positions.trackers(FARM, auth));
        assertThrows(AccessDeniedException.class, () -> positions.track(FARM, TARGET, auth));
        assertThrows(AccessDeniedException.class, () -> places.tanks(auth, FARM));
        assertThrows(AccessDeniedException.class, () -> places.coldRooms(auth, FARM));
        assertThrows(AccessDeniedException.class, () -> places.pumps(auth, FARM));

        // Re-enabling water_iot restores access
        org.mockito.Mockito.doNothing().when(modules).requireEnabled(ORG, "water_iot");
        assertDoesNotThrow(() -> devices.list(auth, FARM, null));
        assertDoesNotThrow(() -> sensors.places(auth, FARM));
        assertDoesNotThrow(() -> positions.trackers(FARM, auth));
        assertDoesNotThrow(() -> places.pumps(auth, FARM));
    }

    @Test
    void healthBiosecuritySwitch_gatesHealthAndQuarantineEndpoints() {
        HealthController health = new HealthController(
                guard, farms, modules, mock(HealthService.class),
                mock(com.bumi.agropastura.health.VetFollowUpService.class), mock(CareCaseService.class),
                mock(IdempotencyService.class));
        CoreOpsController coreOps = new CoreOpsController(
                guard, modules, mock(CropOpsService.class), mock(CropTreatmentService.class),
                mock(com.bumi.agropastura.cropprotection.ResistanceRotationService.class),
                mock(HerdEventService.class), mock(FaunaAnalyticsService.class), mock(FaunaRationService.class));

        when(modules.isEnabled(ORG, "livestock")).thenReturn(true);
        doThrow(new AccessDeniedException("module not enabled: health_biosecurity"))
                .when(modules).requireEnabled(ORG, "health_biosecurity");

        when(guard.requireRoleOrSpecialist(any(), any(), any(), any(), any(String[].class))).thenReturn(Role.OWNER);
        LocalDate today = LocalDate.now();
        assertThrows(AccessDeniedException.class, () -> health.listScouting(auth, FARM, today, today, null, null, null));
        assertThrows(AccessDeniedException.class, () -> health.listVetVisits(auth, FARM, today, today, null));
        assertThrows(AccessDeniedException.class, () -> health.auditPack(auth, FARM, today, today));
        assertThrows(AccessDeniedException.class, () -> coreOps.holds(auth, FARM, GROUP));
        assertThrows(AccessDeniedException.class,
                () -> coreOps.quarantine(auth, FARM, GROUP, new QuarantineRequest("suspect", OffsetDateTime.now())));
        assertThrows(AccessDeniedException.class,
                () -> coreOps.release(auth, FARM, GROUP, new ReleaseRequest(OffsetDateTime.now())));

        // Re-enabling health_biosecurity restores access
        org.mockito.Mockito.doNothing().when(modules).requireEnabled(ORG, "health_biosecurity");
        assertDoesNotThrow(() -> health.listScouting(auth, FARM, today, today, null, null, null));
        assertDoesNotThrow(() -> health.listVetVisits(auth, FARM, today, today, null));
        assertDoesNotThrow(() -> health.auditPack(auth, FARM, today, today));
        assertDoesNotThrow(() -> coreOps.holds(auth, FARM, GROUP));
    }

    @Test
    void healthBiosecuritySwitch_gatesTheGateLog() {
        GateLogController gate = new GateLogController(
                guard, farms, modules, mock(GateLogService.class), mock(IdempotencyService.class));
        doThrow(new AccessDeniedException("module not enabled: health_biosecurity"))
                .when(modules).requireEnabled(ORG, "health_biosecurity");

        var checkIn = new GateLogRequest(null, null, null, "visitor", "x", null, null, null, null, null, null,
                null, null, null, null);
        assertThrows(AccessDeniedException.class,
                () -> gate.listGateLogs(auth, FARM, null, null, null, null, null, null, null));
        assertThrows(AccessDeniedException.class, () -> gate.checkInAtGate(auth, FARM, null, checkIn));
        assertThrows(AccessDeniedException.class,
                () -> gate.checkOutAtGate(auth, FARM, GROUP, null, new GateCheckOutRequest(null, null, null)));

        org.mockito.Mockito.doNothing().when(modules).requireEnabled(ORG, "health_biosecurity");
        assertDoesNotThrow(() -> gate.listGateLogs(auth, FARM, null, null, null, null, null, null, null));
    }
}
