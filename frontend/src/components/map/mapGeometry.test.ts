import { describe, expect, it } from 'vitest'
import type { DigitalTwinZone, FloraZoneSpatial, HydraulicNetwork, HydraulicTrace, SatelliteZoneDelta, SpatialLayer, VegetationIndexResult, ZoneTerrainStat } from '../../types/api'
import {
  NO_DATA_COLOR,
  buildDigitalTwinChoroplethGeoJson,
  buildDraftFeatureCollection,
  buildDraftGeometry,
  buildFloraChoroplethGeoJson,
  buildHydraulicTraceGeoJson,
  buildMapStyle,
  buildSatelliteChoroplethGeoJson,
  buildSatelliteDeltaChoroplethGeoJson,
  buildTerrainChoroplethGeoJson,
  estimateAreaM2,
  estimateDistanceM,
  floraColorForZone,
  formatArea,
  formatDistance,
  layerStyleProps,
  parseCoordSearch,
  satelliteColorForZone,
  satelliteDeltaColor,
  terrainColorForZone,
  twinConditionColor,
} from './mapGeometry'

describe('mapGeometry', () => {
  it('parses valid lat/lon search strings and rejects invalid ones', () => {
    expect(parseCoordSearch('-6.915, 107.606')).toEqual({ lat: -6.915, lon: 107.606 })
    expect(parseCoordSearch('-2.210 113.920')).toEqual({ lat: -2.21, lon: 113.92 })
    expect(parseCoordSearch('95.0, 107.6')).toBeNull()
    expect(parseCoordSearch('-6.9, 200.0')).toBeNull()
    expect(parseCoordSearch('Z-CORN-01')).toBeNull()
  })

  it('builds draft geometries and auto-closes polygons', () => {
    expect(buildDraftGeometry('Point', [])).toBeNull()
    expect(buildDraftGeometry('Point', [[107.6, -6.9]])).toEqual({ type: 'Point', coordinates: [107.6, -6.9] })

    expect(buildDraftGeometry('LineString', [[107.6, -6.9]])).toBeNull()
    expect(buildDraftGeometry('LineString', [[107.6, -6.9], [107.61, -6.9]])).toEqual({
      type: 'LineString',
      coordinates: [[107.6, -6.9], [107.61, -6.9]],
    })

    expect(buildDraftGeometry('Polygon', [[107.6, -6.9], [107.61, -6.9]])).toBeNull()
    const poly = buildDraftGeometry('Polygon', [
      [107.6, -6.9],
      [107.61, -6.9],
      [107.61, -6.91],
    ])
    expect(poly?.type).toBe('Polygon')
    const rings = poly?.coordinates as [number, number][][]
    expect(rings[0]).toHaveLength(4)
    expect(rings[0][0]).toEqual(rings[0][3])

    const fc = buildDraftFeatureCollection('Polygon', [
      [107.6, -6.9],
      [107.61, -6.9],
      [107.61, -6.91],
    ])
    expect(fc.features.filter((f) => f.properties.kind === 'vertex')).toHaveLength(3)
    expect(fc.features.filter((f) => f.properties.kind === 'polygon')).toHaveLength(1)
  })

  it('estimates geodesic distance and polygon area reasonably for Indonesia', () => {
    // ~100 m north-south near Bandung (-6.915)
    const d = estimateDistanceM([
      [107.606, -6.915],
      [107.606, -6.914101],
    ])
    expect(d).toBeGreaterThan(95)
    expect(d).toBeLessThan(105)

    // ~100 m x 100 m square (~10,000 m²)
    const area = estimateAreaM2([
      [107.606, -6.915],
      [107.606905, -6.915],
      [107.606905, -6.914101],
      [107.606, -6.914101],
    ])
    expect(area).toBeGreaterThan(9500)
    expect(area).toBeLessThan(10500)
  })

  it('builds open-source MapLibre styles with zero ArcGIS dependencies', () => {
    for (const bm of ['osm', 'topo', 'blank'] as const) {
      const style = buildMapStyle(bm)
      expect(style.version).toBe(8)
      expect(JSON.stringify(style).toLowerCase()).not.toContain('arcgis')
      expect(style.glyphs).toBeUndefined()
    }
  })

  it('formats areas, distances, and merges layer style defaults', () => {
    expect(formatArea(2500, 'en')).toContain('2,500')
    expect(formatArea(25000, 'en')).toContain('ha')
    expect(formatDistance(850, 'en')).toContain('850 m')
    expect(formatDistance(1500, 'en')).toContain('1.5 km')

    const layer: SpatialLayer = {
      id: 'l1', farmId: 'f1', code: 'zones', nameKey: 'gis.layer.zones',
      layerGroup: 'agronomy', sourceKind: 'mvt_vector',
      styleJson: { fillColor: '#123456', fillOpacity: 0.4 },
      zOrder: 30, defaultVisible: true, minZoom: 0, maxZoom: 22,
    }
    const st = layerStyleProps(layer)
    expect(st.fillColor).toBe('#123456')
    expect(st.fillOpacity).toBe(0.4)
    expect(st.lineColor).toBe('#2e7d32')
  })

  it('builds Flora choropleth and distinguishes missing snapshot from stress', () => {
    const baseZone: FloraZoneSpatial = {
      zoneId: 'z1', code: 'Z-1', name: 'Zone 1', areaM2: 1000, gisAreaM2: 1000,
      hasGeometry: true, featureVersionId: 'fv1', centroidLon: 107.6, centroidLat: -6.9,
      geometry: { type: 'Polygon', coordinates: [[[107.6, -6.9], [107.61, -6.9], [107.61, -6.91], [107.6, -6.9]]] },
      snapshotId: null, runId: null, snapshotDate: null, waterStatus: null,
      openingMm: null, closingMm: null, plannedIrrigationMm: null, actualIrrigationMm: null,
      effectiveIrrigationMm: null, planActualDeltaMm: null, effectiveEfficiencyPct: null,
      hydraulicallyConnected: true, connectedWaterSourceCount: 1,
    }
    expect(floraColorForZone(baseZone, 'water_status')).toBe(NO_DATA_COLOR)
    expect(floraColorForZone({ ...baseZone, snapshotId: 's1', waterStatus: 'OK' }, 'water_status')).toBe('#2e7d32')
    expect(floraColorForZone({ ...baseZone, snapshotId: 's1', waterStatus: 'STRESS' }, 'water_status')).toBe('#ed6c02')
    expect(floraColorForZone({ ...baseZone, snapshotId: 's1', planActualDeltaMm: -3 }, 'plan_actual_delta')).toBe('#c62828')

    const fc = buildFloraChoroplethGeoJson([{ ...baseZone, snapshotId: 's1', waterStatus: 'OK' }], 'water_status')
    expect(fc.features).toHaveLength(1)
    expect(fc.features[0].properties.fillColor).toBe('#2e7d32')
    expect(buildFloraChoroplethGeoJson([baseZone], 'none').features).toHaveLength(0)

    const net: HydraulicNetwork = {
      farmId: 'f1',
      waterSources: [],
      nodes: [
        { id: 'n1', farmId: 'f1', nodeKind: 'manifold', code: 'M-1', name: 'M1', linkedTable: null, linkedId: null, spatialAssetId: null, elevationM: null, status: 'active', geometry: null, centroidLon: 107.606, centroidLat: -6.915, metadata: {}, alerts: [] },
        { id: 'n2', farmId: 'f1', nodeKind: 'zone_intake', code: 'Z1', name: 'Z1', linkedTable: 'zones', linkedId: 'z1', spatialAssetId: null, elevationM: null, status: 'active', geometry: null, centroidLon: 107.605, centroidLat: -6.915, metadata: {}, alerts: [] },
      ],
      edges: [
        { id: 'e1', farmId: 'f1', code: 'E-1', name: 'E1', edgeKind: 'lateral_line', fromNodeId: 'n1', toNodeId: 'n2', linkedIrrigationLineId: null, spatialAssetId: null, diameterMm: null, ratedFlowLMin: null, allocationFraction: 1, status: 'active', geometry: { type: 'LineString', coordinates: [[107.606, -6.915], [107.605, -6.915]] }, metadata: {}, alerts: [] },
      ],
      connectedZoneIds: ['z1'],
      unconnectedZoneIds: [],
    }
    const tr: HydraulicTrace = {
      farmId: 'f1', rootNodeId: 'n1', direction: 'downstream',
      upstreamNodeIds: [], downstreamNodeIds: ['n2'], traversedEdgeIds: ['e1'], reachedZoneIds: ['z1'],
    }
    const traceFc = buildHydraulicTraceGeoJson(net, tr, [baseZone])
    expect(traceFc.features.some((f) => f.properties.kind === 'trace_edge')).toBe(true)
    expect(traceFc.features.some((f) => f.properties.kind === 'root_node')).toBe(true)
    expect(traceFc.features.some((f) => f.properties.kind === 'reached_zone')).toBe(true)
  })

  it('builds Terrain choropleth colors and handles null stats safely', () => {
    const stat: ZoneTerrainStat = {
      id: 'st1', farmId: 'f1', runId: 'r1', terrainDatasetId: 'd1', zoneId: 'z1',
      code: 'Z-1', name: 'Zone 1', spatialFeatureVersionId: 'fv1', current: true,
      centroidLon: 107.6, centroidLat: -6.9,
      geometry: { type: 'Polygon', coordinates: [[[107.6, -6.9], [107.61, -6.9], [107.61, -6.91], [107.6, -6.9]]] },
      elevationMinM: 760, elevationMaxM: 780, elevationMeanM: 775, elevationReliefM: 20,
      slopeMeanDeg: 6.0, slopeMaxDeg: 8.0, slopeMeanPct: 10.5, slopeClass: 'moderate',
      aspectMeanDeg: 135, aspectCardinal: 'SE', twiMean: 10.5, twiMax: 11.2, flowAccumulationMax: 5000,
      drainageClass: 'waterlogging_prone', runoffRiskClass: 'high', sampleCount: 3, samplingMethod: 'zonal_cells',
      createdAt: '2026-01-02T00:00:00Z',
    }
    expect(terrainColorForZone(stat, 'slope', 760, 780)).toBe('#fbc02d')
    expect(terrainColorForZone(stat, 'drainage', 760, 780)).toBe('#1565c0')
    expect(terrainColorForZone(stat, 'runoff_risk', 760, 780)).toBe('#f57c00')
    expect(terrainColorForZone({ ...stat, elevationMeanM: null }, 'elevation', 760, 780)).toBe(NO_DATA_COLOR)
    expect(buildTerrainChoroplethGeoJson([stat], 'elevation', 760, 780).features).toHaveLength(1)
    expect(buildTerrainChoroplethGeoJson([stat], 'none', 760, 780).features).toHaveLength(0)
  })

  it('colors Sentinel-2 indices and always renders cloudy/missing as neutral grey', () => {
    const base: VegetationIndexResult = {
      id: 'v1', farmId: 'f1', observationId: 'o1', runId: 'r1', zoneId: 'z1',
      code: 'Z-1', name: 'Zone 1', spatialFeatureVersionId: 'fv1', observationDate: '2026-03-01',
      latest: true, observationQuality: 'valid', validPixelRatio: 1, cloudMaskedPct: 0,
      ndviMean: 0.78, ndviMin: 0.75, ndviMax: 0.8, ndviStd: 0.02,
      ndwiMean: -0.65, ndwiMin: -0.7, ndwiMax: -0.6,
      eviMean: 0.55, eviMin: 0.5, eviMax: 0.6,
      suggestedFCover: 0.9, advisoryNote: null, sampleCount: 2,
      centroidLon: 107.6, centroidLat: -6.9,
      geometry: { type: 'Polygon', coordinates: [[[107.6, -6.9], [107.61, -6.9], [107.61, -6.91], [107.6, -6.9]]] },
    }
    expect(satelliteColorForZone(base, 'ndvi')).toBe('#1b5e20')
    expect(satelliteColorForZone({ ...base, observationQuality: 'cloudy_masked', ndviMean: null }, 'ndvi')).toBe(NO_DATA_COLOR)
    expect(satelliteColorForZone({ ...base, observationQuality: 'missing', ndviMean: null }, 'evi')).toBe(NO_DATA_COLOR)
    expect(buildSatelliteChoroplethGeoJson([base], 'ndvi').features).toHaveLength(1)

    const delta: SatelliteZoneDelta = {
      zoneId: 'z1', code: 'Z-1', name: 'Zone 1', qualityA: 'valid', qualityB: 'valid', comparable: true,
      ndviA: 0.6, ndviB: 0.75, ndviDelta: 0.15, ndwiA: null, ndwiB: null, ndwiDelta: null,
      eviA: null, eviB: null, eviDelta: null, centroidLon: 107.6, centroidLat: -6.9, geometry: base.geometry,
    }
    expect(satelliteDeltaColor(delta)).toBe('#1b5e20')
    expect(satelliteDeltaColor({ ...delta, comparable: false, ndviDelta: null })).toBe(NO_DATA_COLOR)
    expect(buildSatelliteDeltaChoroplethGeoJson([delta]).features).toHaveLength(1)
  })

  it('colors Farm Digital Twin condition bands safely', () => {
    expect(twinConditionColor('optimal')).toBe('#2e7d32')
    expect(twinConditionColor('watch')).toBe('#ed6c02')
    expect(twinConditionColor('attention')).toBe('#c62828')
    expect(twinConditionColor('no_data')).toBe(NO_DATA_COLOR)
    const z: DigitalTwinZone = {
      zoneId: 'z1', code: 'Z-1', name: 'Zone 1', blockCode: 'B-1', areaM2: 1000, gisAreaM2: 1000,
      featureVersionId: 'fv1', geometryVersion: 1, centroidLon: 107.6, centroidLat: -6.9,
      geometry: { type: 'Polygon', coordinates: [[[107.6, -6.9], [107.61, -6.9], [107.61, -6.91], [107.6, -6.9]]] },
      cropCode: 'CORN', cropStage: 'growing', batchStatus: 'active', runId: null, snapshotDate: '2026-03-01',
      waterStatus: 'OK', openingMm: 100, closingMm: 95, plannedIrrigationMm: 10, actualIrrigationMm: 10,
      effectiveIrrigationMm: 9, rainfallMm: 5, tempMaxC: 31, et0Mm: 5, activeAlertCount: 0,
      hydraulicallyConnected: true, connectedWaterSourceCount: 1, elevationMeanM: 770, slopeMeanDeg: 3,
      slopeClass: 'gentle', drainageClass: 'moderately_drained', runoffRiskClass: 'low',
      satelliteDate: '2026-03-01', satelliteQuality: 'valid', ndviMean: 0.78, ndwiMean: -0.65,
      eviMean: 0.55, suggestedFCover: 0.9, attachedDeviceCount: 1, conditionBand: 'optimal',
    }
    expect(buildDigitalTwinChoroplethGeoJson([z], true).features).toHaveLength(1)
    expect(buildDigitalTwinChoroplethGeoJson([z], false).features).toHaveLength(0)
  })
})
