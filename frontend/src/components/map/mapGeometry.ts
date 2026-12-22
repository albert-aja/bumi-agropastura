import type { StyleSpecification } from 'maplibre-gl'
import type { Locale } from '../../i18n'
import type {
  DigitalTwinZone,
  FloraZoneSpatial,
  GeoJsonFeature,
  GeoJsonFeatureCollection,
  GeoJsonGeometry,
  HydraulicNetwork,
  HydraulicTrace,
  SatelliteZoneDelta,
  SpatialLayer,
  VegetationIndexResult,
  ZoneTerrainStat,
} from '../../types/api'

export type BasemapId = 'osm' | 'topo' | 'blank'
export type MapToolMode = 'inspect' | 'measure-distance' | 'measure-area' | 'draw'
export type DrawGeomType = 'Point' | 'LineString' | 'Polygon'
export type FloraChoroplethMetric =
  | 'none'
  | 'water_status'
  | 'planned_irrigation'
  | 'actual_irrigation'
  | 'effective_irrigation'
  | 'plan_actual_delta'
export type TerrainChoroplethMetric =
  | 'none'
  | 'elevation'
  | 'slope'
  | 'aspect'
  | 'twi'
  | 'drainage'
  | 'runoff_risk'
export type SatelliteChoroplethMetric =
  | 'none'
  | 'ndvi'
  | 'ndwi'
  | 'evi'
  | 'quality'
  | 'ndvi_delta'

export interface SelectedFeatureRef {
  subjectType: string
  subjectId: string
  code?: string | null
  name?: string | null
  category?: string | null
}

export const ASSET_CATEGORIES = [
  'warehouse',
  'water_source',
  'reservoir',
  'water_storage',
  'irrigation_canal',
  'pipeline',
  'pump_station',
  'manifold_node',
  'irrigation_line',
  'irrigation_outlet',
  'irrigation_zone',
  'drainage_channel',
  'road',
  'sensor_station',
  'custom',
] as const

export const IMPORT_TARGET_TYPES = [
  'spatial_asset',
  'zone',
  'block',
  'hierarchy_node',
  'farm',
] as const

export interface LayerVisualStyle {
  fillColor: string
  fillOpacity: number
  lineColor: string
  lineWidth: number
  circleColor: string
  circleRadius: number
}

const DEFAULT_STYLES: Record<string, LayerVisualStyle> = {
  farms: { fillColor: '#1b5e20', fillOpacity: 0.06, lineColor: '#1b5e20', lineWidth: 2.5, circleColor: '#1b5e20', circleRadius: 5 },
  blocks: { fillColor: '#33691e', fillOpacity: 0.1, lineColor: '#33691e', lineWidth: 1.5, circleColor: '#33691e', circleRadius: 5 },
  zones: { fillColor: '#66bb6a', fillOpacity: 0.35, lineColor: '#2e7d32', lineWidth: 1.5, circleColor: '#2e7d32', circleRadius: 5 },
  assets: { fillColor: '#0277bd', fillOpacity: 0.25, lineColor: '#0277bd', lineWidth: 2, circleColor: '#0277bd', circleRadius: 6 },
}

const FALLBACK_STYLE: LayerVisualStyle = {
  fillColor: '#5b6b8a',
  fillOpacity: 0.25,
  lineColor: '#394966',
  lineWidth: 1.5,
  circleColor: '#5b6b8a',
  circleRadius: 5,
}

export function layerStyleProps(layer: SpatialLayer): LayerVisualStyle {
  const base = DEFAULT_STYLES[layer.code] ?? FALLBACK_STYLE
  const s = layer.styleJson ?? {}
  const str = (k: string, d: string) => (typeof s[k] === 'string' && s[k] ? (s[k] as string) : d)
  const num = (k: string, d: number) => (typeof s[k] === 'number' && Number.isFinite(s[k]) ? (s[k] as number) : d)
  return {
    fillColor: str('fillColor', base.fillColor),
    fillOpacity: num('fillOpacity', base.fillOpacity),
    lineColor: str('lineColor', base.lineColor),
    lineWidth: num('lineWidth', base.lineWidth),
    circleColor: str('circleColor', base.circleColor),
    circleRadius: num('circleRadius', base.circleRadius),
  }
}

