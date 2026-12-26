package com.bumi.agropastura.fire;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.fire.FireDtos.FireSettingsDto;
import com.bumi.agropastura.fire.FireDtos.UpdateFireSettingsRequest;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Organization-level fire watch settings. Missing row means defaults (10 km, 7 watch, 14 high). */
@Service
public class FireSettingsService {

    public static final FireSettings DEFAULTS = new FireSettings(10.0, 7, 14);

    public record FireSettings(double radiusKm, int watchDays, int highDays) {
    }

    private final JdbcTemplate jdbc;
    private final FarmMapper farms;
    private final FarmAccessGuard guard;
    private final RainSyncService rain;
    private final Clock clock;

    public FireSettingsService(JdbcTemplate jdbc, FarmMapper farms, FarmAccessGuard guard,
                               @Lazy RainSyncService rain, Clock clock) {
        this.jdbc = jdbc;
        this.farms = farms;
        this.guard = guard;
        this.rain = rain;
        this.clock = clock;
    }

    public FireSettings forFarm(UUID farmId) {
        Farm farm = farms.selectById(farmId);
        if (farm == null) return DEFAULTS;
        return jdbc.query("select radius_km, watch_days, high_days from fire_settings where organization_id = ?",
                        (rs, i) -> new FireSettings(rs.getDouble(1), rs.getInt(2), rs.getInt(3)),
                        farm.getOrganizationId())
                .stream().findFirst().orElse(DEFAULTS);
    }

    public FireSettingsDto get(UUID farmId, UUID userId) {
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        boolean canEdit = guard.isOrganizationManager(userId, farmId);
        return jdbc.query("select radius_km, watch_days, high_days, updated_at from fire_settings where organization_id = ?",
                        (rs, i) -> new FireSettingsDto(rs.getDouble(1), rs.getInt(2), rs.getInt(3),
                                false, canEdit, rs.getObject(4, OffsetDateTime.class)),
                        farm.getOrganizationId())
                .stream().findFirst()
                .orElse(new FireSettingsDto(DEFAULTS.radiusKm(), DEFAULTS.watchDays(), DEFAULTS.highDays(),
                        true, canEdit, null));
    }

    @Transactional
    public FireSettingsDto save(UUID farmId, UUID userId, UpdateFireSettingsRequest req) {
        if (!guard.isOrganizationManager(userId, farmId)) {
            throw new AccessDeniedException("only organization owner or manager can edit fire settings");
        }
        if (req.radiusKm() < 1.0 || req.radiusKm() > 50.0) {
            throw new IllegalArgumentException("radiusKm must be between 1 and 50");
        }
        if (req.watchDays() < 1 || req.watchDays() > 60) {
            throw new IllegalArgumentException("watchDays must be between 1 and 60");
        }
        if (req.highDays() < 2 || req.highDays() > 60) {
            throw new IllegalArgumentException("highDays must be between 2 and 60");
        }
        if (req.watchDays() >= req.highDays()) {
            throw new IllegalArgumentException("watchDays must be less than highDays");
        }
        Farm farm = farms.selectById(farmId);
        OffsetDateTime now = OffsetDateTime.now(clock);
        jdbc.update("""
                insert into fire_settings (organization_id, radius_km, watch_days, high_days, updated_by, updated_at)
                values (?, ?, ?, ?, ?, ?)
                on conflict (organization_id) do update set
                    radius_km = excluded.radius_km,
                    watch_days = excluded.watch_days,
                    high_days = excluded.high_days,
                    updated_by = excluded.updated_by,
                    updated_at = excluded.updated_at""",
                farm.getOrganizationId(), req.radiusKm(), req.watchDays(), req.highDays(), userId, now);

        List<Farm> orgFarms = farms.selectList(new LambdaQueryWrapper<Farm>()
                .eq(Farm::getOrganizationId, farm.getOrganizationId()));
        for (Farm f : orgFarms) {
            rain.reevaluateAlert(f.getId());
        }
        return new FireSettingsDto(req.radiusKm(), req.watchDays(), req.highDays(), false, true, now);
    }
}
