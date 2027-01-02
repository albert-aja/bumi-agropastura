package com.bumi.agropastura.forage;

import com.bumi.agropastura.forage.ForageDtos.*;
import com.bumi.agropastura.forage.ForageMath.HerdNeed;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.service.HerdEventService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Records measured grass, herd need and the minimum to leave, and works out the days of grazing left. */
@Service
@RequiredArgsConstructor
public class ForageService {

    private final JdbcTemplate jdbc;
    private final FarmMapper farms;
    private final Clock clock;

    @Transactional
    public MeasurementDto measure(UUID farmId, UUID user, MeasurementRequest r) {
        if (r.measuredOn().isAfter(farmToday(farmId))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A measurement cannot be in the future");
        }
        // the lock makes two corrections of the same row wait for each other
        requireOwn("select id from blocks where id = ? and farm_id = ? for update", r.blockId(), farmId);
        if (r.correctsId() != null) {
            if (!exists("select exists (select 1 from forage_measurements where id = ? and block_id = ? and farm_id = ?)",
                    r.correctsId(), r.blockId(), farmId)) {
                throw conflict("The corrected measurement is not from this paddock");
            }
            if (exists("select exists (select 1 from forage_measurements where corrects_id = ?)", r.correctsId())) {
                throw conflict("That measurement was already corrected");
            }
        }
        String note = r.note() == null || r.note().isBlank() ? null : r.note().trim();
        UUID id = jdbc.queryForObject("insert into forage_measurements (farm_id, block_id, measured_on, forage_kg_dm_ha,"
                        + " method, corrects_id, note, recorded_by) values (?, ?, ?, ?, ?, ?, ?, ?) returning id", UUID.class,
                farmId, r.blockId(), r.measuredOn(), r.forageKgDmHa(), r.method().name(), r.correctsId(), note, user);
        return new MeasurementDto(id, r.blockId(), null, r.measuredOn(), r.forageKgDmHa(), r.method(), r.correctsId(), note);
    }

    /** Recent active (not superseded by a correction) grass measurements for this farm, optionally filtered by paddock. */
    @Transactional(readOnly = true)
    public List<MeasurementDto> measurements(UUID farmId, UUID blockId) {
        String filter = blockId == null ? "" : " and fm.block_id = ?";
        Object[] args = blockId == null ? new Object[]{farmId} : new Object[]{farmId, blockId};
        return jdbc.query("select fm.id, fm.block_id, b.code as block_code, fm.measured_on, fm.forage_kg_dm_ha,"
                        + " fm.method, fm.corrects_id, fm.note"
                        + " from forage_measurements fm"
                        + " join blocks b on b.id = fm.block_id"
                        + " where fm.farm_id = ?" + filter
                        + " and not exists (select 1 from forage_measurements c where c.corrects_id = fm.id)"
                        + " order by fm.measured_on desc, fm.created_at desc limit 50",
                (rs, i) -> new MeasurementDto(
                        rs.getObject("id", UUID.class),
                        rs.getObject("block_id", UUID.class),
                        rs.getString("block_code"),
                        rs.getObject("measured_on", LocalDate.class),
                        rs.getBigDecimal("forage_kg_dm_ha"),
                        ForageMethod.valueOf(rs.getString("method")),
                        rs.getObject("corrects_id", UUID.class),
                        rs.getString("note")),
                args);
    }

    /** A later date is a planned change of need, so it is allowed. */
    @Transactional
    public NeedDto setNeed(UUID farmId, UUID user, NeedRequest r) {
        requireOwn("select id from animal_groups where id = ? and farm_id = ?", r.groupId(), farmId);
        String source = r.sourceNote().trim();
        UUID id = jdbc.queryForObject("insert into herd_forage_needs (farm_id, group_id, effective_from, kg_dm_head_day,"
                        + " source_note, recorded_by) values (?, ?, ?, ?, ?, ?) returning id", UUID.class,
                farmId, r.groupId(), r.effectiveFrom(), r.kgDmHeadDay(), source, user);
        return new NeedDto(id, r.groupId(), r.effectiveFrom(), r.kgDmHeadDay(), source);
    }

