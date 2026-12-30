package com.bumi.agropastura.iot;

import com.bumi.agropastura.dto.PositionDtos.FixDto;
import com.bumi.agropastura.dto.PositionDtos.PaddockAlertDto;
import com.bumi.agropastura.dto.PositionDtos.TrackerDto;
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

/** Where animals and tractors are. Read only. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class PositionController {

    private static final String WATER_IOT = "water_iot";

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final PositionViewService positions;

    private void requireWaterIot(Authentication auth, UUID farmId) {
        guard.requireScope(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR, "sensors");
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        modules.requireEnabled(farm.getOrganizationId(), WATER_IOT);
    }

    @GetMapping("/farms/{farmId}/positions")
    public List<TrackerDto> trackers(@PathVariable UUID farmId, Authentication auth) {
        requireWaterIot(auth, farmId);
        return positions.trackers(farmId);
    }

    @GetMapping("/farms/{farmId}/positions/{deviceId}/track")
    public List<FixDto> track(@PathVariable UUID farmId, @PathVariable UUID deviceId, Authentication auth) {
        requireWaterIot(auth, farmId);
        return positions.track(farmId, deviceId);
    }

    @GetMapping("/farms/{farmId}/positions/{deviceId}/paddock-alerts")
    public List<PaddockAlertDto> paddockAlerts(@PathVariable UUID farmId, @PathVariable UUID deviceId, Authentication auth) {
        requireWaterIot(auth, farmId);
        return positions.paddockAlerts(farmId, deviceId);
    }
}
