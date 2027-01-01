package com.bumi.agropastura.setup;

import com.bumi.agropastura.setup.SetupDtos.AssetLifecycleDto;
import com.bumi.agropastura.setup.SetupDtos.AssetUpdateRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Non-destructive rename and soft-retirement for blocks, zones, and irrigation lines.
 * Historical readings, calculation runs, and profile versions are never deleted or mutated.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AssetLifecycleService {

    private final JdbcTemplate jdbc;

    public List<AssetLifecycleDto> listBlocks(UUID farmId) {
        return queryAssets(farmId, "blocks");
    }

    public List<AssetLifecycleDto> listZones(UUID farmId) {
        return queryAssets(farmId, "zones");
    }

    public List<AssetLifecycleDto> listWaterLines(UUID farmId) {
        return queryAssets(farmId, "irrigation_lines");
    }

    @Transactional
    public AssetLifecycleDto updateBlock(UUID farmId, UUID blockId, UUID actorId, AssetUpdateRequest req) {
        return updateAsset(farmId, blockId, actorId, "blocks", "block", req);
    }

    @Transactional
    public AssetLifecycleDto updateZone(UUID farmId, UUID zoneId, UUID actorId, AssetUpdateRequest req) {
        return updateAsset(farmId, zoneId, actorId, "zones", "zone", req);
    }

    @Transactional
    public AssetLifecycleDto updateWaterLine(UUID farmId, UUID lineId, UUID actorId, AssetUpdateRequest req) {
        return updateAsset(farmId, lineId, actorId, "irrigation_lines", "irrigation_line", req);
    }

    private List<AssetLifecycleDto> queryAssets(UUID farmId, String table) {
        return jdbc.query(
                "select id, code, name, is_active, retired_at from " + table
                        + " where farm_id = ? order by is_active desc, code, id",
                (rs, i) -> {
                    Timestamp ts = rs.getTimestamp("retired_at");
                    return new AssetLifecycleDto(
                            rs.getObject("id", UUID.class),
                            rs.getString("code"),
                            rs.getString("name"),
                            rs.getBoolean("is_active"),
                            ts == null ? null : ts.toInstant());
                },
                farmId);
    }

    private AssetLifecycleDto updateAsset(
            UUID farmId,
            UUID assetId,
            UUID actorId,
            String table,
            String entityType,
            AssetUpdateRequest req) {
        List<AssetLifecycleDto> existing = jdbc.query(
                "select id, code, name, is_active, retired_at from " + table
                        + " where farm_id = ? and id = ? for update",
                (rs, i) -> {
                    Timestamp ts = rs.getTimestamp("retired_at");
                    return new AssetLifecycleDto(
                            rs.getObject("id", UUID.class),
                            rs.getString("code"),
                            rs.getString("name"),
                            rs.getBoolean("is_active"),
                            ts == null ? null : ts.toInstant());
                },
                farmId, assetId);
        if (existing.isEmpty()) {
            throw new NoSuchElementException(entityType + " not found: " + assetId);
        }
        AssetLifecycleDto current = existing.get(0);
        String nextName = req.name() == null || req.name().isBlank()
                ? current.name()
                : req.name().trim();
        boolean nextActive = req.retired() == null ? current.isActive() : !req.retired();
        Instant nextRetiredAt = nextActive
                ? null
                : (current.retiredAt() != null ? current.retiredAt() : Instant.now());

        jdbc.update(
                "update " + table + " set name = ?, is_active = ?, retired_at = ? where farm_id = ? and id = ?",
                nextName,
                nextActive,
                nextRetiredAt == null ? null : Timestamp.from(nextRetiredAt),
                farmId,
                assetId);

        String action = nextActive == current.isActive()
                ? entityType + ".renamed"
                : (nextActive ? entityType + ".restored" : entityType + ".retired");
        log.info("asset_lifecycle action={} farm={} actor={} id={} prevName={} nextName={} prevActive={} nextActive={}",
                action, farmId, actorId, assetId, current.name(), nextName, current.isActive(), nextActive);
        return new AssetLifecycleDto(assetId, current.code(), nextName, nextActive, nextRetiredAt);
    }
}
