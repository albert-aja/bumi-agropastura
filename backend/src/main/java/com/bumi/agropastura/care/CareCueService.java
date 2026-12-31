package com.bumi.agropastura.care;

import com.bumi.agropastura.care.CareCueDtos.CareCueListDto;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.service.ModuleConfigService;
import com.bumi.agropastura.settings.RuntimeCalcConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Collects the cues of one farm from every {@link CueRule}. Cues are computed on read and never stored.
 * Deliberately not transactional: a rule whose query fails must not abort the queries of the others.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CareCueService {

    private static final String SETTINGS = "care.cues";

    private final List<CueRule> rules;
    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    /** Every member of the farm may read; each rule is limited to the caller's scopes and enabled modules. */
    public CareCueListDto list(UUID userId, UUID farmId) {
        guard.effectiveRole(userId, farmId).orElseThrow(() -> new AccessDeniedException("access denied"));
        Farm farm = farms.selectById(farmId);
        ZoneId zone = ZoneId.of(farm.getTimezone());
        Instant now = clock.instant();
        CareCueConfig config = RuntimeCalcConfig
                .resolveForFarm(jdbc, SETTINGS, now.atZone(zone).toLocalDate(), farmId)
                .map(row -> CareCueConfig.from(row.config(), row.placeholder()))
                .orElseGet(() -> CareCueConfig.from(Map.of()));
        List<CareCueDto> cues = collect(new CueContext(farmId, zone, now, config),
                guard.effectiveScopes(userId, farmId),
                module -> modules.isEnabled(farm.getOrganizationId(), module));
        return new CareCueListDto(now.atOffset(ZoneOffset.UTC), cues, config.recentSprayHours());
    }

    /** Cues that have not ended and start within the horizon, earliest first. */
    List<CareCueDto> collect(CueContext ctx, Set<String> scopes, Predicate<String> moduleEnabled) {
        Integer days = ctx.config().horizonDays();
        Instant horizon = days == null ? Instant.MAX : ctx.now().plus(Duration.ofDays(days));
        List<CareCueDto> out = new ArrayList<>();
        for (CueRule rule : rules) {
            if (!(scopes.contains("all") || scopes.contains(rule.scope())) || rule.modules().stream().noneMatch(moduleEnabled)) {
                continue;
            }
            try {
                for (CareCueDto cue : rule.cues(ctx)) {
                    if (cue.showUntil().toInstant().isAfter(ctx.now())
                            && cue.showFrom().toInstant().isBefore(horizon)) {
                        out.add(cue);
                    }
                }
            } catch (RuntimeException e) {
                log.warn("care cue rule {} failed for farm {}", rule.getClass().getName(), ctx.farmId(), e);
            }
        }
        out.sort(Comparator.comparing((CareCueDto c) -> c.showFrom().toInstant()).thenComparing(CareCueDto::id));
        return out;
    }
}
