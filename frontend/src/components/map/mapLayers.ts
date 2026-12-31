import type { Map as MapLibreMap } from 'maplibre-gl'
import { api } from '../../api/client'
import { palette } from '../../theme/colors'
import type { SpatialLayer } from '../../types/api'
import { layerStyleProps } from './mapGeometry'

export const DEFAULT_CENTER: [number, number] = [107.606, -6.915]
export const HIGHLIGHT_SRC = 'bumi-highlight'
export const DRAFT_SRC = 'bumi-draft'
export const CHOROPLETH_SRC = 'bumi-flora-choropleth'
export const TERRAIN_SRC = 'bumi-terrain-choropleth'
export const SATELLITE_SRC = 'bumi-satellite-choropleth'
export const TWIN_SRC = 'bumi-twin-choropleth'
export const TRACE_SRC = 'bumi-hydraulic-trace'
export const ALERT_SRC = 'bumi-hydraulic-alerts'
export const WN_EDGES_SRC = 'bumi-wn-edges'
export const WN_NODES_SRC = 'bumi-wn-nodes'
export const WN_DRAFT_SRC = 'bumi-wn-draft'

export function mapLayerIds(code: string) {
  return {
    sourceId: `mvt-${code}`,
    fillId: `ly-${code}-fill`,
    lineId: `ly-${code}-line`,
    circleId: `ly-${code}-circle`,
  }
}

export function syncMvtLayers(
  map: MapLibreMap,
  farmId: string,
  layers: SpatialLayer[],
  visibility: Record<string, boolean>,
  opacity: Record<string, number>,
  assetCategory: string,
  tileRev: number,
): void {
  // Remove stale farm MVT layers on farm/tileRev reload
  const styleLayers = map.getStyle()?.layers ?? []
  for (const sl of styleLayers) {
    if (sl.id.startsWith('ly-')) map.removeLayer(sl.id)
  }
  const styleSources = Object.keys(map.getStyle()?.sources ?? {})
  for (const srcId of styleSources) {
    if (srcId.startsWith('mvt-')) map.removeSource(srcId)
  }

  const ordered = [...layers].sort((a, b) => a.zOrder - b.zOrder)
  for (const layer of ordered) {
    if (layer.sourceKind !== 'mvt_vector') continue
    const ids = mapLayerIds(layer.code)
    const st = layerStyleProps(layer)
    const vis = (visibility[layer.code] ?? layer.defaultVisible) ? 'visible' : 'none'
    const op = opacity[layer.code] ?? 1
    const filter =
      layer.code === 'assets' && assetCategory
        ? (['==', ['get', 'category'], assetCategory] as const)
        : undefined

    map.addSource(ids.sourceId, {
      type: 'vector',
      tiles: [api.gisTileUrl(farmId, layer.code, tileRev)],
      minzoom: layer.minZoom,
      maxzoom: layer.maxZoom,
    })

    map.addLayer({
      id: ids.fillId,
      type: 'fill',
      source: ids.sourceId,
      'source-layer': layer.code,
      filter: filter
        ? (['all', ['==', ['geometry-type'], 'Polygon'], filter] as never)
        : (['==', ['geometry-type'], 'Polygon'] as never),
      layout: { visibility: vis },
      paint: { 'fill-color': st.fillColor, 'fill-opacity': st.fillOpacity * op },
    })

    map.addLayer({
      id: ids.lineId,
      type: 'line',
      source: ids.sourceId,
      'source-layer': layer.code,
      ...(filter ? { filter: filter as never } : {}),
      layout: { visibility: vis },
      paint: { 'line-color': st.lineColor, 'line-width': st.lineWidth, 'line-opacity': op },
    })

    map.addLayer({
      id: ids.circleId,
      type: 'circle',
      source: ids.sourceId,
      'source-layer': layer.code,
      filter: filter
        ? (['all', ['==', ['geometry-type'], 'Point'], filter] as never)
        : (['==', ['geometry-type'], 'Point'] as never),
      layout: { visibility: vis },
      paint: {
        'circle-color': st.circleColor,
        'circle-radius': st.circleRadius,
        'circle-stroke-color': palette.white,
        'circle-stroke-width': 1.5,
        'circle-opacity': op,
      },
    })
  }
}

function ensureEmptyGeoJsonSource(map: MapLibreMap, sourceId: string): void {
  if (!map.getSource(sourceId)) {
    map.addSource(sourceId, { type: 'geojson', data: { type: 'FeatureCollection', features: [] } })
  }
}

