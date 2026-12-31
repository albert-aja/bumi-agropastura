package com.bumi.agropastura.health;

import com.bumi.agropastura.health.HealthDtos.*;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * Veterinary follow-ups that are still open. Calculated from the visits themselves: a later visit to the same
 * animal or herd closes one, and so does a person with a note.
 */
@Service
@RequiredArgsConstructor
public class VetFollowUpService {

    /**
     * A later visit closes a follow-up when it sets a date of its own or takes place no earlier than 3 days
     * before the due date, so an unrelated visit the next day does not hide it. A closure also covers every
     * later correction of its visit, as long as the follow-up date stays the same.
     */
    private static final String OPEN = "select v.id, v.group_id, g.code as group_code, v.animal_id,"
            + " a.tag as animal_tag, v.visit_date, v.follow_up_date, v.vet_name, v.reason, v.advisory_note"
            + " from current_vet_visits v"
            + " left join animal_groups g on g.id = v.group_id and g.farm_id = v.farm_id"
            + " left join lvs_animals a on a.id = v.animal_id"
            + " where v.farm_id = ? and v.follow_up_date is not null and v.follow_up_date <= ?"
            + " and (a.id is null or a.status = 'active')"
            + " and not exists (with recursive chain as ("
            + "                    select v.id, v.corrects_id, v.follow_up_date"
            + "                    union all select p.id, p.corrects_id, p.follow_up_date"
            + "                      from vet_visits p join chain on p.id = chain.corrects_id)"
            + "                  select 1 from chain join vet_follow_up_closures c on c.visit_id = chain.id"
            + "                   where chain.follow_up_date = v.follow_up_date)"
            + " and not exists (select 1 from current_vet_visits n"
            + "                  where n.farm_id = v.farm_id and n.observed_at > v.observed_at"
            + "                    and n.animal_id is not distinct from v.animal_id"
            + "                    and (v.animal_id is not null or n.group_id is not distinct from v.group_id)"
            + "                    and (n.follow_up_date is not null or n.visit_date >= v.follow_up_date - 3))"
            + " order by v.follow_up_date, v.id";

    private final JdbcTemplate jdbc;
    private final Clock clock;

    /** Overdue ones and those due within {@code horizonDays} of {@code today}, oldest first. */
    public List<VetFollowUpDto> open(UUID farmId, LocalDate today, int horizonDays) {
        return jdbc.query(OPEN, (rs, i) -> {
            LocalDate due = rs.getObject("follow_up_date", LocalDate.class);
            return new VetFollowUpDto(
                    rs.getObject("id", UUID.class),
                    rs.getObject("group_id", UUID.class),
                    rs.getString("group_code"),
                    rs.getObject("animal_id", UUID.class),
                    rs.getString("animal_tag"),
                    rs.getObject("visit_date", LocalDate.class),
                    due,
                    (int) ChronoUnit.DAYS.between(due, today),
                    rs.getString("vet_name"),
                    rs.getString("reason"),
                    rs.getString("advisory_note"));
        }, farmId, Date.valueOf(today.plusDays(horizonDays)));
    }

    /** The date on the farm, not on the server. */
    public LocalDate today(UUID farmId) {
        ZoneId zone = ZoneId.of(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId));
        return LocalDate.ofInstant(clock.instant(), zone);
    }

    @Transactional
    public VetFollowUpClosureDto close(UUID farmId, UUID visitId, VetFollowUpCloseRequest request, UUID user) {
        if (jdbc.queryForList("select 1 from vet_visits where id = ? and farm_id = ?", visitId, farmId).isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        if (jdbc.queryForList("select 1 from current_vet_visits where id = ? and follow_up_date is not null",
                visitId).isEmpty()) {
            throw new ConflictException("this visit has no open follow-up");
        }
        int added = jdbc.update("insert into vet_follow_up_closures (id, farm_id, visit_id, note, closed_by)"
                        + " values (?,?,?,?,?) on conflict (visit_id) do nothing",
                request.id(), farmId, visitId, request.note().trim(), user);
        if (added == 0) throw new ConflictException("this follow-up is already closed");
        return jdbc.queryForObject("select id, visit_id, note, created_at from vet_follow_up_closures where id = ?",
                (rs, i) -> new VetFollowUpClosureDto(rs.getObject("id", UUID.class),
                        rs.getObject("visit_id", UUID.class), rs.getString("note"),
                        rs.getObject("created_at", OffsetDateTime.class)), request.id());
    }
}