/** Open-source basemap styles (no ArcGIS, no paid API keys, no glyphs URL dependency). */
export function buildMapStyle(basemap: BasemapId): StyleSpecification {
  if (basemap === 'blank') {
    return {
      version: 8,
      sources: {},
      layers: [{ id: 'bg', type: 'background', paint: { 'background-color': '#eef3ea' } }],
    }
  }
  const isTopo = basemap === 'topo'
  return {
    version: 8,
    sources: {
      basemap: {
        type: 'raster',
        tiles: isTopo
          ? ['https://tile.opentopomap.org/{z}/{x}/{y}.png']
          : ['https://tile.openstreetmap.org/{z}/{x}/{y}.png'],
        tileSize: 256,
        maxzoom: isTopo ? 17 : 19,
        attribution: isTopo ? '© OpenStreetMap, SRTM | OpenTopoMap' : '© OpenStreetMap contributors',
      },
    },
    layers: [
      { id: 'bg', type: 'background', paint: { 'background-color': '#eef3ea' } },
      { id: 'basemap-raster', type: 'raster', source: 'basemap', paint: { 'raster-opacity': 0.92 } },
    ],
  }
}

/** Parses "lat, lon" or "lat lon" coordinate strings; returns null for plain text or out-of-range pairs. */
export function parseCoordSearch(query: string): { lat: number; lon: number } | null {
  const trimmed = query.trim()
  const match = trimmed.match(/^(-?\d+(?:\.\d+)?)\s*[,;\s]\s*(-?\d+(?:\.\d+)?)$/)
  if (!match) return null
  const lat = Number(match[1])
  const lon = Number(match[2])
  if (!Number.isFinite(lat) || !Number.isFinite(lon)) return null
  if (lat < -90 || lat > 90 || lon < -180 || lon > 180) return null
  return { lat, lon }
}

/** Builds a valid GeoJSON geometry from draft [lon, lat] vertices, auto-closing Polygon rings. */
export function buildDraftGeometry(geomType: DrawGeomType, coords: [number, number][]): GeoJsonGeometry | null {
  if (geomType === 'Point') {
    return coords.length >= 1 ? { type: 'Point', coordinates: coords[coords.length - 1] } : null
  }
  if (geomType === 'LineString') {
    return coords.length >= 2 ? { type: 'LineString', coordinates: coords } : null
  }
  if (coords.length < 3) return null
  const first = coords[0]
  const last = coords[coords.length - 1]
  const closed = first[0] === last[0] && first[1] === last[1] ? coords : [...coords, first]
  return { type: 'Polygon', coordinates: [closed] }
}

/** Builds vertex + shape overlay GeoJSON for live drawing/measurement rendering. */
export function buildDraftFeatureCollection(geomType: DrawGeomType, coords: [number, number][]): GeoJsonFeatureCollection {
  const features: GeoJsonFeature[] = coords.map((pt, idx) => ({
    type: 'Feature',
    geometry: { type: 'Point', coordinates: pt },
    properties: { kind: 'vertex', idx },
  }))
  if (geomType === 'LineString' && coords.length >= 2) {
    features.push({
      type: 'Feature',
      geometry: { type: 'LineString', coordinates: coords },
      properties: { kind: 'line' },
    })
  } else if (geomType === 'Polygon') {
    if (coords.length >= 3) {
      const geom = buildDraftGeometry('Polygon', coords)
      if (geom) {
        features.push({ type: 'Feature', geometry: geom, properties: { kind: 'polygon' } })
      }
    } else if (coords.length === 2) {
      features.push({
        type: 'Feature',
        geometry: { type: 'LineString', coordinates: coords },
        properties: { kind: 'line' },
      })
    }
  }
  return { type: 'FeatureCollection', features }
}

const EARTH_RADIUS_M = 6_371_008.8
const toRad = (deg: number) => (deg * Math.PI) / 180

/** Client-side Haversine distance preview in meters (PostGIS remains source of truth). */
export function estimateDistanceM(coords: [number, number][]): number {
  let total = 0
  for (let i = 1; i < coords.length; i++) {
    const [lon1, lat1] = coords[i - 1]
    const [lon2, lat2] = coords[i]
    const dLat = toRad(lat2 - lat1)
    const dLon = toRad(lon2 - lon1)
    const a =
      Math.sin(dLat / 2) ** 2 +
      Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLon / 2) ** 2
    total += 2 * EARTH_RADIUS_M * Math.asin(Math.min(1, Math.sqrt(a)))
  }
  return total
}

