package com.bumi.agropastura.care.rules;

import com.bumi.agropastura.care.CareCueConfig;
import com.bumi.agropastura.care.CareCueDto;
import com.bumi.agropastura.care.CueContext;
import com.bumi.agropastura.care.CueRule;
import com.bumi.agropastura.service.HerdEventService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Date;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Age reminders of poultry flocks with a placement date: brooding, the change of feed stage and late-growth
 * heat. The ages come from the flock's assigned species profile; without one there is no cue, so a layer and a
 * broiler never share values.
 */
@Component
@RequiredArgsConstructor
public class FlockRules implements CueRule {

    /** Days the feed-stage reminder stays up. */
    private static final int FEED_CHANGE_DAYS_SHOWN = 3;

    private final JdbcTemplate jdbc;

    @Override
    public String module() {
        return "livestock";
    }

    @Override
    public String scope() {
        return "livestock";
    }

    @Override
    public List<CareCueDto> cues(CueContext ctx) {
        LocalDate today = ctx.today();
        Integer horizon = ctx.config().horizonDays();
        int openDays = horizon == null ? 1 : Math.max(horizon, 1);
        List<CareCueDto> out = new ArrayList<>();
        jdbc.query("select g.id, g.name, g.placed_on, g.placed_age_days, " + HerdEventService.HEAD_COUNT
                        + " as head_count, (select p.code from herd_profile_assignments a"
                        + "   join species_profile_versions v on v.id = a.species_profile_version_id"
                        + "   join species_profiles p on p.id = v.species_profile_id"
                        + "   where a.farm_id = g.farm_id and a.group_id = g.id and a.effective_from <= ?"
                        + "   order by a.effective_from desc, a.created_at desc, a.id desc limit 1) as profile"
                        + " from animal_groups g where g.farm_id = ? and g.species = 'poultry'"
                        + " and g.placed_on is not null order by g.name",
                rs -> {
                    String profile = rs.getString("profile");
                    if (profile == null || rs.getLong("head_count") <= 0) return;
                    CareCueConfig.FlockStages stages = ctx.config().flock(profile);
                    UUID herd = rs.getObject("id", UUID.class);
                    String name = rs.getString("name");
                    LocalDate placedOn = rs.getDate("placed_on").toLocalDate();
                    LocalDate hatched = placedOn.minusDays(rs.getInt("placed_age_days"));
                    Integer brooding = stages.broodingUntilDay();
                    if (brooding != null) {
                        add(out, ctx, "BROODING_CHECK", herd, name, hatched, placedOn,
                                placedOn, hatched.plusDays(brooding + 1L));
                    }
                    Integer grower = stages.growerFromDay();
                    if (grower != null) {
                        LocalDate day = hatched.plusDays(grower);
                        add(out, ctx, "FEED_STAGE_CHANGE", herd, name, hatched, placedOn,
                                day, day.plusDays(FEED_CHANGE_DAYS_SHOWN));
                    }
                    Integer late = stages.lateGrowthFromDay();
                    if (late != null) {
                        LocalDate day = hatched.plusDays(late);
                        LocalDate from = day.isBefore(placedOn) ? placedOn : day;
                        // no end age: it stays up as long as the horizon reaches
                        add(out, ctx, "LATE_GROWTH_HEAT", herd, name, hatched, placedOn,
                                from, (from.isAfter(today) ? from : today).plusDays(openDays));
                    }
                },
                Date.valueOf(today), ctx.farmId());
        return out;
    }

    /** Adds the cue unless it ends before it starts; nothing shows before the flock arrived. */
    private static void add(List<CareCueDto> out, CueContext ctx, String code, UUID herd, String name,
                            LocalDate hatched, LocalDate placedOn, LocalDate from, LocalDate until) {
        LocalDate start = from.isBefore(placedOn) ? placedOn : from;
        if (!start.isBefore(until)) return;
        out.add(CareCueDto.of(code, "herd", herd, name, ctx.dayStart(start), ctx.dayStart(until),
                Map.of("ageDays", (int) ChronoUnit.DAYS.between(hatched, start)), ctx.config().placeholder()));
    }
}
