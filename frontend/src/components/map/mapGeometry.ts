import { palette } from '../../theme/colors'
import type { StyleSpecification } from 'maplibre-gl'
import type { Locale } from '../../i18n'
import type {
  DigitalTwinZone,
  FloraZoneSpatial,
  GeoJsonFeature,
  GeoJsonFeatureCollection,
  GeoJsonGeometry,
  HydraulicAlert,
  HydraulicNetwork,
  HydraulicTrace,
  SatelliteZoneDelta,
  SpatialLayer,
  VegetationIndexResult,
  ZoneTerrainStat,
} from '../../types/api'

export type BasemapId = 'satellite' | 'osm' | 'topo' | 'blank'
export const BASEMAPS: BasemapId[] = ['satellite', 'osm', 'topo', 'blank']
export const DEFAULT_BASEMAP: BasemapId = 'satellite'
export type MapToolMode =
  | 'inspect'
  | 'measure-distance'
  | 'measure-area'
  | 'draw'
  | 'wn-place-source'
  | 'wn-place-node'
  | 'wn-move-node'
  | 'wn-draw-edge'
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
  farms: { fillColor: palette.green900, fillOpacity: 0.06, lineColor: palette.green900, lineWidth: 2.5, circleColor: palette.green900, circleRadius: 5 },
  blocks: { fillColor: palette.olive900, fillOpacity: 0.1, lineColor: palette.olive900, lineWidth: 1.5, circleColor: palette.olive900, circleRadius: 5 },
  zones: { fillColor: palette.green400, fillOpacity: 0.35, lineColor: palette.green800, lineWidth: 1.5, circleColor: palette.green800, circleRadius: 5 },
  assets: { fillColor: palette.sky700, fillOpacity: 0.25, lineColor: palette.sky700, lineWidth: 2, circleColor: palette.sky700, circleRadius: 6 },
}

const FALLBACK_STYLE: LayerVisualStyle = {
  fillColor: palette.slateBlue,
  fillOpacity: 0.25,
  lineColor: palette.slateBlueDark,
  lineWidth: 1.5,
  circleColor: palette.slateBlue,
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

const RASTER_BASEMAPS: Record<Exclude<BasemapId, 'blank'>, { tiles: string; maxzoom: number; opacity: number; attribution: string }> = {
  satellite: {
    // Esri World Imagery, keyless tile endpoint (note the z/y/x order); over-zooms past 18
    tiles: 'https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}',
    maxzoom: 18,
    opacity: 1,
    attribution: 'Tiles © Esri — Source: Esri, Maxar, Earthstar Geographics, and the GIS User Community',
  },
  osm: {
    tiles: 'https://tile.openstreetmap.org/{z}/{x}/{y}.png',
    maxzoom: 19,
    opacity: 0.92,
    attribution: '© OpenStreetMap contributors',
  },
  topo: {
    tiles: 'https://tile.opentopomap.org/{z}/{x}/{y}.png',
    maxzoom: 17,
    opacity: 0.92,
    attribution: '© OpenStreetMap, SRTM | OpenTopoMap',
  },
}

/** Basemap styles: raster tiles only (no API keys, no glyphs URL dependency). */
export function buildMapStyle(basemap: BasemapId): StyleSpecification {
  if (basemap === 'blank') {
    return {
      version: 8,
      sources: {},
      layers: [{ id: 'bg', type: 'background', paint: { 'background-color': palette.mapBackground } }],
    }
  }
  const src = RASTER_BASEMAPS[basemap]
  return {
    version: 8,
    sources: {
      basemap: {
        type: 'raster',
        tiles: [src.tiles],
        tileSize: 256,
        maxzoom: src.maxzoom,
        attribution: src.attribution,
      },
    },
    layers: [
      { id: 'bg', type: 'background', paint: { 'background-color': palette.mapBackground } },
      { id: 'basemap-raster', type: 'raster', source: 'basemap', paint: { 'raster-opacity': src.opacity } },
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

export const NO_DATA_COLOR = palette.noData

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
  if (value <= 0) return palette.slate200
  if (value < 5) return palette.sky200
  if (value < 10) return palette.sky400
  if (value < 20) return palette.sky650
  return palette.sky900
}

/** Colors a zone polygon by Flora metric; always uses neutral grey when snapshot is unavailable. */
export function floraColorForZone(zone: FloraZoneSpatial, metric: FloraChoroplethMetric): string {
  if (metric === 'none') return NO_DATA_COLOR
  if (!zone.snapshotId) return NO_DATA_COLOR
  switch (metric) {
    case 'water_status':
      if (zone.waterStatus === 'OK') return palette.green800
      if (zone.waterStatus === 'STRESS') return palette.orange800
      if (zone.waterStatus === 'CRITICAL') return palette.red800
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
      if (d < -1) return palette.red800
      if (d > 1) return palette.sky700
      return palette.green800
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
      { color: palette.green800, label: 'OK' },
      { color: palette.orange800, label: 'STRESS' },
      { color: palette.red800, label: 'CRITICAL' },
      { color: NO_DATA_COLOR, label: noDataLabel },
    ]
  }
  if (metric === 'plan_actual_delta') {
    return [
      { color: palette.red800, label: deficitLabel },
      { color: palette.green800, label: onTargetLabel },
      { color: palette.sky700, label: surplusLabel },
      { color: NO_DATA_COLOR, label: noDataLabel },
    ]
  }
  return [
    { color: palette.slate200, label: '0 mm' },
    { color: palette.sky200, label: '0–5 mm' },
    { color: palette.sky400, label: '5–10 mm' },
    { color: palette.sky650, label: '10–20 mm' },
    { color: palette.sky900, label: '20+ mm' },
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
      properties: { kind: 'reached_zone', code: z.code, color: palette.sky600 },
    })
  }
  for (const e of network.edges) {
    if (!edgeSet.has(e.id) || !e.geometry) continue
    features.push({
      type: 'Feature',
      geometry: e.geometry as unknown as GeoJsonGeometry,
      properties: { kind: 'trace_edge', code: e.code, color: palette.cyan500 },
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
        color: isRoot ? palette.amber600 : isUp ? palette.violet600 : palette.sky650,
      },
    })
  }
  return { type: 'FeatureCollection', features }
}

