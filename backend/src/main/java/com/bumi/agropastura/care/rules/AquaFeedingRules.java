package com.bumi.agropastura.care.rules;

import com.bumi.agropastura.care.CareCueDto;
import com.bumi.agropastura.care.CueContext;
import com.bumi.agropastura.care.CueRule;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Fasting reminders before the planned harvest of an active cohort that is fed. */
@Component
@RequiredArgsConstructor
public class AquaFeedingRules implements CueRule {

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
        Integer days = ctx.config().fastingDaysBefore("aqua");
        if (days == null) return List.of();
        return jdbc.query("select c.id, c.code, c.water_unit_id, c.planned_harvest_on from aqua_cohorts c"
                        + " join aqua_profile_versions v on v.id = c.aqua_profile_version_id"
                        + " join aqua_profiles p on p.id = v.aqua_profile_id"
                        + " where c.farm_id = ? and c.status = 'active' and p.uses_feed"
                        + " and c.planned_harvest_on >= ? order by c.code",
                (rs, i) -> {
                    LocalDate plannedOn = rs.getDate("planned_harvest_on").toLocalDate();
                    return CareCueDto.of("HOLD_FEED", "aqua_cohort", rs.getObject("id", UUID.class),
                            rs.getString("code"), ctx.dayStart(plannedOn.minusDays(days)),
                            ctx.dayStart(plannedOn.plusDays(1)),
                            Map.of("reason", "harvest", "plannedOn", plannedOn.toString(),
                                    "waterUnitId", rs.getObject("water_unit_id", UUID.class).toString()),
                            ctx.config().placeholder());
                },
                ctx.farmId(), Date.valueOf(ctx.today()));
    }
}
