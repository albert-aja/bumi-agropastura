package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.ApiDtos.SoilTestDto;
import com.bumi.agropastura.dto.ApiDtos.SoilTestRequest;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.platform.ModuleRecalcService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Append-only laboratory soil tests. A second test for the same sample date is a correction: the last one wins. */
@Service
@RequiredArgsConstructor
public class SoilTestService {

    private static final RowMapper<SoilTestDto> ROW = (rs, i) -> new SoilTestDto(rs.getObject("id", UUID.class),
            rs.getObject("zone_id", UUID.class), rs.getObject("sample_date", LocalDate.class),
            rs.getBigDecimal("ec_e_ds_m"), rs.getString("source"), rs.getString("quality"), rs.getString("notes"));

    private final JdbcTemplate jdbc;
    private final ModuleRecalcService recalc;
    private final FarmMapper farms;
    private final Clock clock;

    @Transactional
    public UUID add(Zone zone, SoilTestRequest r, UUID userId) {
        ZoneId tz = ZoneId.of(farms.selectById(zone.getFarmId()).getTimezone());
        if (r.sampleDate().isAfter(LocalDate.now(clock.withZone(tz))))
            throw new IllegalArgumentException("sampleDate must not be in the future");
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into soil_tests (id, farm_id, zone_id, sample_date, ec_e_ds_m, source, quality, notes, recorded_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)""", id, zone.getFarmId(), zone.getId(), r.sampleDate(), r.ecEDsM(),
                r.source(), r.quality(), r.notes(), userId);
        recalc.enqueueFrom(SalinityService.SALINITY, "zone", zone.getFarmId(), zone.getId(), r.sampleDate());
        return id;
    }

    /** The test in force on {@code date}: the latest sample on or before it. */
    public Optional<SoilTestDto> resolve(UUID zoneId, LocalDate date) {
        return jdbc.query("select * from soil_tests where zone_id = ? and sample_date <= ? "
                + "order by sample_date desc, seq desc limit 1", ROW, zoneId, date).stream().findFirst();
    }

    public List<SoilTestDto> list(UUID zoneId) {
        return jdbc.query("select * from soil_tests where zone_id = ? order by sample_date desc, seq desc", ROW, zoneId);
    }
}
