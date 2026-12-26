package com.bumi.agropastura.setup;

import com.bumi.agropastura.dto.PlaceDtos.PumpDto;
import com.bumi.agropastura.setup.SetupDtos.ManifoldDto;
import com.bumi.agropastura.setup.SetupDtos.WaterLineRequest;
import com.bumi.agropastura.setup.SetupDtos.WaterNetworkDto;
import com.bumi.agropastura.setup.SetupDtos.ZoneShare;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Sets up pumps, manifolds, irrigation lines, and zone allocation shares atomically (advisory records only). */
@Service
@RequiredArgsConstructor
public class WaterNetworkService {

    private final JdbcTemplate jdbc;

    public WaterNetworkDto network(UUID farmId) {
        List<PumpDto> pumps = jdbc.query(
                "select id, code, name from pumps where farm_id = ? order by code, id",
                (rs, i) -> new PumpDto(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name")),
                farmId);
        List<ManifoldDto> manifolds = jdbc.query(
                "select id, code, name from manifolds where farm_id = ? order by code, id",
                (rs, i) -> new ManifoldDto(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name")),
                farmId);
        return new WaterNetworkDto(pumps, manifolds);
    }

    @Transactional
    public UUID createWaterLine(UUID farmId, WaterLineRequest req) {
        boolean useExistingPump = req.pumpId() != null;
        boolean hasNewPump = notBlank(req.pumpCode()) && notBlank(req.pumpName());
        boolean anyNewPump = notBlank(req.pumpCode()) || notBlank(req.pumpName());
        if (useExistingPump == anyNewPump || (!useExistingPump && !hasNewPump)) {
            throw new IllegalArgumentException("provide either pumpId or both pumpCode and pumpName");
        }

        boolean useExistingManifold = req.manifoldId() != null;
        boolean hasNewManifold = notBlank(req.manifoldCode()) && notBlank(req.manifoldName());
        boolean anyNewManifold = notBlank(req.manifoldCode()) || notBlank(req.manifoldName());
        if (useExistingManifold == anyNewManifold || (!useExistingManifold && !hasNewManifold)) {
            throw new IllegalArgumentException("provide either manifoldId or both manifoldCode and manifoldName");
        }

        BigDecimal totalShare = BigDecimal.ZERO;
        Set<UUID> seenZones = new HashSet<>();
        for (ZoneShare zs : req.zones()) {
            if (!seenZones.add(zs.zoneId())) {
                throw new IllegalArgumentException("duplicate zoneId in water line allocation");
            }
            totalShare = totalShare.add(zs.share());
        }
        if (totalShare.compareTo(BigDecimal.ONE) > 0) {
            throw new SetupException("WATER_SHARE_OVER", "zone shares must add up to at most 1");
        }

        // Verify ownership of every referenced entity before inserting anything.
        if (useExistingPump) {
            requireInFarm("pumps", farmId, req.pumpId());
        }
        if (useExistingManifold) {
            requireInFarm("manifolds", farmId, req.manifoldId());
        }
        for (ZoneShare zs : req.zones()) {
            requireInFarm("zones", farmId, zs.zoneId());
        }

        UUID pumpId = useExistingPump
                ? req.pumpId()
                : jdbc.queryForObject(
                        "insert into pumps (farm_id, code, name) values (?, ?, ?) returning id",
                        UUID.class, farmId, req.pumpCode().trim(), req.pumpName().trim());

        UUID manifoldId = useExistingManifold
                ? req.manifoldId()
                : jdbc.queryForObject(
                        "insert into manifolds (farm_id, code, name) values (?, ?, ?) returning id",
                        UUID.class, farmId, req.manifoldCode().trim(), req.manifoldName().trim());

        jdbc.update(
                "insert into pump_manifold_links (farm_id, pump_id, manifold_id) values (?, ?, ?)"
                        + " on conflict (pump_id, manifold_id) do nothing",
                farmId, pumpId, manifoldId);

        UUID lineId = jdbc.queryForObject(
                "insert into irrigation_lines (farm_id, code, name, flow_rate_l_min)"
                        + " values (?, ?, ?, ?) returning id",
                UUID.class, farmId, req.code().trim(), req.name().trim(), req.flowRateLMin());

        jdbc.update(
                "insert into manifold_line_links (farm_id, manifold_id, irrigation_line_id) values (?, ?, ?)",
                farmId, manifoldId, lineId);

        for (ZoneShare zs : req.zones()) {
            jdbc.update(
                    "insert into zone_irrigation_lines (farm_id, zone_id, irrigation_line_id, allocation_fraction)"
                            + " values (?, ?, ?, ?)",
                    farmId, zs.zoneId(), lineId, zs.share());
        }
        return lineId;
    }

    private void requireInFarm(String table, UUID farmId, UUID id) {
        Integer ok = jdbc.queryForObject(
                "select count(*) from " + table + " where id = ? and farm_id = ?",
                Integer.class, id, farmId);
        if (ok == null || ok == 0) {
            throw new AccessDeniedException("access denied");
        }
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
