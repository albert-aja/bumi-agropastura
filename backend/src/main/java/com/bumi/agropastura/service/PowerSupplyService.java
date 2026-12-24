package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.ApiDtos.*;
import com.bumi.agropastura.engine.modules.hydraulics.CapacityModule;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.platform.ModuleRecalcService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * Power supplies, their limits and the rated power of the pumps on them (append-only versions; a correction is a new row).
 * Records only: nothing here switches anything. A change re-runs hydraulics.capacity for the planned days from today on.
 */
@Service
@RequiredArgsConstructor
public class PowerSupplyService {

    private final JdbcTemplate jdbc;
    private final FarmMapper farms;
    private final ModuleRecalcService recalc;
    private final Clock clock;

    @Transactional
    public UUID create(UUID farmId, PowerSupplyRequest r, UUID userId) {
        UUID id = UUID.randomUUID();
        // the code is unique per farm: a duplicate fails on the constraint without aborting the transaction
        if (jdbc.update("insert into power_supplies (id, farm_id, code, name, created_by) values (?, ?, ?, ?, ?) "
                + "on conflict (farm_id, code) do nothing", id, farmId, r.code(), r.name(), userId) == 0)
            throw new IllegalArgumentException("a power supply with this code already exists");
        addLimit(farmId, id, new PowerLimitRequest(r.effectiveFrom(), r.maxPowerW()), userId);
        return id;
    }

    @Transactional
    public UUID addLimit(UUID farmId, UUID supplyId, PowerLimitRequest r, UUID userId) {
        requireOnFarm("power_supplies", supplyId, farmId);
        UUID id = UUID.randomUUID();
        jdbc.update("insert into power_supply_versions (id, farm_id, power_supply_id, effective_from, max_power_w, created_by) "
                + "values (?, ?, ?, ?, ?, ?)", id, farmId, supplyId, Date.valueOf(r.effectiveFrom()), r.maxPowerW(), userId);
        reRun(farmId, r.effectiveFrom());
        return id;
    }

    @Transactional
    public UUID addLoad(UUID farmId, UUID supplyId, PowerLoadRequest r, UUID userId) {
        requireOnFarm("power_supplies", supplyId, farmId);
        requireOnFarm("pumps", r.pumpId(), farmId);
        UUID id = UUID.randomUUID();
        jdbc.update("insert into pump_power_versions (id, farm_id, pump_id, power_supply_id, effective_from, rated_power_w, created_by) "
                + "values (?, ?, ?, ?, ?, ?, ?)", id, farmId, r.pumpId(), supplyId, Date.valueOf(r.effectiveFrom()),
                r.ratedPowerW(), userId);
        reRun(farmId, r.effectiveFrom());
        return id;
    }

    /** Supplies with every stored limit and load version, newest first. */
    public List<PowerSupplyDto> list(UUID farmId) {
        return jdbc.query("select id, code, name from power_supplies where farm_id = ? order by code", (rs, i) -> {
            UUID id = rs.getObject("id", UUID.class);
            return new PowerSupplyDto(id, rs.getString("code"), rs.getString("name"),
                    jdbc.query("select id, effective_from, max_power_w from power_supply_versions where power_supply_id = ? "
                            + "order by effective_from desc, seq desc", (v, n) -> new PowerLimitDto(v.getObject("id", UUID.class),
                            v.getObject("effective_from", LocalDate.class), v.getBigDecimal("max_power_w")), id),
                    jdbc.query("select v.id, v.pump_id, p.code, v.effective_from, v.rated_power_w from pump_power_versions v "
                            + "join pumps p on p.id = v.pump_id where v.power_supply_id = ? "
                            + "order by p.code, v.effective_from desc, v.seq desc", (v, n) -> new PowerLoadDto(
                            v.getObject("id", UUID.class), v.getObject("pump_id", UUID.class), v.getString("code"),
                            v.getObject("effective_from", LocalDate.class), v.getBigDecimal("rated_power_w")), id));
        }, farmId);
    }

    private void requireOnFarm(String table, UUID id, UUID farmId) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("select exists (select 1 from " + table + " where id = ? and farm_id = ?)",
                Boolean.class, id, farmId))) throw new AccessDeniedException("access denied");
    }

    private void reRun(UUID farmId, LocalDate from) {
        Farm farm = farms.selectById(farmId);
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(farm.getTimezone())));
        recalc.enqueuePlannedFrom(CapacityModule.KEY, "farm", farmId, farmId, from.isBefore(today) ? today : from);
    }
}
