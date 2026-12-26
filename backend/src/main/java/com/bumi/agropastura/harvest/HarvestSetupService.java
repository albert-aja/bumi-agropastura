package com.bumi.agropastura.harvest;

import com.bumi.agropastura.harvest.HarvestDtos.*;
import com.bumi.agropastura.mapper.LockMapper;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Mills, bunch weights and the start date. Rows are only added, never changed. */
@Service
@RequiredArgsConstructor
public class HarvestSetupService {

    private final JdbcTemplate jdbc;
    private final LockMapper lock;
    private final HarvestJobs jobs;

    public List<MillDto> mills(UUID farmId) {
        return jdbc.query("select id, name from mills where farm_id = ? order by lower(name)",
                (rs, i) -> new MillDto(rs.getObject("id", UUID.class), rs.getString("name")), farmId);
    }

    @Transactional
    public UUID addMill(UUID farmId, MillRequest r, UUID user) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into mills (id, farm_id, name, recorded_by) values (?,?,?,?)",
                id, farmId, r.name().strip(), user);
        return id;
    }

    /** Newest first. */
    public List<BunchWeightDto> bunchWeights(UUID farmId) {
        return jdbc.query("select id, zone_id, avg_kg, sample_bunches, effective_from from bunch_weights"
                        + " where farm_id = ? order by effective_from desc, created_at desc",
                (rs, i) -> new BunchWeightDto(rs.getObject("id", UUID.class), rs.getObject("zone_id", UUID.class),
                        rs.getBigDecimal("avg_kg"), rs.getInt("sample_bunches"),
                        rs.getObject("effective_from", LocalDate.class)), farmId);
    }

    /** Only a zone's first weight may be backdated, so old results do not change when a new sample is entered. */
    @Transactional
    public UUID addBunchWeight(UUID farmId, BunchWeightRequest r, UUID user) {
        lock(farmId);
        // A resend is checked first: by now it may look backdated.
        List<Boolean> sameRecord = jdbc.queryForList(
                "select farm_id = ? and zone_id = ? and recorded_by = ? from bunch_weights where id = ?",
                Boolean.class, farmId, r.zoneId(), user, r.id());
        if (!sameRecord.isEmpty()) {
            if (!sameRecord.get(0)) throw new ConflictException("record id already used");
            return r.id();
        }
        if (r.effectiveFrom().isBefore(jobs.today(farmId)) && Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from bunch_weights where zone_id = ?)", Boolean.class, r.zoneId()))) {
            throw new IllegalArgumentException("only the first bunch weight of a block may start in the past");
        }
        jdbc.update("insert into bunch_weights (id, farm_id, zone_id, avg_kg, sample_bunches, effective_from,"
                        + " recorded_by, created_at) values (?,?,?,?,?,?,?, clock_timestamp())",
                r.id(), farmId, r.zoneId(), r.avgKg(), r.sampleBunches(), r.effectiveFrom(), user);
        jobs.tripsWithZone(farmId, r.zoneId(), r.effectiveFrom(), null);
        return r.id();
    }

    public SettingsDto settings(UUID farmId) {
        return new SettingsDto(jdbc.query("select start_date from harvest_settings where farm_id = ?"
                        + " order by created_at desc limit 1",
                rs -> rs.next() ? rs.getObject(1, LocalDate.class) : null, farmId));
    }

    @Transactional
    public SettingsDto setStartDate(UUID farmId, SettingsRequest r, UUID user) {
        lock(farmId);
        if (r.startDate().isAfter(jobs.today(farmId))) {
            throw new IllegalArgumentException("the start date cannot be in the future");
        }
        // clock_timestamp, not now(): the newest row applies, and it must be the one that got the lock last
        jdbc.update("insert into harvest_settings (id, farm_id, start_date, recorded_by, created_at)"
                + " values (?,?,?,?, clock_timestamp())", UUID.randomUUID(), farmId, r.startDate(), user);
        jobs.everything(farmId);
        return new SettingsDto(r.startDate());
    }

    private void lock(UUID farmId) {
        lock.lock(farmId + ":harvest");
    }
}
