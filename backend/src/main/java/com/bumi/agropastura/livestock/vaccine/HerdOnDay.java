package com.bumi.agropastura.livestock.vaccine;

import com.bumi.agropastura.loss.LossDtos.LossType;
import com.bumi.agropastura.loss.LossReviewService;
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
    /** A rejected death never left the herd; its reversal cancels its head on the same day. */
    private static final String REMOVAL =
            "((e.event_type in ('mortality', 'sale', 'cull') or coalesce(e.product, '') = 'live_animal'"
                    + " or (e.event_type = 'transfer_out' and e.trip_id is not null))"
                    // a rejected trip death still left the herd with the trip; only its adjustment gives the head back
                    + " and (e.event_type = 'transfer_out' or not "
                    + LossReviewService.rejected(LossType.CATTLE_DEATH, "e") + "))";
    private static final String LEAVING = "(e.event_type = 'transfer_out' or " + REMOVAL + ")";

    private final JdbcTemplate jdbc;

    /** An animal as it is now. */
    record Animal(UUID id, UUID groupId, boolean active) {
    }

    private record Candidate(Animal animal, String tag, boolean unborn, boolean goneBefore, boolean inHerd) {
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
     * Refuses an animal that was born after {@code day}, had left the farm before it, or is not in the herd and
     * was not moved out of it since. Leaving on the day itself or later is fine: the shot may be synced late.
     */
    List<Animal> requireAnimals(UUID farmId, UUID groupId, LocalDate day, List<UUID> animalIds) {
        List<Candidate> found = jdbc.query("select a.id, a.tag, a.group_id, a.status = 'active' as active,"
                        + " coalesce(a.birth_date > ?, false) as unborn,"
                        // a removed animal keeps the herd it was removed from
                        + " exists (select 1 from livestock_events e where e.group_id = a.group_id"
                        + "   and e.animal_id = a.id and " + REMOVAL + " and " + EVENT_DAY + " < ?) as gone_before,"
                        + " (a.group_id = ? or exists (select 1 from livestock_events e where e.group_id = ?"
                        + "   and e.animal_id = a.id and e.event_type = 'transfer_out'"
                        + "   and " + EVENT_DAY + " >= ?)) as in_herd"
                        + " from lvs_animals a where a.farm_id = ? and a.id = any(?) order by a.tag",
                ps -> {
                    ps.setObject(1, day);
                    ps.setObject(2, day);
                    ps.setObject(3, groupId);
                    ps.setObject(4, groupId);
                    ps.setObject(5, day);
                    ps.setObject(6, farmId);
                    setIds(ps, 7, animalIds);
                },
                (rs, i) -> new Candidate(new Animal(rs.getObject("id", UUID.class),
                        rs.getObject("group_id", UUID.class), rs.getBoolean("active")),
                        rs.getString("tag"), rs.getBoolean("unborn"), rs.getBoolean("gone_before"),
                        rs.getBoolean("in_herd")));
        if (found.size() < animalIds.size()) throw new AccessDeniedException("access denied");
        for (Candidate c : found) {
            if (c.unborn()) throw new ConflictException("animal " + c.tag() + " was not born yet on that day");
            if (c.goneBefore()) {
                throw new ConflictException("animal " + c.tag() + " had already left the farm on that day");
            }
            if (!c.inHerd()) throw new ConflictException("animal " + c.tag() + " was not in this group on that day");
        }
        return found.stream().map(Candidate::animal).toList();
    }

    /**
     * Untagged heads that were in the herd at some time of the day: all heads there minus the tagged animals there.
     * Heads that left on the day itself were still there. Tagged animals are those active in the herd now, undone by
     * the named arrivals and departures since. An animal that got its tag after the day was an untagged head then,
     * unless the shot names it; one born after the day is in neither number.
     */
    int untaggedHeads(UUID groupId, LocalDate day, List<UUID> named) {
        String tagged = "(a.birth_date is null or a.birth_date <= ?)"
                + " and (livestock_day(a.farm_id, a.created_at) <= ? or a.id = any(?))";
        List<Integer> heads = jdbc.query("select g.initial_head"
                        + " + coalesce((select sum(livestock_head_delta(e)) from livestock_events e"
                        + "   where e.group_id = g.id"
                        + "   and (" + EVENT_DAY + " < ? or (" + EVENT_DAY + " = ? and not " + LEAVING + "))), 0)"
                        + " - (select count(*) from lvs_animals a where a.farm_id = g.farm_id and a.group_id = g.id"
                        + "   and a.status = 'active' and " + tagged + ")"
                        + " - coalesce((select sum(case when e.event_type = 'transfer_in' then -1 else 1 end)"
                        + "   from livestock_events e join lvs_animals a on a.id = e.animal_id"
                        + "   where e.group_id = g.id"
                        + "   and ((e.event_type = 'transfer_in' and " + EVENT_DAY + " > ?)"
                        + "     or (" + LEAVING + " and " + EVENT_DAY + " >= ?))"
                        + "   and " + tagged + "), 0) as untagged"
                        + " from animal_groups g where g.id = ?",
                ps -> {
                    ps.setObject(1, day);
                    ps.setObject(2, day);
                    ps.setObject(3, day);
                    ps.setObject(4, day);
                    setIds(ps, 5, named);
                    ps.setObject(6, day);
                    ps.setObject(7, day);
                    ps.setObject(8, day);
                    ps.setObject(9, day);
                    setIds(ps, 10, named);
                    ps.setObject(11, groupId);
                }, (rs, i) -> rs.getInt("untagged"));
        return Math.max(0, heads.get(0));
    }

    private static void setIds(PreparedStatement ps, int index, List<UUID> ids) throws SQLException {
        ps.setArray(index, ps.getConnection().createArrayOf("uuid", ids.toArray()));
    }
}