/** Client-side spherical excess polygon area preview in m² (PostGIS UTM remains source of truth). */
export function estimateAreaM2(coords: [number, number][]): number {
  if (coords.length < 3) return 0
  const first = coords[0]
  const last = coords[coords.length - 1]
  const ring = first[0] === last[0] && first[1] === last[1] ? coords : [...coords, first]
  let sum = 0
  for (let i = 0; i < ring.length - 1; i++) {
    const [lon1, lat1] = ring[i]
    const [lon2, lat2] = ring[i + 1]
    sum += (toRad(lon2) - toRad(lon1)) * (2 + Math.sin(toRad(lat1)) + Math.sin(toRad(lat2)))
  }
  return Math.abs((sum * EARTH_RADIUS_M * EARTH_RADIUS_M) / 2)
}

export function formatArea(areaM2: number | null | undefined, locale: Locale): string {
  if (areaM2 === null || areaM2 === undefined || !Number.isFinite(areaM2)) return '—'
  const tag = locale === 'id' ? 'id-ID' : 'en-US'
  if (areaM2 >= 10_000) {
    const ha = areaM2 / 10_000
    return `${ha.toLocaleString(tag, { maximumFractionDigits: 2 })} ha (${Math.round(areaM2).toLocaleString(tag)} m²)`
  }
  return `${areaM2.toLocaleString(tag, { maximumFractionDigits: 1 })} m²`
}

export function formatDistance(meters: number | null | undefined, locale: Locale): string {
  if (meters === null || meters === undefined || !Number.isFinite(meters)) return '—'
  const tag = locale === 'id' ? 'id-ID' : 'en-US'
  if (meters >= 1000) {
    return `${(meters / 1000).toLocaleString(tag, { maximumFractionDigits: 2 })} km`
  }
  return `${meters.toLocaleString(tag, { maximumFractionDigits: 1 })} m`
}

export function formatCoords(lon: number | null | undefined, lat: number | null | undefined): string {
  if (lon === null || lon === undefined || lat === null || lat === undefined) return '—'
  return `${lat.toFixed(5)}, ${lon.toFixed(5)}`
}

// ------------------------------------------------------------------ Phase 3: Flora choropleth & hydraulic trace

export const NO_DATA_COLOR = '#90a4ae'

export const WATER_SOURCE_TYPES = [
  'river_intake', 'reservoir', 'borehole', 'well', 'pond',
  'canal_intake', 'rainwater_tank', 'municipal', 'other',
] as const

export const HYDRAULIC_NODE_KINDS = [
  'water_source', 'reservoir', 'storage', 'pump', 'manifold',
  'junction', 'outlet', 'zone_intake', 'drainage_outfall',
] as const

export const HYDRAULIC_EDGE_KINDS = [
  'intake_pipe', 'main_line', 'sub_main', 'canal',
  'lateral_line', 'distribution', 'drainage_channel', 'gravity_feed',
] as const

function irrigationRampColor(value: number | null | undefined): string {
  if (value === null || value === undefined || !Number.isFinite(value)) return NO_DATA_COLOR
  if (value <= 0) return '#e2e8f0'
  if (value < 5) return '#bae6fd'
  if (value < 10) return '#38bdf8'
  if (value < 20) return '#0284c7'
  return '#075985'
}

/** Colors a zone polygon by Flora metric; always uses neutral grey when snapshot is unavailable. */
export function floraColorForZone(zone: FloraZoneSpatial, metric: FloraChoroplethMetric): string {
  if (metric === 'none') return NO_DATA_COLOR
  if (!zone.snapshotId) return NO_DATA_COLOR
  switch (metric) {
    case 'water_status':
      if (zone.waterStatus === 'OK') return '#2e7d32'
      if (zone.waterStatus === 'STRESS') return '#ed6c02'
      if (zone.waterStatus === 'CRITICAL') return '#c62828'
      return NO_DATA_COLOR
    case 'planned_irrigation':
      return irrigationRampColor(zone.plannedIrrigationMm)
    case 'actual_irrigation':
      return irrigationRampColor(zone.actualIrrigationMm)
    case 'effective_irrigation':
      return irrigationRampColor(zone.effectiveIrrigationMm)
    case 'plan_actual_delta': {
      const d = zone.planActualDeltaMm
      if (d === null || d === undefined || !Number.isFinite(d)) return NO_DATA_COLOR
      if (d < -1) return '#c62828'
      if (d > 1) return '#0277bd'
      return '#2e7d32'
    }
  }
}

