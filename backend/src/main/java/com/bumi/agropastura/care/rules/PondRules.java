package com.bumi.agropastura.care.rules;

import com.bumi.agropastura.aquaculture.PondWaterStatusService;
import com.bumi.agropastura.care.CareCueDto;
import com.bumi.agropastura.care.CueContext;
import com.bumi.agropastura.care.CueRule;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Pond reminders: a water check before feeding while a recent reading is outside the limits of its cohorts,
 * size grading at fixed ages, and a feed-tray check for fed crustaceans.
 */
@Component
@RequiredArgsConstructor
public class PondRules implements CueRule {

    private final PondWaterStatusService water;
    private final JdbcTemplate jdbc;

    @Override
    public String module() {
        return "aquaculture";
    }

    @Override
    public String scope() {
        return "aquaculture";
    }

    @Override
    public List<CareCueDto> cues(CueContext ctx) {
        List<CareCueDto> out = new ArrayList<>(waterChecks(ctx));
        stocked(ctx, out);
        return out;
    }

    private List<CareCueDto> waterChecks(CueContext ctx) {
        var statuses = water.statuses(ctx.farmId(), ctx.now());
        if (statuses.isEmpty()) return List.of();
        Map<UUID, String> codes = new HashMap<>();
        jdbc.query("select id, code from water_units where farm_id = ?",
                rs -> { codes.put(rs.getObject("id", UUID.class), rs.getString("code")); },
                ctx.farmId());

        List<CareCueDto> out = new ArrayList<>();
        statuses.forEach((unit, status) -> out.add(CareCueDto.of("POND_WATER_CHECK", "water_unit", unit,
                codes.get(unit), status.readingAt(),
                status.readingAt().plus(PondWaterStatusService.FRESH_WINDOW),
                Map.of("reasons", status.reasons(), "readingAt", status.readingAt().toString()), false)));
        return out;
    }

    /** Days a grading reminder stays up. */
    private static final int GRADING_DAYS_SHOWN = 3;

    private void stocked(CueContext ctx, List<CareCueDto> out) {
        LocalDate today = ctx.today();
        Integer horizon = ctx.config().horizonDays();
        jdbc.query("select c.id, c.code, c.water_unit_id, c.start_date, p.code as species, p.commodity_group,"
                        + " p.uses_feed from aqua_cohorts c"
                        + " join aqua_profile_versions v on v.id = c.aqua_profile_version_id"
                        + " join aqua_profiles p on p.id = v.aqua_profile_id"
                        + " where c.farm_id = ? and c.status = 'active' order by c.code",
                rs -> {
                    UUID cohort = rs.getObject("id", UUID.class);
                    String code = rs.getString("code");
                    if ("crustacean".equals(rs.getString("commodity_group")) && rs.getBoolean("uses_feed")) {
                        out.add(CareCueDto.of("CHECK_FEED_TRAY", "aqua_cohort", cohort, code, ctx.dayStart(today),
                                ctx.dayStart(today.plusDays(horizon == null ? 1 : Math.max(horizon, 1))),
                                Map.of(), false));
                    }
                    Integer every = ctx.config().gradingEveryDays(rs.getString("species"));
                    if (every == null || every <= 0) return;
                    LocalDate start = rs.getDate("start_date").toLocalDate();
                    LocalDate last = today.plusDays(horizon == null ? every : horizon);
                    String unit = rs.getObject("water_unit_id", UUID.class).toString();
                    for (LocalDate day = start.plusDays(every); !day.isAfter(last); day = day.plusDays(every)) {
                        if (!day.plusDays(GRADING_DAYS_SHOWN).isAfter(today)) continue;
                        out.add(CareCueDto.of("GRADE_SIZES", "aqua_cohort", cohort, code, ctx.dayStart(day),
                                ctx.dayStart(day.plusDays(GRADING_DAYS_SHOWN)),
                                Map.of("ageDays", (int) ChronoUnit.DAYS.between(start, day), "waterUnitId", unit),
                                ctx.config().placeholder()));
                    }
                },
                ctx.farmId());
    }
}
