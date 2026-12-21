package com.bumi.agropastura.gis.service;

import com.bumi.agropastura.gis.mapper.SpatialQueryDao;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Set;
import java.util.UUID;

/** Native PostGIS MVT vector tile service (farm-scoped, no GeoServer needed for Phases 1-3). */
@Service
@RequiredArgsConstructor
public class GisMvtService {

    public static final Set<String> ALLOWED_LAYERS = Set.of("farms", "blocks", "zones", "assets", "irrigation", "all");
    private final SpatialQueryDao spatialDao;

    public byte[] tile(UUID farmId, String layerCode, int z, int x, int y) {
        if (!ALLOWED_LAYERS.contains(layerCode)) {
            throw new IllegalArgumentException("unsupported layer code: " + layerCode);
        }
        if (z < 0 || z > 22) {
            throw new IllegalArgumentException("tile zoom z must be between 0 and 22");
        }
        int maxCoord = 1 << z;
        if (x < 0 || x >= maxCoord || y < 0 || y >= maxCoord) {
            throw new IllegalArgumentException("tile coordinates x/y out of range for zoom " + z);
        }
        return spatialDao.generateMvtTile(farmId, layerCode, z, x, y);
    }
}