export function floraLegendStops(
  metric: FloraChoroplethMetric,
  noDataLabel: string,
  deficitLabel: string,
  onTargetLabel: string,
  surplusLabel: string,
): { color: string; label: string }[] {
  if (metric === 'none') return []
  if (metric === 'water_status') {
    return [
      { color: '#2e7d32', label: 'OK' },
      { color: '#ed6c02', label: 'STRESS' },
      { color: '#c62828', label: 'CRITICAL' },
      { color: NO_DATA_COLOR, label: noDataLabel },
    ]
  }
  if (metric === 'plan_actual_delta') {
    return [
      { color: '#c62828', label: deficitLabel },
      { color: '#2e7d32', label: onTargetLabel },
      { color: '#0277bd', label: surplusLabel },
      { color: NO_DATA_COLOR, label: noDataLabel },
    ]
  }
  return [
    { color: '#e2e8f0', label: '0 mm' },
    { color: '#bae6fd', label: '0–5 mm' },
    { color: '#38bdf8', label: '5–10 mm' },
    { color: '#0284c7', label: '10–20 mm' },
    { color: '#075985', label: '20+ mm' },
    { color: NO_DATA_COLOR, label: noDataLabel },
  ]
}

export function buildFloraChoroplethGeoJson(
  zones: FloraZoneSpatial[],
  metric: FloraChoroplethMetric,
): GeoJsonFeatureCollection {
  if (metric === 'none') return { type: 'FeatureCollection', features: [] }
  const features: GeoJsonFeature[] = []
  for (const z of zones) {
    if (!z.hasGeometry || !z.geometry) continue
    features.push({
      type: 'Feature',
      id: z.zoneId,
      geometry: z.geometry as unknown as GeoJsonGeometry,
      properties: {
        zoneId: z.zoneId,
        code: z.code,
        name: z.name,
        waterStatus: z.waterStatus ?? 'missing',
        fillColor: floraColorForZone(z, metric),
      },
    })
  }
  return { type: 'FeatureCollection', features }
}

/** Builds GeoJSON overlay highlighting traced edges, root/upstream/downstream nodes, and reached zones. */
export function buildHydraulicTraceGeoJson(
  network: HydraulicNetwork | null,
  trace: HydraulicTrace | null,
  floraZones: FloraZoneSpatial[],
): GeoJsonFeatureCollection {
  if (!network || !trace) return { type: 'FeatureCollection', features: [] }
  const edgeSet = new Set(trace.traversedEdgeIds)
  const upSet = new Set(trace.upstreamNodeIds)
  const downSet = new Set(trace.downstreamNodeIds)
  const zoneSet = new Set(trace.reachedZoneIds)
  const features: GeoJsonFeature[] = []

  for (const z of floraZones) {
    if (!zoneSet.has(z.zoneId) || !z.hasGeometry || !z.geometry) continue
    features.push({
      type: 'Feature',
      geometry: z.geometry as unknown as GeoJsonGeometry,
      properties: { kind: 'reached_zone', code: z.code, color: '#0288d1' },
    })
  }
  for (const e of network.edges) {
    if (!edgeSet.has(e.id) || !e.geometry) continue
    features.push({
      type: 'Feature',
      geometry: e.geometry as unknown as GeoJsonGeometry,
      properties: { kind: 'trace_edge', code: e.code, color: '#00bcd4' },
    })
  }
  for (const n of network.nodes) {
    const isRoot = n.id === trace.rootNodeId
    const isUp = upSet.has(n.id)
    const isDown = downSet.has(n.id)
    if (!isRoot && !isUp && !isDown) continue
    if (n.centroidLon === null || n.centroidLat === null) continue
    features.push({
      type: 'Feature',
      geometry: { type: 'Point', coordinates: [n.centroidLon, n.centroidLat] },
      properties: {
        kind: isRoot ? 'root_node' : isUp ? 'upstream_node' : 'downstream_node',
        code: n.code,
        color: isRoot ? '#d97706' : isUp ? '#7c3aed' : '#0284c7',
      },
    })
  }
  return { type: 'FeatureCollection', features }
}

