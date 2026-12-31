import { useEffect, type MutableRefObject } from 'react'
import type { GeoJSONSource, Map as MapLibreMap } from 'maplibre-gl'
import {
  buildDigitalTwinChoroplethGeoJson,
  buildDraftFeatureCollection,
  buildFloraChoroplethGeoJson,
  buildHydraulicAlertGeoJson,
  buildHydraulicTraceGeoJson,
  buildSatelliteChoroplethGeoJson,
  buildSatelliteDeltaChoroplethGeoJson,
  buildTerrainChoroplethGeoJson,
  type DrawGeomType,
  type FloraChoroplethMetric,
  type MapToolMode,
  type SatelliteChoroplethMetric,
  type TerrainChoroplethMetric,
} from './mapGeometry'
import {
  ALERT_SRC,
  applyLayerPaintFilters,
  CHOROPLETH_SRC,
  DRAFT_SRC,
  ensureOverlayLayers,
  HIGHLIGHT_SRC,
  SATELLITE_SRC,
  syncMvtLayers,
  TERRAIN_SRC,
  TRACE_SRC,
  TWIN_SRC,
  WN_DRAFT_SRC,
  WN_EDGES_SRC,
  WN_NODES_SRC,
} from './mapLayers'
import {
  buildWaterNetworkDraftGeoJson,
  buildWaterNetworkEdgesGeoJson,
  buildWaterNetworkNodesGeoJson,
} from './waterNetworkGeoJson'
import type {
  DigitalTwinState,
  FarmSatelliteSummary,
  FarmTerrainSummary,
  FeatureVersion,
  FloraSpatialSummary,
  HydraulicNetwork,
  HydraulicTrace,
  SatelliteComparison,
  SpatialLayer,
  WaterNetwork,
} from '../../types/api'

interface UseFarmMapOverlaysParams {
  mapRef: MutableRefObject<MapLibreMap | null>
  mapReady: boolean
  farmId: string
  styleSeq: number
  setStyleSeq: (fn: (s: number) => number) => void
  tileRev: number
  layers: SpatialLayer[]
  visibility: Record<string, boolean>
  opacity: Record<string, number>
  assetCategory: string
  history: FeatureVersion[]
  previewVersionId: string | null
  mode: MapToolMode
  drawGeomType: DrawGeomType
  vertices: [number, number][]
  floraSummary: FloraSpatialSummary | null
  choroplethMetric: FloraChoroplethMetric
  terrainSummary: FarmTerrainSummary | null
  terrainMetric: TerrainChoroplethMetric
  satSummary: FarmSatelliteSummary | null
  satComparison: SatelliteComparison | null
  satMetric: SatelliteChoroplethMetric
  twinState: DigitalTwinState | null
  twinOverlay: boolean
  hydNetwork: HydraulicNetwork | null
  showHydraulics: boolean
  activeTrace: HydraulicTrace | null
  waterNetwork: WaterNetwork | null
  showWaterNetwork: boolean
  wnSelectedNodeId: string | null
  wnSelectedEdgeId: string | null
  wnDraftCoords: [number, number][]
  wnDraftAsLine: boolean
}

