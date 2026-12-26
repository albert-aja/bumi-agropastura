package com.bumi.agropastura.iot;

import com.bumi.agropastura.dto.PositionDtos.FixDto;
import com.bumi.agropastura.dto.PositionDtos.TrackerDto;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Where animals and tractors are. Read only. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class PositionController {

    private final FarmAccessGuard guard;
    private final PositionViewService positions;

    @GetMapping("/farms/{farmId}/positions")
    public List<TrackerDto> trackers(@PathVariable UUID farmId, Authentication auth) {
        guard.requireScope(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR, "sensors");
        return positions.trackers(farmId);
    }

    @GetMapping("/farms/{farmId}/positions/{deviceId}/track")
    public List<FixDto> track(@PathVariable UUID farmId, @PathVariable UUID deviceId, Authentication auth) {
        guard.requireScope(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR, "sensors");
        return positions.track(farmId, deviceId);
    }
}