export function ensureOverlayLayers(map: MapLibreMap): void {
  ensureEmptyGeoJsonSource(map, CHOROPLETH_SRC)
  if (!map.getLayer('bumi-flora-fill')) {
    map.addLayer({
      id: 'bumi-flora-fill',
      type: 'fill',
      source: CHOROPLETH_SRC,
      paint: { 'fill-color': ['get', 'fillColor'], 'fill-opacity': 0.58 },
    })
  }
  if (!map.getLayer('bumi-flora-outline')) {
    map.addLayer({
      id: 'bumi-flora-outline',
      type: 'line',
      source: CHOROPLETH_SRC,
      paint: { 'line-color': palette.slate800, 'line-width': 1.25 },
    })
  }

  ensureEmptyGeoJsonSource(map, TERRAIN_SRC)
  if (!map.getLayer('bumi-terrain-fill')) {
    map.addLayer({
      id: 'bumi-terrain-fill',
      type: 'fill',
      source: TERRAIN_SRC,
      paint: { 'fill-color': ['get', 'fillColor'], 'fill-opacity': 0.58 },
    })
  }
  if (!map.getLayer('bumi-terrain-outline')) {
    map.addLayer({
      id: 'bumi-terrain-outline',
      type: 'line',
      source: TERRAIN_SRC,
      paint: { 'line-color': palette.slate700, 'line-width': 1.25 },
    })
  }

  ensureEmptyGeoJsonSource(map, SATELLITE_SRC)
  if (!map.getLayer('bumi-sat-fill')) {
    map.addLayer({
      id: 'bumi-sat-fill',
      type: 'fill',
      source: SATELLITE_SRC,
      paint: { 'fill-color': ['get', 'fillColor'], 'fill-opacity': 0.62 },
    })
  }
  if (!map.getLayer('bumi-sat-outline')) {
    map.addLayer({
      id: 'bumi-sat-outline',
      type: 'line',
      source: SATELLITE_SRC,
      paint: { 'line-color': palette.slate800, 'line-width': 1.25 },
    })
  }

  ensureEmptyGeoJsonSource(map, TWIN_SRC)
  if (!map.getLayer('bumi-twin-fill')) {
    map.addLayer({
      id: 'bumi-twin-fill',
      type: 'fill',
      source: TWIN_SRC,
      paint: { 'fill-color': ['get', 'fillColor'], 'fill-opacity': 0.56 },
    })
  }
  if (!map.getLayer('bumi-twin-outline')) {
    map.addLayer({
      id: 'bumi-twin-outline',
      type: 'line',
      source: TWIN_SRC,
      paint: { 'line-color': palette.slate900, 'line-width': 1.5 },
    })
  }

  ensureEmptyGeoJsonSource(map, ALERT_SRC)
  if (!map.getLayer('bumi-hydraulic-alert-line')) {
    map.addLayer({
      id: 'bumi-hydraulic-alert-line',
      type: 'line',
      source: ALERT_SRC,
      paint: { 'line-color': ['get', 'color'], 'line-width': 5 },
    })
  }
  if (!map.getLayer('bumi-hydraulic-alert-point')) {
    map.addLayer({
      id: 'bumi-hydraulic-alert-point',
      type: 'circle',
      source: ALERT_SRC,
      filter: ['==', ['geometry-type'], 'Point'],
      paint: { 'circle-color': ['get', 'color'], 'circle-radius': 8, 'circle-stroke-color': palette.white, 'circle-stroke-width': 2 },
    })
  }

  ensureEmptyGeoJsonSource(map, TRACE_SRC)
  if (!map.getLayer('bumi-trace-zone')) {
    map.addLayer({
      id: 'bumi-trace-zone',
      type: 'fill',
      source: TRACE_SRC,
      filter: ['==', ['get', 'kind'], 'reached_zone'],
      paint: { 'fill-color': palette.sky600, 'fill-opacity': 0.22 },
    })
  }
  if (!map.getLayer('bumi-trace-edge')) {
    map.addLayer({
      id: 'bumi-trace-edge',
      type: 'line',
      source: TRACE_SRC,
      filter: ['==', ['get', 'kind'], 'trace_edge'],
      paint: { 'line-color': palette.cyan500, 'line-width': 4 },
    })
  }
  if (!map.getLayer('bumi-trace-node')) {
    map.addLayer({
      id: 'bumi-trace-node',
      type: 'circle',
      source: TRACE_SRC,
      filter: ['==', ['geometry-type'], 'Point'],
      paint: {
        'circle-color': ['get', 'color'],
        'circle-radius': 8,
        'circle-stroke-color': palette.white,
        'circle-stroke-width': 2,
      },
    })
  }

  ensureEmptyGeoJsonSource(map, HIGHLIGHT_SRC)
  if (!map.getLayer('bumi-hl-fill')) {
    map.addLayer({
      id: 'bumi-hl-fill',
      type: 'fill',
      source: HIGHLIGHT_SRC,
      filter: ['==', ['geometry-type'], 'Polygon'],
      paint: { 'fill-color': palette.amber500, 'fill-opacity': 0.25 },
    })
  }
  if (!map.getLayer('bumi-hl-line')) {
    map.addLayer({
      id: 'bumi-hl-line',
      type: 'line',
      source: HIGHLIGHT_SRC,
      paint: { 'line-color': palette.amber600, 'line-width': 3 },
    })
  }
  if (!map.getLayer('bumi-hl-point')) {
    map.addLayer({
      id: 'bumi-hl-point',
      type: 'circle',
      source: HIGHLIGHT_SRC,
      filter: ['==', ['geometry-type'], 'Point'],
      paint: { 'circle-color': palette.amber500, 'circle-radius': 9, 'circle-stroke-color': palette.white, 'circle-stroke-width': 2 },
    })
  }

  ensureEmptyGeoJsonSource(map, DRAFT_SRC)
  if (!map.getLayer('bumi-draft-fill')) {
    map.addLayer({
      id: 'bumi-draft-fill',
      type: 'fill',
      source: DRAFT_SRC,
      filter: ['==', ['geometry-type'], 'Polygon'],
      paint: { 'fill-color': palette.blue600, 'fill-opacity': 0.2 },
    })
  }
  if (!map.getLayer('bumi-draft-line')) {
    map.addLayer({
      id: 'bumi-draft-line',
      type: 'line',
      source: DRAFT_SRC,
      paint: { 'line-color': palette.blue700, 'line-width': 2.5, 'line-dasharray': [2, 2] },
    })
  }
  if (!map.getLayer('bumi-draft-point')) {
    map.addLayer({
      id: 'bumi-draft-point',
      type: 'circle',
      source: DRAFT_SRC,
      filter: ['==', ['geometry-type'], 'Point'],
      paint: { 'circle-color': palette.blue700, 'circle-radius': 5, 'circle-stroke-color': palette.white, 'circle-stroke-width': 1.5 },
    })
  }

  ensureEmptyGeoJsonSource(map, WN_EDGES_SRC)
  if (!map.getLayer('bumi-wn-edge-line')) {
    map.addLayer({
      id: 'bumi-wn-edge-line',
      type: 'line',
      source: WN_EDGES_SRC,
      paint: {
        'line-color': ['get', 'color'],
        'line-width': ['get', 'width'],
        'line-opacity': 0.92,
      },
    })
  }

  ensureEmptyGeoJsonSource(map, WN_NODES_SRC)
  if (!map.getLayer('bumi-wn-node-circle')) {
    map.addLayer({
      id: 'bumi-wn-node-circle',
      type: 'circle',
      source: WN_NODES_SRC,
      paint: {
        'circle-color': ['get', 'color'],
        'circle-radius': ['get', 'radius'],
        'circle-stroke-color': palette.white,
        'circle-stroke-width': 2,
      },
    })
  }

  ensureEmptyGeoJsonSource(map, WN_DRAFT_SRC)
  if (!map.getLayer('bumi-wn-draft-line')) {
    map.addLayer({
      id: 'bumi-wn-draft-line',
      type: 'line',
      source: WN_DRAFT_SRC,
      filter: ['==', ['geometry-type'], 'LineString'],
      paint: { 'line-color': palette.amber600, 'line-width': 3, 'line-dasharray': [2, 2] },
    })
  }
  if (!map.getLayer('bumi-wn-draft-point')) {
    map.addLayer({
      id: 'bumi-wn-draft-point',
      type: 'circle',
      source: WN_DRAFT_SRC,
      filter: ['==', ['geometry-type'], 'Point'],
      paint: { 'circle-color': palette.amber600, 'circle-radius': 6, 'circle-stroke-color': palette.white, 'circle-stroke-width': 1.5 },
    })
  }
}