export function useFarmMapOverlays({
  mapRef,
  mapReady,
  farmId,
  styleSeq,
  setStyleSeq,
  tileRev,
  layers,
  visibility,
  opacity,
  assetCategory,
  history,
  previewVersionId,
  mode,
  drawGeomType,
  vertices,
  floraSummary,
  choroplethMetric,
  terrainSummary,
  terrainMetric,
  satSummary,
  satComparison,
  satMetric,
  twinState,
  twinOverlay,
  hydNetwork,
  showHydraulics,
  activeTrace,
  waterNetwork,
  showWaterNetwork,
  wnSelectedNodeId,
  wnSelectedEdgeId,
  wnDraftCoords,
  wnDraftAsLine,
}: UseFarmMapOverlaysParams): void {
  // Sync MVT layers & overlay sources onto the MapLibre instance
  useEffect(() => {
    const map = mapRef.current
    if (!map || !mapReady || !farmId) return
    if (!map.isStyleLoaded()) {
      // raster tiles (satellite) can still be loading: try again once the map settles
      const retry = () => setStyleSeq((s) => s + 1)
      map.once('idle', retry)
      return () => { map.off('idle', retry) }
    }
    syncMvtLayers(map, farmId, layers, visibility, opacity, assetCategory, tileRev)
    ensureOverlayLayers(map)
  }, [farmId, layers, mapReady, styleSeq, tileRev]) // eslint-disable-line react-hooks/exhaustive-deps

  // Update layer visibility, opacity, and asset category filter without rebuilding sources
  useEffect(() => {
    const map = mapRef.current
    if (!map || !mapReady) return
    // no isStyleLoaded() gate: a toggle must not be dropped while tiles load; getLayer guards each call
    applyLayerPaintFilters(map, layers, visibility, opacity, assetCategory)
  }, [layers, visibility, opacity, assetCategory, mapReady, styleSeq])

  // Sync highlighted geometry (selected or historical version preview)
  useEffect(() => {
    const map = mapRef.current
    if (!map || !mapReady) return
    const src = map.getSource(HIGHLIGHT_SRC) as GeoJSONSource | undefined
    if (!src) return
    const active = previewVersionId
      ? history.find((v) => v.id === previewVersionId) ?? null
      : history.find((v) => v.current) ?? history[0] ?? null
    if (active?.geometry) {
      src.setData({
        type: 'FeatureCollection',
        features: [{ type: 'Feature', geometry: active.geometry as never, properties: {} }],
      })
    } else {
      src.setData({ type: 'FeatureCollection', features: [] })
    }
  }, [history, previewVersionId, mapReady, styleSeq])

  // Sync draft vertices/shapes for measure & draw modes
  useEffect(() => {
    const map = mapRef.current
    if (!map || !mapReady) return
    const src = map.getSource(DRAFT_SRC) as GeoJSONSource | undefined
    if (!src) return
    if (mode === 'inspect' || vertices.length === 0) {
      src.setData({ type: 'FeatureCollection', features: [] })
      return
    }
    const gt: DrawGeomType =
      mode === 'measure-distance' ? 'LineString' : mode === 'measure-area' ? 'Polygon' : drawGeomType
    src.setData(buildDraftFeatureCollection(gt, vertices) as never)
  }, [mode, drawGeomType, vertices, mapReady, styleSeq])

  // Sync Flora choropleth GeoJSON overlay
  useEffect(() => {
    const map = mapRef.current
    if (!map || !mapReady) return
    const src = map.getSource(CHOROPLETH_SRC) as GeoJSONSource | undefined
    if (!src) return
    src.setData(buildFloraChoroplethGeoJson(floraSummary?.zones ?? [], choroplethMetric) as never)
  }, [floraSummary, choroplethMetric, mapReady, styleSeq])

  // Sync Terrain choropleth GeoJSON overlay
  useEffect(() => {
    const map = mapRef.current
    if (!map || !mapReady) return
    const src = map.getSource(TERRAIN_SRC) as GeoJSONSource | undefined
    if (!src) return
    src.setData(
      buildTerrainChoroplethGeoJson(
        terrainSummary?.zones ?? [],
        terrainMetric,
        terrainSummary?.elevationMinM,
        terrainSummary?.elevationMaxM,
      ) as never,
    )
  }, [terrainSummary, terrainMetric, mapReady, styleSeq])

  // Sync Satellite choropleth GeoJSON overlay
  useEffect(() => {
    const map = mapRef.current
    if (!map || !mapReady) return
    const src = map.getSource(SATELLITE_SRC) as GeoJSONSource | undefined
    if (!src) return
    if (satMetric === 'ndvi_delta') {
      src.setData(buildSatelliteDeltaChoroplethGeoJson(satComparison?.zones ?? []) as never)
    } else {
      src.setData(buildSatelliteChoroplethGeoJson(satSummary?.zones ?? [], satMetric) as never)
    }
  }, [satSummary, satComparison, satMetric, mapReady, styleSeq])

  // Sync Farm Digital Twin condition overlay
  useEffect(() => {
    const map = mapRef.current
    if (!map || !mapReady) return
    const src = map.getSource(TWIN_SRC) as GeoJSONSource | undefined
    if (!src) return
    src.setData(buildDigitalTwinChoroplethGeoJson(twinState?.zones ?? [], twinOverlay) as never)
  }, [twinState, twinOverlay, mapReady, styleSeq])

  // Live hydraulic alerts, shown while the hydraulics panel is open
  useEffect(() => {
    const map = mapRef.current
    if (!map || !mapReady) return
    const src = map.getSource(ALERT_SRC) as GeoJSONSource | undefined
    if (!src) return
    src.setData(buildHydraulicAlertGeoJson(showHydraulics ? hydNetwork : null) as never)
  }, [hydNetwork, showHydraulics, mapReady, styleSeq])

  // Sync hydraulic trace highlight GeoJSON overlay
  useEffect(() => {
    const map = mapRef.current
    if (!map || !mapReady) return
    const src = map.getSource(TRACE_SRC) as GeoJSONSource | undefined
    if (!src) return
    src.setData(buildHydraulicTraceGeoJson(hydNetwork, activeTrace, floraSummary?.zones ?? []) as never)
  }, [hydNetwork, activeTrace, floraSummary, mapReady, styleSeq])

  // Sync Unified Water-Network topology overlay (PR 2)
  useEffect(() => {
    const map = mapRef.current
    if (!map || !mapReady) return
    const edgeSrc = map.getSource(WN_EDGES_SRC) as GeoJSONSource | undefined
    const nodeSrc = map.getSource(WN_NODES_SRC) as GeoJSONSource | undefined
    if (!edgeSrc || !nodeSrc) return
    if (!showWaterNetwork || !waterNetwork) {
      edgeSrc.setData({ type: 'FeatureCollection', features: [] })
      nodeSrc.setData({ type: 'FeatureCollection', features: [] })
      return
    }
    edgeSrc.setData(buildWaterNetworkEdgesGeoJson(waterNetwork.edges, waterNetwork.nodes, wnSelectedEdgeId) as never)
    nodeSrc.setData(buildWaterNetworkNodesGeoJson(waterNetwork.nodes, wnSelectedNodeId) as never)
  }, [waterNetwork, showWaterNetwork, wnSelectedNodeId, wnSelectedEdgeId, mapReady, styleSeq])

  // Sync Unified Water-Network live editing draft (place node / draw pipe preview)
  useEffect(() => {
    const map = mapRef.current
    if (!map || !mapReady) return
    const src = map.getSource(WN_DRAFT_SRC) as GeoJSONSource | undefined
    if (!src) return
    if (!showWaterNetwork || wnDraftCoords.length === 0) {
      src.setData({ type: 'FeatureCollection', features: [] })
      return
    }
    src.setData(buildWaterNetworkDraftGeoJson(wnDraftCoords, wnDraftAsLine) as never)
  }, [showWaterNetwork, wnDraftCoords, wnDraftAsLine, mapReady, styleSeq])
}
