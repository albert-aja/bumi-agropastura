package com.bumi.agropastura.livestock.vaccine;

import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Who stood in a herd on a past day, worked out from the herd ledger. Days are the farm's calendar days. */
@Component
@RequiredArgsConstructor
class HerdOnDay {

    private static final String EVENT_DAY = "livestock_day(e.farm_id, e.observed_at)";
    private static final String REMOVAL =
            "(e.event_type in ('mortality', 'sale', 'cull') or e.product = 'live_animal')";

    private final JdbcTemplate jdbc;

    /** An animal as it is now. */
    record Animal(UUID id, UUID groupId, boolean active) {
    }

    private record Candidate(Animal animal, String tag, boolean goneBefore, boolean inHerd) {
    }

    LocalDate day(UUID farmId, Timestamp at) {
        return jdbc.queryForObject("select livestock_day(?, ?)", LocalDate.class, farmId, at);
    }

    LocalDate today(UUID farmId) {
        return jdbc.queryForObject("select livestock_day(?, now())", LocalDate.class, farmId);
    }

    /** The herds these animals stand in now. */
    List<UUID> currentHerds(UUID farmId, List<UUID> animalIds) {
        return jdbc.query("select distinct group_id from lvs_animals where farm_id = ? and id = any(?)",
                ps -> {
                    ps.setObject(1, farmId);
                    setIds(ps, 2, animalIds);
                }, (rs, i) -> rs.getObject("group_id", UUID.class));
    }

    /**
     * Refuses an animal that had left the farm before {@code day}, or that is not in the herd and was not moved
     * out of it since. Leaving on the day itself or later is fine: the shot may be synced late.
     */
    List<Animal> requireAnimals(UUID farmId, UUID groupId, LocalDate day, List<UUID> animalIds) {
        List<Candidate> found = jdbc.query("select a.id, a.tag, a.group_id, a.status = 'active' as active,"
                        // a removed animal keeps the herd it was removed from
                        + " exists (select 1 from livestock_events e where e.group_id = a.group_id"
                        + "   and e.animal_id = a.id and " + REMOVAL + " and " + EVENT_DAY + " < ?) as gone_before,"
                        + " (a.group_id = ? or exists (select 1 from livestock_events e where e.group_id = ?"
                        + "   and e.animal_id = a.id and e.event_type = 'transfer_out'"
                        + "   and " + EVENT_DAY + " >= ?)) as in_herd"
                        + " from lvs_animals a where a.farm_id = ? and a.id = any(?) order by a.tag",
                ps -> {
                    ps.setObject(1, day);
                    ps.setObject(2, groupId);
                    ps.setObject(3, groupId);
                    ps.setObject(4, day);
                    ps.setObject(5, farmId);
                    setIds(ps, 6, animalIds);
                },
                (rs, i) -> new Candidate(new Animal(rs.getObject("id", UUID.class),
                        rs.getObject("group_id", UUID.class), rs.getBoolean("active")),
                        rs.getString("tag"), rs.getBoolean("gone_before"), rs.getBoolean("in_herd")));
        if (found.size() < animalIds.size()) throw new AccessDeniedException("access denied");
        for (Candidate c : found) {
            if (c.goneBefore()) {
                throw new ConflictException("animal " + c.tag() + " had already left the farm on that day");
            }
            if (!c.inHerd()) throw new ConflictException("animal " + c.tag() + " was not in this group on that day");
        }
        return found.stream().map(Candidate::animal).toList();
    }

    /**
     * Head count at the end of the day minus the tagged animals there that day: those active in the herd now,
     * undone by the named transfers and removals dated later. An animal born later is in neither number.
     */
    int untaggedHeads(UUID groupId, LocalDate day) {
        String born = "(a.birth_date is null or a.birth_date <= ?)";
        Integer heads = jdbc.queryForObject("select g.initial_head"
                        + " + coalesce((select sum(livestock_head_delta(e)) from livestock_events e"
                        + "   where e.group_id = g.id and " + EVENT_DAY + " <= ?), 0)"
                        + " - (select count(*) from lvs_animals a where a.farm_id = g.farm_id and a.group_id = g.id"
                        + "   and a.status = 'active' and " + born + ")"
                        + " - coalesce((select sum(case when e.event_type = 'transfer_in' then -1 else 1 end)"
                        + "   from livestock_events e join lvs_animals a on a.id = e.animal_id"
                        + "   where e.group_id = g.id and " + EVENT_DAY + " > ? and " + born
                        + "   and (e.event_type in ('transfer_in', 'transfer_out') or " + REMOVAL + ")), 0)"
                        + " from animal_groups g where g.id = ?",
                Integer.class, day, day, day, day, groupId);
        return Math.max(0, heads);
    }

    private static void setIds(PreparedStatement ps, int index, List<UUID> ids) throws SQLException {
        ps.setArray(index, ps.getConnection().createArrayOf("uuid", ids.toArray()));
    }
}
