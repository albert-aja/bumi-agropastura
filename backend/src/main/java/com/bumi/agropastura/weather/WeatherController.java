package com.bumi.agropastura.weather;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.weather.WeatherDtos.WeatherForecastResponseDto;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class WeatherController {

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final WeatherSyncService weather;

    @GetMapping("/farms/{farmId}/weather/forecast")
    public WeatherForecastResponseDto forecast(Authentication auth, @PathVariable UUID farmId) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireRoleOrSpecialist(user, farmId, Role.FIELD_OPERATOR, java.util.Set.of(Role.AGRONOMIST), "water", "sensors");
        return weather.forecast(farms.selectById(farmId));
    }

    @PostMapping("/farms/{farmId}/weather/sync")
    public WeatherForecastResponseDto sync(Authentication auth, @PathVariable UUID farmId) {
        Farm farm = farm(auth, farmId, Role.MANAGER);
        weather.sync(farm, true);
        return weather.forecast(farm);
    }

    private Farm farm(Authentication auth, UUID farmId, Role min) {
        guard.requireScope(FarmAccessGuard.userId(auth), farmId, min, "water");
        return farms.selectById(farmId);
    }
}