// ------------------------------------------------------------------ Phase 4: Terrain Intelligence

export const TERRAIN_PROVIDERS = [
  'copernicus_glo30', 'srtm_30m', 'demnas_id', 'drone_photogrammetry',
  'lidar', 'geotiff_upload', 'ascii_grid_upload', 'survey_points', 'other',
] as const

export function terrainColorForZone(
  stat: ZoneTerrainStat,
  metric: TerrainChoroplethMetric,
  elevMin: number | null | undefined,
  elevMax: number | null | undefined,
): string {
  if (metric === 'none') return NO_DATA_COLOR
  switch (metric) {
    case 'elevation': {
      const v = stat.elevationMeanM
      if (v === null || v === undefined || !Number.isFinite(v)) return NO_DATA_COLOR
      const min = elevMin ?? v
      const max = elevMax ?? v
      const ratio = max > min ? Math.max(0, Math.min(1, (v - min) / (max - min))) : 0.5
      if (ratio < 0.25) return '#66bb6a'
      if (ratio < 0.5) return '#d4e157'
      if (ratio < 0.75) return '#ffa726'
      return '#8d6e63'
    }
    case 'slope':
      switch (stat.slopeClass) {
        case 'flat': return '#2e7d32'
        case 'gentle': return '#7cb342'
        case 'moderate': return '#fbc02d'
        case 'steep': return '#f57c00'
        case 'very_steep': return '#c62828'
        default: return NO_DATA_COLOR
      }
    case 'aspect':
      switch (stat.aspectCardinal) {
        case 'N': return '#1e88e5'
        case 'NE': return '#26c6da'
        case 'E': return '#66bb6a'
        case 'SE': return '#d4e157'
        case 'S': return '#ffca28'
        case 'SW': return '#ff7043'
        case 'W': return '#ab47bc'
        case 'NW': return '#5c6bc0'
        case 'flat': return NO_DATA_COLOR
        default: return NO_DATA_COLOR
      }
    case 'twi': {
      const v = stat.twiMean
      if (v === null || v === undefined || !Number.isFinite(v)) return NO_DATA_COLOR
      if (v < 6) return '#fef3c7'
      if (v < 8) return '#93c5fd'
      if (v < 10) return '#3b82f6'
      return '#1e3a8a'
    }
    case 'drainage':
      switch (stat.drainageClass) {
        case 'well_drained': return '#2e7d32'
        case 'moderately_drained': return '#7cb342'
        case 'imperfectly_drained': return '#ed6c02'
        case 'waterlogging_prone': return '#1565c0'
        default: return NO_DATA_COLOR
      }
    case 'runoff_risk':
      switch (stat.runoffRiskClass) {
        case 'low': return '#2e7d32'
        case 'moderate': return '#fbc02d'
        case 'high': return '#f57c00'
        case 'very_high': return '#c62828'
        default: return NO_DATA_COLOR
      }
  }
}

export function buildTerrainChoroplethGeoJson(
  stats: ZoneTerrainStat[],
  metric: TerrainChoroplethMetric,
  elevMin: number | null | undefined,
  elevMax: number | null | undefined,
): GeoJsonFeatureCollection {
  if (metric === 'none') return { type: 'FeatureCollection', features: [] }
  const features: GeoJsonFeature[] = []
  for (const s of stats) {
    if (!s.geometry) continue
    features.push({
      type: 'Feature',
      id: s.zoneId,
      geometry: s.geometry as unknown as GeoJsonGeometry,
      properties: {
        zoneId: s.zoneId,
        code: s.code ?? '',
        fillColor: terrainColorForZone(s, metric, elevMin, elevMax),
      },
    })
  }
  return { type: 'FeatureCollection', features }
}

// ------------------------------------------------------------------ Phase 5: Satellite Vegetation Indices

