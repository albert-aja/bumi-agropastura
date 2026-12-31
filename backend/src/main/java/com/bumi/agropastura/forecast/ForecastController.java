package com.bumi.agropastura.forecast;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.forecast.ForecastDtos.ForecastRiskSummaryDto;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.Authentication;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/** Farm-scoped statistical range forecasts and unusual-value risk flags (advisory only). */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/forecasts")
@RequiredArgsConstructor
public class ForecastController {

    private static final String[] ANY_SCOPES = {"crop", "livestock", "inventory", "field_ops", "water"};

    private final FarmAccessGuard guard;
    private final ForecastService forecasts;

    @GetMapping("/summary")
    public ForecastRiskSummaryDto summary(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(defaultValue = "180") int lookbackDays,
            @RequestParam(defaultValue = "30") int horizonDays) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireAnyScope(user, farmId, Role.SUPERVISOR, ANY_SCOPES);
        String tz = guard.accessibleFarms(user).stream()
                .filter(f -> farmId.equals(f.getId()))
                .map(Farm::getTimezone)
                .filter(t -> t != null && !t.isBlank())
                .findFirst()
                .orElse("Asia/Jakarta");
        return forecasts.summary(farmId, LocalDate.now(ZoneId.of(tz)), lookbackDays, horizonDays);
    }
}
