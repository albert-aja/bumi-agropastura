package com.bumi.agropastura.care.rules;

import com.bumi.agropastura.care.CareCueDto;
import com.bumi.agropastura.care.CueContext;
import com.bumi.agropastura.care.CueRule;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Per cohort of a fed species (fish and crustaceans), the oldest harvest event still inside the look-back.
 */
@Component
@RequiredArgsConstructor
public class AquaHarvestAgeRule implements CueRule {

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
        Integer lookback = ctx.config().harvestLookbackHours();
        if (lookback == null) return List.of();
        return jdbc.query("""
                select c.id, c.code, c.water_unit_id, min(e.event_at) as oldest
                  from aqua_cohort_events e
                  join aqua_cohorts c on c.id = e.cohort_id and c.farm_id = e.farm_id
                  join aqua_profile_versions v on v.id = c.aqua_profile_version_id
                  join aqua_profiles p on p.id = v.aqua_profile_id
                 where e.farm_id = ? and e.event_type in ('cutting_harvest', 'full_harvest') and p.uses_feed
                   and e.event_at > ?
                   and not exists (select 1 from aqua_cohort_events k where k.corrects_event_id = e.id)
                 group by c.id, c.code, c.water_unit_id""",
                (rs, n) -> {
                    var at = rs.getTimestamp("oldest").toInstant().atOffset(ZoneOffset.UTC);
                    return HarvestAge.cue(ctx, "fish", "aqua_cohort", rs.getObject("id", UUID.class),
                            rs.getString("code"), at, "harvestedAt", at.toString(),
                            Map.of("waterUnitId", rs.getString("water_unit_id")));
                },
                ctx.farmId(), Timestamp.from(ctx.now().minus(Duration.ofHours(lookback))));
    }
}