export function applyLayerPaintFilters(
  map: MapLibreMap,
  layers: SpatialLayer[],
  visibility: Record<string, boolean>,
  opacity: Record<string, number>,
  assetCategory: string,
): void {
  for (const layer of layers) {
    const ids = mapLayerIds(layer.code)
    const vis = (visibility[layer.code] ?? layer.defaultVisible) ? 'visible' : 'none'
    const op = opacity[layer.code] ?? 1
    const st = layerStyleProps(layer)
    if (map.getLayer(ids.fillId)) {
      map.setLayoutProperty(ids.fillId, 'visibility', vis)
      map.setPaintProperty(ids.fillId, 'fill-opacity', st.fillOpacity * op)
    }
    if (map.getLayer(ids.lineId)) {
      map.setLayoutProperty(ids.lineId, 'visibility', vis)
      map.setPaintProperty(ids.lineId, 'line-opacity', op)
    }
    if (map.getLayer(ids.circleId)) {
      map.setLayoutProperty(ids.circleId, 'visibility', vis)
      map.setPaintProperty(ids.circleId, 'circle-opacity', op)
    }
    if (layer.code === 'assets') {
      const filter = assetCategory ? (['==', ['get', 'category'], assetCategory] as const) : undefined
      if (map.getLayer(ids.fillId)) {
        map.setFilter(
          ids.fillId,
          filter
            ? (['all', ['==', ['geometry-type'], 'Polygon'], filter] as never)
            : (['==', ['geometry-type'], 'Polygon'] as never),
        )
      }
      if (map.getLayer(ids.lineId)) {
        map.setFilter(ids.lineId, filter ? (filter as never) : null)
      }
      if (map.getLayer(ids.circleId)) {
        map.setFilter(
          ids.circleId,
          filter
            ? (['all', ['==', ['geometry-type'], 'Point'], filter] as never)
            : (['==', ['geometry-type'], 'Point'] as never),
        )
      }
    }
  }
}
