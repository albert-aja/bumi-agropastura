package com.bumi.agropastura.care.rules;

import com.bumi.agropastura.care.CareCueDto;
import com.bumi.agropastura.care.CueContext;
import com.bumi.agropastura.care.CueRule;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Fasting reminders before a movement trip that has not left yet. A trip that goes there and back gives none.
 * A herd gets one cue per planned date; when only tagged animals of it travel, the cue names them.
 */
@Component
@RequiredArgsConstructor
public class FeedingRules implements CueRule {

    private final JdbcTemplate jdbc;

    @Override
    public String module() {
        return "livestock";
    }

    @Override
    public String scope() {
        return "livestock";
    }

    private record Key(UUID groupId, LocalDate plannedOn) {}

    private static final class Herd {
        String name;
        String species;
        boolean slaughter;
        boolean untagged;
        int heads;
        final TreeSet<String> tags = new TreeSet<>();
    }

    @Override
    public List<CareCueDto> cues(CueContext ctx) {
        Map<Key, Herd> herds = new LinkedHashMap<>();
        jdbc.query("select t.planned_on, t.purpose, g.id as group_id, g.name, g.species, m.tag, m.heads"
                        + " from lvs_trips t join ("
                        + "  select trip_id, group_id, null::text as tag, heads from lvs_trip_heads where farm_id = ?"
                        + "  union all"
                        + "  select a.trip_id, a.group_id, n.tag, 1 from lvs_trip_animals a"
                        + "    join lvs_animals n on n.id = a.animal_id where a.farm_id = ?"
                        + " ) m on m.trip_id = t.id"
                        + " join animal_groups g on g.id = m.group_id"
                        + " where t.farm_id = ? and t.status = 'draft' and t.purpose <> 'there_and_back'"
                        + " and t.planned_on >= ? order by t.planned_on, g.name",
                rs -> {
                    Key key = new Key(rs.getObject("group_id", UUID.class), rs.getDate("planned_on").toLocalDate());
                    Herd herd = herds.computeIfAbsent(key, k -> new Herd());
                    herd.name = rs.getString("name");
                    herd.species = rs.getString("species");
                    herd.slaughter |= "slaughter".equals(rs.getString("purpose"));
                    herd.heads += rs.getInt("heads");
                    String tag = rs.getString("tag");
                    if (tag == null) herd.untagged = true;
                    else herd.tags.add(tag);
                },
                ctx.farmId(), ctx.farmId(), ctx.farmId(), Date.valueOf(ctx.today()));

        List<CareCueDto> out = new ArrayList<>();
        herds.forEach((key, herd) -> {
            Integer days = ctx.config().fastingDaysBefore("poultry".equals(herd.species) ? "poultry" : "livestock");
            if (days == null) return;
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("reason", herd.slaughter ? "slaughter" : "transport");
            params.put("plannedOn", key.plannedOn().toString());
            params.put("heads", herd.heads);
            if (!herd.untagged) params.put("animalTags", List.copyOf(herd.tags));
            out.add(CareCueDto.of("HOLD_FEED", "herd", key.groupId(), herd.name,
                    ctx.dayStart(key.plannedOn().minusDays(days)), ctx.dayStart(key.plannedOn().plusDays(1)),
                    params, ctx.config().placeholder()));
        });
        return out;
    }
}