    @Transactional
    public MinResidualDto setMinResidual(UUID farmId, UUID blockId, MinResidualRequest r) {
        requireOwn("select id from blocks where id = ? and farm_id = ?", blockId, farmId);
        jdbc.update("update blocks set min_residual_kg_dm_ha = ? where id = ? and farm_id = ?",
                r.minResidualKgDmHa(), blockId, farmId);
        return new MinResidualDto(blockId, r.minResidualKgDmHa());
    }

    /** Every paddock of the farm, by code. Head counts are today's, also for an earlier {@code requestedAsOf}. */
    @Transactional(readOnly = true)
    public List<ForageBudgetDto> budget(UUID farmId, LocalDate requestedAsOf) {
        LocalDate asOf = requestedAsOf != null ? requestedAsOf : farmToday(farmId);
        Map<UUID, List<HerdNeed>> herds = new HashMap<>();
        jdbc.query("select gr.block_id, " + HerdEventService.HEAD_COUNT + " as heads, n.kg_dm_head_day"
                        + " from lvs_grazing gr join animal_groups g on g.id = gr.group_id"
                        + " left join lateral (select kg_dm_head_day from herd_forage_needs"
                        + "   where farm_id = g.farm_id and group_id = g.id and effective_from <= ?"
                        + "   order by effective_from desc, created_at desc limit 1) n on true"
                        + " where gr.farm_id = ? and gr.entered_on <= ? and (gr.exited_on is null or gr.exited_on > ?)",
                rs -> {
                    herds.computeIfAbsent(rs.getObject("block_id", UUID.class), k -> new ArrayList<>())
                            .add(new HerdNeed(rs.getInt("heads"), rs.getBigDecimal("kg_dm_head_day")));
                }, asOf, farmId, asOf, asOf);

        // grass measured before a herd came in or left has been eaten from since, so it no longer counts
        return jdbc.query("select b.id, b.code, b.area_m2, b.min_residual_kg_dm_ha, m.measured_on, m.forage_kg_dm_ha"
                        + " from blocks b"
                        + " left join lateral (select max(case when exited_on <= ? then exited_on else entered_on end)"
                        + "     as since from lvs_grazing"
                        + "   where farm_id = b.farm_id and block_id = b.id and entered_on <= ?) gr on true"
                        + " left join lateral (select fm.measured_on, fm.forage_kg_dm_ha from forage_measurements fm"
                        + "   where fm.farm_id = b.farm_id and fm.block_id = b.id and fm.measured_on <= ?"
                        + "     and (gr.since is null or fm.measured_on >= gr.since)"
                        + "     and not exists (select 1 from forage_measurements c where c.corrects_id = fm.id)"
                        + "   order by fm.measured_on desc, fm.created_at desc limit 1) m on true"
                        + " where b.farm_id = ? order by b.code",
                (rs, i) -> {
                    UUID blockId = rs.getObject("id", UUID.class);
                    LocalDate measuredOn = rs.getObject("measured_on", LocalDate.class);
                    Integer age = measuredOn == null ? null : (int) ChronoUnit.DAYS.between(measuredOn, asOf);
                    ForageMath.Result r = ForageMath.daysLeft(rs.getBigDecimal("forage_kg_dm_ha"),
                            rs.getBigDecimal("min_residual_kg_dm_ha"), rs.getBigDecimal("area_m2"),
                            herds.getOrDefault(blockId, List.of()));
                    return new ForageBudgetDto(blockId, rs.getString("code"), measuredOn, age, r.usableKgDm(),
                            r.dailyNeedKgDm(), age == null ? null : ForageMath.afterDays(r.daysLeft(), age),
                            r.missing(), rs.getBigDecimal("min_residual_kg_dm_ha"));
                }, asOf, asOf, asOf, farmId);
    }

    private LocalDate farmToday(UUID farmId) {
        return LocalDate.now(clock.withZone(ZoneId.of(farms.selectById(farmId).getTimezone())));
    }

    /** Another farm's record answers the same as one that does not exist. */
    private void requireOwn(String sql, UUID id, UUID farmId) {
        if (jdbc.queryForList(sql, UUID.class, id, farmId).isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
    }

    private boolean exists(String sql, Object... args) {
        return Boolean.TRUE.equals(jdbc.queryForObject(sql, Boolean.class, args));
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
