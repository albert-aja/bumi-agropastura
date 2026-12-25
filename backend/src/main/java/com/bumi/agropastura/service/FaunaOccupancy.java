package com.bumi.agropastura.service;

import com.bumi.agropastura.engine.modules.fauna.FaunaStockingModule.Group;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Who was in a pen on a farm-local day. Never reads the "current" head count: a late event changes past days.
 */
@Component
@RequiredArgsConstructor
public class FaunaOccupancy {

    /**
     * Pen of a group on day d: where the last movement up to d went, else where the first movement after d came from,
     * else the group's pen. Parameters: d, d, farm, d, d.
     */
    private static final String PEN_ON_DAY = """
            select g.id, g.code, g.species, g.initial_head,
                   coalesce(
                     (select e.to_pen_id from livestock_events e where e.group_id = g.id and e.event_type = 'movement'
                         and livestock_day(e.farm_id, e.observed_at) <= ?
                       order by e.observed_at desc, e.created_at desc limit 1),
                     (select e.from_pen_id from livestock_events e where e.group_id = g.id and e.event_type = 'movement'
                         and livestock_day(e.farm_id, e.observed_at) > ?
                       order by e.observed_at, e.created_at limit 1),
                     g.pen_id) as pen_id
              from animal_groups g
             where g.farm_id = ?
               and (livestock_day(g.farm_id, g.created_at) <= ?
                    or exists (select 1 from livestock_events e where e.group_id = g.id
                                and livestock_day(e.farm_id, e.observed_at) <= ?))
            """;

    private final JdbcTemplate jdbc;

    /** Groups with animals in the pen on {@code day}, with head count and latest group weighing as of that day. */
    public List<Group> occupants(UUID farmId, UUID penId, LocalDate day) {
        String sql = "with placed as (" + PEN_ON_DAY + """
                ), counted as (
                  select p.*, p.initial_head + coalesce((select sum(livestock_head_delta(e)) from livestock_events e
                          where e.group_id = p.id and livestock_day(e.farm_id, e.observed_at) <= ?), 0) as heads
                    from placed p
                   where p.pen_id = ?
                )
                select c.id, c.code, c.species, c.heads,
                       (select coalesce(sum(w.quantity * w.head) / sum(w.head), avg(w.quantity))
                          from livestock_events w
                         where w.group_id = c.id and w.event_type = 'weighing' and w.animal_id is null
                           and w.quantity > 0 and coalesce(w.uom, 'kg') = 'kg'
                           and livestock_day(w.farm_id, w.observed_at) <= ?
                         group by livestock_day(w.farm_id, w.observed_at)
                         order by livestock_day(w.farm_id, w.observed_at) desc limit 1) as avg_kg
                  from counted c
                 where c.heads > 0
                 order by c.code
                """;
        return jdbc.query(sql, (rs, i) -> {
            BigDecimal kg = rs.getBigDecimal("avg_kg");
            return new Group(rs.getString("id"), rs.getString("code"), rs.getString("species"), rs.getLong("heads"),
                    kg == null ? null : kg.doubleValue());
        }, day, day, farmId, day, day, day, penId, day);
    }

    /**
     * Pens whose history a change to this group on {@code day} alters: its pen on that day and every pen it moved to
     * afterwards (a late death before a move also changes the head count of the new pen).
     */
    public List<UUID> pensFrom(UUID farmId, UUID groupId, LocalDate day) {
        String sql = "with placed as (" + PEN_ON_DAY + """
                )
                select pen_id from placed where id = ?
                union
                select e.to_pen_id from livestock_events e
                 where e.group_id = ? and e.event_type = 'movement' and livestock_day(e.farm_id, e.observed_at) > ?
                """;
        return jdbc.queryForList(sql, UUID.class, day, day, farmId, day, day, groupId, groupId, day);
    }
}
