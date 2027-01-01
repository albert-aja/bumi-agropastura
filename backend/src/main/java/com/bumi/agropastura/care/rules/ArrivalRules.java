package com.bumi.agropastura.care.rules;

import com.bumi.agropastura.care.CareCueDto;
import com.bumi.agropastura.care.CueContext;
import com.bumi.agropastura.care.CueRule;
import com.bumi.agropastura.service.HerdEventService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Watch reminders for animals that are new to a herd or newly weaned. Arrivals are purchases and heads received
 * through a movement trip; a herd gets one cue per arrival day. The weaning day is the birth date plus the
 * weaning age of the herd's assigned species profile.
 */
@Component
@RequiredArgsConstructor
public class ArrivalRules implements CueRule {

    /** Above this many weaned animals in one herd, the herd gets one cue instead of one per animal. */
    private static final int ANIMAL_CUES_PER_HERD = 5;

    private final JdbcTemplate jdbc;

    @Override
    public String module() {
        return "livestock";
    }

    @Override
    public String scope() {
        return "livestock";
    }

    private record Arrival(UUID herd, LocalDate on) {}

    private static final class Heads {
        String name;
        int count;
    }

    private record Weaned(UUID animal, String tag, String herdName, LocalDate on) {}

    @Override
    public List<CareCueDto> cues(CueContext ctx) {
        List<CareCueDto> out = new ArrayList<>();
        arrivals(ctx, out);
        weaned(ctx, out);
        return out;
    }

    private void arrivals(CueContext ctx, List<CareCueDto> out) {
        Integer days = ctx.config().arrivalWatchDays();
        if (days == null || days <= 0) return;
        Map<Arrival, Heads> arrivals = new LinkedHashMap<>();
        jdbc.query("select g.id, g.name, e.head, e.observed_at from livestock_events e"
                        + " join animal_groups g on g.id = e.group_id and g.farm_id = e.farm_id"
                        + " where e.farm_id = ? and e.head > 0 and e.observed_at >= ?"
                        + " and (e.event_type = 'purchase' or (e.event_type = 'transfer_in' and e.trip_id is not null))"
                        + " and " + HerdEventService.HEAD_COUNT + " > 0"
                        + " order by e.observed_at, g.name",
                rs -> {
                    LocalDate on = rs.getObject("observed_at", OffsetDateTime.class)
                            .atZoneSameInstant(ctx.zone()).toLocalDate();
                    Heads heads = arrivals.computeIfAbsent(new Arrival(rs.getObject("id", UUID.class), on),
                            k -> new Heads());
                    heads.name = rs.getString("name");
                    heads.count += rs.getInt("head");
                },
                ctx.farmId(), ctx.dayStart(ctx.today().minusDays(days)));
        arrivals.forEach((arrival, heads) -> {
            if (!arrival.on().plusDays(days).isAfter(ctx.today())) return;
            out.add(CareCueDto.of("NEW_ARRIVAL_WATCH", "herd", arrival.herd(), heads.name,
                    ctx.dayStart(arrival.on()), ctx.dayStart(arrival.on().plusDays(days)),
                    Map.of("arrivedOn", arrival.on().toString(), "heads", heads.count),
                    ctx.config().placeholder()));
        });
    }

    private void weaned(CueContext ctx, List<CareCueDto> out) {
        Integer days = ctx.config().postWeaningWatchDays();
        if (days == null || days <= 0) return;
        LocalDate today = ctx.today();
        Integer horizon = ctx.config().horizonDays();
        LocalDate last = today.plusDays(horizon == null ? 0 : horizon);
        Map<UUID, List<Weaned>> herds = new LinkedHashMap<>();
        jdbc.query("select * from (select n.id, n.tag, g.id as group_id, g.name, n.birth_date,"
                        + " (select v.weaning_age_days from herd_profile_assignments a"
                        + "   join species_profile_versions v on v.id = a.species_profile_version_id"
                        + "   where a.farm_id = g.farm_id and a.group_id = g.id and a.effective_from <= ?"
                        + "   order by a.effective_from desc, a.created_at desc, a.id desc limit 1) as weaning"
                        + " from lvs_animals n join animal_groups g on g.id = n.group_id and g.farm_id = n.farm_id"
                        + " where n.farm_id = ? and n.status = 'active' and n.birth_date is not null) w"
                        + " where w.weaning is not null order by w.name, w.birth_date, w.tag",
                rs -> {
                    LocalDate on = rs.getDate("birth_date").toLocalDate().plusDays(rs.getInt("weaning"));
                    if (on.isAfter(last) || !on.plusDays(days).isAfter(today)) return;
                    herds.computeIfAbsent(rs.getObject("group_id", UUID.class), k -> new ArrayList<>())
                            .add(new Weaned(rs.getObject("id", UUID.class), rs.getString("tag"),
                                    rs.getString("name"), on));
                },
                java.sql.Date.valueOf(today), ctx.farmId());
        herds.forEach((herd, animals) -> {
            if (animals.size() > ANIMAL_CUES_PER_HERD) {
                // the animals are ordered by birth date, so by weaning day
                out.add(CareCueDto.of("POST_WEANING_WATCH", "herd", herd, animals.get(0).herdName(),
                        ctx.dayStart(animals.get(0).on()),
                        ctx.dayStart(animals.get(animals.size() - 1).on().plusDays(days)),
                        Map.of("count", animals.size()), ctx.config().placeholder()));
                return;
            }
            for (Weaned w : animals) {
                out.add(CareCueDto.of("POST_WEANING_WATCH", "animal", w.animal(), w.tag(),
                        ctx.dayStart(w.on()), ctx.dayStart(w.on().plusDays(days)),
                        Map.of("weanedOn", w.on().toString(), "groupId", herd.toString(), "tag", w.tag()),
                        ctx.config().placeholder()));
            }
        });
    }
}