/** Edges and nodes with a live hydraulic alert, coloured by their worst severity. */
export function buildHydraulicAlertGeoJson(network: HydraulicNetwork | null): GeoJsonFeatureCollection {
  const features: GeoJsonFeature[] = []
  const color = (alerts: HydraulicAlert[]) =>
    alerts.some((a) => a.severity === 'CRITICAL') ? palette.red800 : palette.orange800
  for (const e of network?.edges ?? []) {
    if (!e.alerts.length || !e.geometry) continue
    features.push({
      type: 'Feature',
      geometry: e.geometry as unknown as GeoJsonGeometry,
      properties: { kind: 'alert_edge', code: e.code, color: color(e.alerts) },
    })
  }
  for (const n of network?.nodes ?? []) {
    if (!n.alerts.length || n.centroidLon === null || n.centroidLat === null) continue
    features.push({
      type: 'Feature',
      geometry: { type: 'Point', coordinates: [n.centroidLon, n.centroidLat] },
      properties: { kind: 'alert_node', code: n.code, color: color(n.alerts) },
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
      if (ratio < 0.25) return palette.green400
      if (ratio < 0.5) return palette.lime400
      if (ratio < 0.75) return palette.orange400
      return palette.brown400
    }
    case 'slope':
      switch (stat.slopeClass) {
        case 'flat': return palette.green800
        case 'gentle': return palette.lightGreen600
        case 'moderate': return palette.yellow700
        case 'steep': return palette.orange700
        case 'very_steep': return palette.red800
        default: return NO_DATA_COLOR
      }
    case 'aspect':
      switch (stat.aspectCardinal) {
        case 'N': return palette.blue550
        case 'NE': return palette.cyan400
        case 'E': return palette.green400
        case 'SE': return palette.lime400
        case 'S': return palette.amber400
        case 'SW': return palette.deepOrange400
        case 'W': return palette.purple400
        case 'NW': return palette.indigo400
        case 'flat': return NO_DATA_COLOR
        default: return NO_DATA_COLOR
      }
    case 'twi': {
      const v = stat.twiMean
      if (v === null || v === undefined || !Number.isFinite(v)) return NO_DATA_COLOR
      if (v < 6) return palette.amber100
      if (v < 8) return palette.blue300
      if (v < 10) return palette.blue500
      return palette.blue900
    }
    case 'drainage':
      switch (stat.drainageClass) {
        case 'well_drained': return palette.green800
        case 'moderately_drained': return palette.lightGreen600
        case 'imperfectly_drained': return palette.orange800
        case 'waterlogging_prone': return palette.blue800
        default: return NO_DATA_COLOR
      }
    case 'runoff_risk':
      switch (stat.runoffRiskClass) {
        case 'low': return palette.green800
        case 'moderate': return palette.yellow700
        case 'high': return palette.orange700
        case 'very_high': return palette.red800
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
      case 'valid': return palette.green800
      case 'partial_cloud': return palette.orange800
      default: return NO_DATA_COLOR
    }
  }
  if (z.observationQuality === 'cloudy_masked' || z.observationQuality === 'missing' || z.observationQuality === 'out_of_footprint') {
    return NO_DATA_COLOR
  }
  if (metric === 'ndvi') {
    const v = z.ndviMean
    if (v === null || v === undefined || !Number.isFinite(v)) return NO_DATA_COLOR
    if (v < 0.2) return palette.brown100
    if (v < 0.4) return palette.yellow300
    if (v < 0.6) return palette.lightGreen400
    if (v < 0.75) return palette.green600
    return palette.green900
  }
  if (metric === 'ndwi') {
    const v = z.ndwiMean
    if (v === null || v === undefined || !Number.isFinite(v)) return NO_DATA_COLOR
    if (v < -0.5) return palette.orange200
    if (v < -0.2) return palette.yellow200
    if (v < 0.0) return palette.sky300
    return palette.sky700
  }
  // EVI
  const v = z.eviMean
  if (v === null || v === undefined || !Number.isFinite(v)) return NO_DATA_COLOR
  if (v < 0.2) return palette.brown100
  if (v < 0.35) return palette.lime300
  if (v < 0.5) return palette.green400
  return palette.green900
}

export function satelliteDeltaColor(delta: SatelliteZoneDelta): string {
  if (!delta.comparable || delta.ndviDelta === null || !Number.isFinite(delta.ndviDelta)) return NO_DATA_COLOR
  if (delta.ndviDelta <= -0.1) return palette.red800
  if (delta.ndviDelta <= -0.03) return palette.orange700
  if (delta.ndviDelta < 0.03) return palette.slate200
  if (delta.ndviDelta < 0.1) return palette.green400
  return palette.green900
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
    case 'optimal': return palette.green800
    case 'watch': return palette.orange800
    case 'attention': return palette.red800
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
