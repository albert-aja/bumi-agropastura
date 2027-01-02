package com.bumi.agropastura.iot;

import com.bumi.agropastura.dto.SensorDtos.*;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Sensor values for the screens. Read only. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class SensorController {

    private static final String WATER_IOT = "water_iot";

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final SensorViewService sensors;

    private void requireWaterIot(Authentication auth, UUID farmId) {
        guard.requireRoleOrSpecialist(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR,
                java.util.Set.of(Role.AGRONOMIST), "sensors");
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        modules.requireEnabled(farm.getOrganizationId(), WATER_IOT);
    }

    @GetMapping("/farms/{farmId}/sensors")
    public List<SensorPlaceDto> places(Authentication auth, @PathVariable UUID farmId) {
        requireWaterIot(auth, farmId);
        return sensors.places(farmId);
    }

    @GetMapping("/farms/{farmId}/sensors/{targetType}/{targetId}/history")
    public SensorHistoryDto history(Authentication auth, @PathVariable UUID farmId, @PathVariable String targetType,
                                    @PathVariable UUID targetId, @RequestParam String channel,
                                    @RequestParam String range) {
        requireWaterIot(auth, farmId);
        return sensors.history(farmId, targetType, targetId, channel, range);
    }

    @GetMapping("/farms/{farmId}/zones/{zoneId}/telemetry-diagnostics")
    public ZoneTelemetryDiagnosticsDto telemetryDiagnostics(Authentication auth, @PathVariable UUID farmId,
                                                            @PathVariable UUID zoneId) {
        requireWaterIot(auth, farmId);
        return sensors.telemetryDiagnostics(farmId, zoneId);
    }

    @GetMapping("/farms/{farmId}/sensors/rain-events")
    public List<RainEventDto> rainEvents(Authentication auth, @PathVariable UUID farmId,
                                         @RequestParam(defaultValue = "7") int days,
                                         @RequestParam(defaultValue = "60") int dryGapMinutes,
                                         @RequestParam(defaultValue = "false") boolean includeSimulated) {
        requireWaterIot(auth, farmId);
        return sensors.rainEvents(farmId, days, dryGapMinutes, includeSimulated);
    }
}
