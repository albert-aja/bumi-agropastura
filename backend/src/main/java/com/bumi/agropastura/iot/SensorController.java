package com.bumi.agropastura.iot;

import com.bumi.agropastura.dto.SensorDtos.*;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Sensor values for the screens. Read only. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class SensorController {

    private final FarmAccessGuard guard;
    private final SensorViewService sensors;

    @GetMapping("/farms/{farmId}/sensors")
    public List<SensorPlaceDto> places(Authentication auth, @PathVariable UUID farmId) {
        guard.requireScope(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR, "sensors");
        return sensors.places(farmId);
    }

    @GetMapping("/farms/{farmId}/sensors/{targetType}/{targetId}/history")
    public SensorHistoryDto history(Authentication auth, @PathVariable UUID farmId, @PathVariable String targetType,
                                    @PathVariable UUID targetId, @RequestParam String channel,
                                    @RequestParam String range) {
        guard.requireScope(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR, "sensors");
        return sensors.history(farmId, targetType, targetId, channel, range);
    }
}
