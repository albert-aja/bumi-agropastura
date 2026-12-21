import type { StyleSpecification } from 'maplibre-gl'
import type { Locale } from '../../i18n'
import type { GeoJsonFeature, GeoJsonFeatureCollection, GeoJsonGeometry, SpatialLayer } from '../../types/api'

export type BasemapId = 'osm' | 'topo' | 'blank'
export type MapToolMode = 'inspect' | 'measure-distance' | 'measure-area' | 'draw'
export type DrawGeomType = 'Point' | 'LineString' | 'Polygon'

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
