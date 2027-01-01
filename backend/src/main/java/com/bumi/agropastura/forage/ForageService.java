package com.bumi.agropastura.forage;

import com.bumi.agropastura.forage.ForageDtos.*;
import com.bumi.agropastura.mapper.FarmMapper;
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
import java.util.UUID;

/** Records measured grass, herd need and the minimum to leave. */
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
        return new MeasurementDto(id, r.blockId(), r.measuredOn(), r.forageKgDmHa(), r.method(), r.correctsId(), note);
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