/** Colors a zone by Sentinel-2 index; cloudy/missing ALWAYS renders neutral grey (never stressed!). */
export function satelliteColorForZone(z: VegetationIndexResult, metric: SatelliteChoroplethMetric): string {
  if (metric === 'none' || metric === 'ndvi_delta') return NO_DATA_COLOR
  if (metric === 'quality') {
    switch (z.observationQuality) {
      case 'valid': return '#2e7d32'
      case 'partial_cloud': return '#ed6c02'
      default: return NO_DATA_COLOR
    }
  }
  if (z.observationQuality === 'cloudy_masked' || z.observationQuality === 'missing' || z.observationQuality === 'out_of_footprint') {
    return NO_DATA_COLOR
  }
  if (metric === 'ndvi') {
    const v = z.ndviMean
    if (v === null || v === undefined || !Number.isFinite(v)) return NO_DATA_COLOR
    if (v < 0.2) return '#d7ccc8'
    if (v < 0.4) return '#fff176'
    if (v < 0.6) return '#9ccc65'
    if (v < 0.75) return '#43a047'
    return '#1b5e20'
  }
  if (metric === 'ndwi') {
    const v = z.ndwiMean
    if (v === null || v === undefined || !Number.isFinite(v)) return NO_DATA_COLOR
    if (v < -0.5) return '#ffcc80'
    if (v < -0.2) return '#fff59d'
    if (v < 0.0) return '#81d4fa'
    return '#0277bd'
  }
  // EVI
  const v = z.eviMean
  if (v === null || v === undefined || !Number.isFinite(v)) return NO_DATA_COLOR
  if (v < 0.2) return '#d7ccc8'
  if (v < 0.35) return '#dce775'
  if (v < 0.5) return '#66bb6a'
  return '#1b5e20'
}

export function satelliteDeltaColor(delta: SatelliteZoneDelta): string {
  if (!delta.comparable || delta.ndviDelta === null || !Number.isFinite(delta.ndviDelta)) return NO_DATA_COLOR
  if (delta.ndviDelta <= -0.1) return '#c62828'
  if (delta.ndviDelta <= -0.03) return '#f57c00'
  if (delta.ndviDelta < 0.03) return '#e2e8f0'
  if (delta.ndviDelta < 0.1) return '#66bb6a'
  return '#1b5e20'
}

export function buildSatelliteChoroplethGeoJson(
  zones: VegetationIndexResult[],
  metric: SatelliteChoroplethMetric,
): GeoJsonFeatureCollection {
  if (metric === 'none' || metric === 'ndvi_delta') return { type: 'FeatureCollection', features: [] }
  const features: GeoJsonFeature[] = []
  for (const z of zones) {
    if (!z.geometry) continue
    features.push({
      type: 'Feature',
      id: z.zoneId,
      geometry: z.geometry as unknown as GeoJsonGeometry,
      properties: {
        zoneId: z.zoneId,
        code: z.code ?? '',
        quality: z.observationQuality,
        fillColor: satelliteColorForZone(z, metric),
      },
    })
  }
  return { type: 'FeatureCollection', features }
}

export function buildSatelliteDeltaChoroplethGeoJson(deltas: SatelliteZoneDelta[]): GeoJsonFeatureCollection {
  const features: GeoJsonFeature[] = []
  for (const d of deltas) {
    if (!d.geometry) continue
    features.push({
      type: 'Feature',
      id: d.zoneId,
      geometry: d.geometry as unknown as GeoJsonGeometry,
      properties: {
        zoneId: d.zoneId,
        code: d.code ?? '',
        comparable: d.comparable,
        fillColor: satelliteDeltaColor(d),
      },
    })
  }
  return { type: 'FeatureCollection', features }
}

// ------------------------------------------------------------------ Phase 6: Farm Digital Twin

export function twinConditionColor(band: string | null | undefined): string {
  switch (band) {
    case 'optimal': return '#2e7d32'
    case 'watch': return '#ed6c02'
    case 'attention': return '#c62828'
    default: return NO_DATA_COLOR
  }
}

export function buildDigitalTwinChoroplethGeoJson(
  zones: DigitalTwinZone[],
  active: boolean,
): GeoJsonFeatureCollection {
  if (!active) return { type: 'FeatureCollection', features: [] }
  const features: GeoJsonFeature[] = []
  for (const z of zones) {
    if (!z.geometry) continue
    features.push({
      type: 'Feature',
      id: z.zoneId,
      geometry: z.geometry as unknown as GeoJsonGeometry,
      properties: {
        zoneId: z.zoneId,
        code: z.code,
        conditionBand: z.conditionBand,
        fillColor: twinConditionColor(z.conditionBand),
      },
    })
  }
  return { type: 'FeatureCollection', features }
}
