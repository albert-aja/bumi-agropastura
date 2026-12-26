import { fmtFixed } from '../../lib/locale'
import { palette } from '../../theme/colors'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import type { GeoJSONSource, Map as MapLibreMap, MapMouseEvent } from 'maplibre-gl'
import 'maplibre-gl/dist/maplibre-gl.css'
import TrackerCard from './TrackerCard'
import { useTrackerLayer } from './useTrackerLayer'
import {
  Boxes, Download, Droplets, Layers, Map as MapIcon, Maximize, MousePointer2, Mountain, PenLine, Ruler,
  Satellite, Square, Upload, type LucideIcon,
} from 'lucide-react'
import { EmptyState } from '../ui'
import { API_BASE, api, getAccessToken } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { atLeast } from '../../lib/roles'
import type {
  DigitalTwinBenchmark,
  DigitalTwinComparison,
  DigitalTwinState,
  DigitalTwinTimeline,
  DigitalTwinZone,
  Farm,
  FarmSatelliteSummary,
  FarmTerrainSummary,
  FeatureVersion,
  FloraSpatialSummary,
  FloraZoneSpatial,
  GisSummary,
  HydraulicNetwork,
  HydraulicTrace,
  MeasureResult,
  Role,
  SatelliteComparison,
  SatelliteObservation,
  SpatialLayer,
  SpatialProcessingRun,
  SpatialSearchResult,
  TerrainDataset,
  VegetationIndexResult,
  ZoneSummary,
  ZoneTerrainStat,
} from '../../types/api'
import DigitalTwinPanel from './DigitalTwinPanel'
import FeatureInspector from './FeatureInspector'
import ImportWizardModal from './ImportWizardModal'
import IrrigationNetworkPanel from './IrrigationNetworkPanel'
import MapLayerPanel from './MapLayerPanel'
import MapSearchBar from './MapSearchBar'
import MeasureDrawToolbar from './MeasureDrawToolbar'
import SatelliteIntelligencePanel from './SatelliteIntelligencePanel'
import TerrainIntelligencePanel from './TerrainIntelligencePanel'
import {
  buildDraftFeatureCollection,
  buildDraftGeometry,
  buildDigitalTwinChoroplethGeoJson,
  buildFloraChoroplethGeoJson,
  buildHydraulicAlertGeoJson,
  buildHydraulicTraceGeoJson,
  buildMapStyle,
  DEFAULT_BASEMAP,
  buildSatelliteChoroplethGeoJson,
  buildSatelliteDeltaChoroplethGeoJson,
  buildTerrainChoroplethGeoJson,
  layerStyleProps,
  parseCoordSearch,
  type BasemapId,
  type DrawGeomType,
  type FloraChoroplethMetric,
  type MapToolMode,
  type SatelliteChoroplethMetric,
  type SelectedFeatureRef,
  type TerrainChoroplethMetric,
} from './mapGeometry'

interface FarmMapViewProps {
  farms: Farm[]
  zones: ZoneSummary[]
  locale: Locale
  roleOf: (farmId: string) => Role | undefined
  onOpenZoneFlora: (zoneId: string) => void
  onZoneAreaSynced: () => void
  initialCenter?: [number, number] | null
}

const DEFAULT_CENTER: [number, number] = [107.606, -6.915]
const HIGHLIGHT_SRC = 'bumi-highlight'
const DRAFT_SRC = 'bumi-draft'
const CHOROPLETH_SRC = 'bumi-flora-choropleth'
const TERRAIN_SRC = 'bumi-terrain-choropleth'
const SATELLITE_SRC = 'bumi-satellite-choropleth'
const TWIN_SRC = 'bumi-twin-choropleth'
const TRACE_SRC = 'bumi-hydraulic-trace'
const ALERT_SRC = 'bumi-hydraulic-alerts'

function mapLayerIds(code: string) {
  return {
    sourceId: `mvt-${code}`,
    fillId: `ly-${code}-fill`,
    lineId: `ly-${code}-line`,
    circleId: `ly-${code}-circle`,
  }
}

export default function FarmMapView({
  farms,
  zones,
  locale,
  roleOf,
  onOpenZoneFlora,
  onZoneAreaSynced,
  initialCenter,
}: FarmMapViewProps) {
  const [farmId, setFarmId] = useState<string>(() => farms[0]?.id ?? '')
  useEffect(() => {
    if (!farmId && farms.length > 0) setFarmId(farms[0].id)
  }, [farmId, farms])

  const role = roleOf(farmId)
  const canManage = atLeast(role, 'manager')
  const canExport = atLeast(role, 'supervisor')

  const [summary, setSummary] = useState<GisSummary | null>(null)
  const [layers, setLayers] = useState<SpatialLayer[]>([])
  const [visibility, setVisibility] = useState<Record<string, boolean>>({})
  const [opacity, setOpacity] = useState<Record<string, number>>({})
  const [basemap, setBasemap] = useState<BasemapId>(DEFAULT_BASEMAP)
  const [assetCategory, setAssetCategory] = useState('')
  const [showLayers, setShowLayers] = useState(() => typeof window === 'undefined' || window.innerWidth > 960)
  const [tileRev, setTileRev] = useState(0)

  const [mode, setMode] = useState<MapToolMode>('inspect')
  const [vertices, setVertices] = useState<[number, number][]>([])
  const [measureResult, setMeasureResult] = useState<MeasureResult | null>(null)
  const [measuring, setMeasuring] = useState(false)

  const [drawGeomType, setDrawGeomType] = useState<DrawGeomType>('Polygon')
  const [drawTarget, setDrawTarget] = useState<'new_asset' | 'edit_selected'>('new_asset')
  const [assetCode, setAssetCode] = useState('')
  const [assetName, setAssetName] = useState('')
  const [assetCatInput, setAssetCatInput] = useState('warehouse')
  const [changeReason, setChangeReason] = useState('')
  const [saving, setSaving] = useState(false)
  const [toolErr, setToolErr] = useState('')
  const [toolNotice, setToolNotice] = useState('')

  const [selected, setSelected] = useState<SelectedFeatureRef | null>(null)
  const [history, setHistory] = useState<FeatureVersion[]>([])
  const [loadingHistory, setLoadingHistory] = useState(false)
  const [previewVersionId, setPreviewVersionId] = useState<string | null>(null)
  const [syncingArea, setSyncingArea] = useState(false)

  const [searchQuery, setSearchQuery] = useState('')
  const [searchResults, setSearchResults] = useState<SpatialSearchResult[]>([])
  const [searching, setSearching] = useState(false)
  const [hasSearched, setHasSearched] = useState(false)

  const [importOpen, setImportOpen] = useState(false)
  const [exporting, setExporting] = useState(false)
  const [error, setError] = useState('')
  const [hud, setHud] = useState<{ lat: number; lon: number; zoom: number } | null>(null)
  const [mapReady, setMapReady] = useState(false)
  const [styleSeq, setStyleSeq] = useState(0)

  // Phase 3: Hydraulics & Flora spatial state
  const [showHydraulics, setShowHydraulics] = useState(false)
  const [hydNetwork, setHydNetwork] = useState<HydraulicNetwork | null>(null)
  const [floraSummary, setFloraSummary] = useState<FloraSpatialSummary | null>(null)
  const [loadingHyd, setLoadingHyd] = useState(false)
  const [choroplethMetric, setChoroplethMetric] = useState<FloraChoroplethMetric>('none')
  const [floraDate, setFloraDate] = useState('')
  const [activeTrace, setActiveTrace] = useState<HydraulicTrace | null>(null)
  const [traceDirection, setTraceDirection] = useState<'both' | 'downstream' | 'upstream'>('both')

  // Phase 4: Terrain Intelligence state
  const [showTerrain, setShowTerrain] = useState(false)
  const [terrainSummary, setTerrainSummary] = useState<FarmTerrainSummary | null>(null)
  const [terrainDatasets, setTerrainDatasets] = useState<TerrainDataset[]>([])
  const [terrainRuns, setTerrainRuns] = useState<SpatialProcessingRun[]>([])
  const [terrainMetric, setTerrainMetric] = useState<TerrainChoroplethMetric>('none')
  const [loadingTerrain, setLoadingTerrain] = useState(false)

  // Phase 5: Satellite Intelligence state
  const [showSatellite, setShowSatellite] = useState(false)
  const [satSummary, setSatSummary] = useState<FarmSatelliteSummary | null>(null)
  const [satObs, setSatObs] = useState<SatelliteObservation[]>([])
  const [satRuns, setSatRuns] = useState<SpatialProcessingRun[]>([])
  const [satComparison, setSatComparison] = useState<SatelliteComparison | null>(null)
  const [satMetric, setSatMetric] = useState<SatelliteChoroplethMetric>('none')
  const [satDate, setSatDate] = useState('')
  const [loadingSat, setLoadingSat] = useState(false)

  // Phase 6: Farm Digital Twin state
  const [showTwin, setShowTwin] = useState(false)
  const [twinState, setTwinState] = useState<DigitalTwinState | null>(null)
  const [twinTimeline, setTwinTimeline] = useState<DigitalTwinTimeline | null>(null)
  const [twinComparison, setTwinComparison] = useState<DigitalTwinComparison | null>(null)
  const [twinBenchmark, setTwinBenchmark] = useState<DigitalTwinBenchmark | null>(null)
  const [twinAsOf, setTwinAsOf] = useState('')
  const [twinOverlay, setTwinOverlay] = useState(false)
  const [loadingTwin, setLoadingTwin] = useState(false)

  const containerRef = useRef<HTMLDivElement | null>(null)
  const mapRef = useRef<MapLibreMap | null>(null)
  useEffect(() => {
    const map = mapRef.current
    if (map && mapReady && initialCenter) map.flyTo({ center: initialCenter, zoom: 17 })
  }, [initialCenter, mapReady])
  const tokenRef = useRef<string | null>(null)
  const modeRef = useRef<MapToolMode>(mode)
  const drawGeomTypeRef = useRef<DrawGeomType>(drawGeomType)
  const layersRef = useRef<SpatialLayer[]>(layers)
  const fittedFarmRef = useRef<string | null>(null)
  const benchmarkFarmRef = useRef<string>('')
  benchmarkFarmRef.current = farmId
  const benchmarkRequestRef = useRef(0)

  const trackerLayer = useTrackerLayer(mapReady ? mapRef.current : null, farmId, styleSeq, mode === 'inspect')

  modeRef.current = mode
  drawGeomTypeRef.current = drawGeomType
  layersRef.current = layers

  // Keep Supabase JWT cached in ref for synchronous MapLibre transformRequest
  useEffect(() => {
    void getAccessToken().then((tok) => { tokenRef.current = tok })
    const timer = setInterval(() => {
      void getAccessToken().then((tok) => { tokenRef.current = tok })
    }, 30_000)
    return () => clearInterval(timer)
  }, [])

  const loadFarmMeta = useCallback(async (targetFarmId: string) => {
    if (!targetFarmId) return
    try {
      const [sum, lys] = await Promise.all([api.gisSummary(targetFarmId), api.gisLayers(targetFarmId)])
      setSummary(sum)
      setLayers(lys)
      setVisibility((prev) => {
        const next: Record<string, boolean> = {}
        for (const l of lys) next[l.code] = prev[l.code] ?? l.defaultVisible
        return next
      })
      setOpacity((prev) => {
        const next: Record<string, number> = {}
        for (const l of lys) next[l.code] = prev[l.code] ?? 1
        return next
      })
      setError('')
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    }
  }, [])

  const loadHydraulics = useCallback(async (targetFarmId: string, targetDate: string) => {
    if (!targetFarmId) return
    setLoadingHyd(true)
    try {
      const [net, fl] = await Promise.all([
        api.gisHydraulicNetwork(targetFarmId),
        api.gisFloraWaterBalance(targetFarmId, targetDate || undefined),
      ])
      setHydNetwork(net)
      setFloraSummary(fl)
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setLoadingHyd(false)
    }
  }, [])

  const loadTerrain = useCallback(async (targetFarmId: string) => {
    if (!targetFarmId) return
    setLoadingTerrain(true)
    try {
      const [sum, ds, rns] = await Promise.all([
        api.gisTerrainZones(targetFarmId),
        api.gisTerrainDatasets(targetFarmId),
        api.gisTerrainRuns(targetFarmId),
      ])
      setTerrainSummary(sum)
      setTerrainDatasets(ds)
      setTerrainRuns(rns)
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setLoadingTerrain(false)
    }
  }, [])

  const loadSatellite = useCallback(async (targetFarmId: string, targetDate: string) => {
    if (!targetFarmId) return
    setLoadingSat(true)
    try {
      const [sum, obs, rns] = await Promise.all([
        api.gisSatelliteIndices(targetFarmId, targetDate || undefined),
        api.gisSatelliteObservations(targetFarmId),
        api.gisSatelliteRuns(targetFarmId),
      ])
      setSatSummary(sum)
      setSatObs(obs)
      setSatRuns(rns)
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setLoadingSat(false)
    }
  }, [])

  const loadTwin = useCallback(async (targetFarmId: string, asOf: string) => {
    if (!targetFarmId) return
    setLoadingTwin(true)
    try {
      const [st, tl] = await Promise.all([
        api.gisDigitalTwinState(targetFarmId, asOf || undefined),
        api.gisDigitalTwinTimeline(targetFarmId),
      ])
      setTwinState(st)
      setTwinTimeline(tl)
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setLoadingTwin(false)
    }
  }, [])

  useEffect(() => {
    if (!farmId) return
    setSelected(null)
    setHistory([])
    setPreviewVersionId(null)
    setVertices([])
    setMeasureResult(null)
    setSearchResults([])
    setHasSearched(false)
    setActiveTrace(null)
    setSatComparison(null)
    setSatDate('')
    setTwinComparison(null)
    setTwinBenchmark(null)
    setTwinAsOf('')
    setMode('inspect')
    fittedFarmRef.current = null
    void loadFarmMeta(farmId)
    void loadHydraulics(farmId, floraDate)
    void loadTerrain(farmId)
    void loadSatellite(farmId, '')
    void loadTwin(farmId, '')
  }, [farmId, loadFarmMeta, loadHydraulics, loadTerrain, loadSatellite, loadTwin]) // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    if (!farmId) return
    void api.gisFloraWaterBalance(farmId, floraDate || undefined)
      .then(setFloraSummary)
      .catch((e) => setError(e instanceof Error ? e.message : String(e)))
  }, [farmId, floraDate])

  // Load history when a feature is selected
  useEffect(() => {
    if (!farmId || !selected) {
      setHistory([])
      setPreviewVersionId(null)
      return
    }
    let cancelled = false
    setLoadingHistory(true)
    api.gisFeatureHistory(farmId, selected.subjectType, selected.subjectId)
      .then((h) => {
        if (!cancelled) setHistory(h)
      })
      .catch((e) => {
        if (!cancelled) setError(e instanceof Error ? e.message : String(e))
      })
      .finally(() => {
        if (!cancelled) setLoadingHistory(false)
      })
    return () => { cancelled = true }
  }, [farmId, selected])

  const fitToFarm = useCallback((bbox: number[] | null | undefined) => {
    const map = mapRef.current
    if (!map) return
    if (bbox && bbox.length === 4) {
      // keep the farm clear of the floating toolbar and layers panel on wide screens
      const wide = (containerRef.current?.clientWidth ?? 0) > 960
      const padding = wide ? { top: 96, bottom: 64, left: 300, right: 64 } : 48
      map.fitBounds([[bbox[0], bbox[1]], [bbox[2], bbox[3]]], { padding, maxZoom: 18, duration: 500 })
    } else {
      map.flyTo({ center: DEFAULT_CENTER, zoom: 6 })
    }
  }, [])

  // Mount MapLibre GL JS dynamically (keeps Vitest node env safe)
  useEffect(() => {
    if (!containerRef.current) return
    let disposed = false
    let mapInstance: MapLibreMap | null = null

    void import('maplibre-gl').then((ml) => {
      if (disposed || !containerRef.current) return
      const map = new ml.Map({
        container: containerRef.current,
        style: buildMapStyle(DEFAULT_BASEMAP),
        center: DEFAULT_CENTER,
        zoom: 6,
        transformRequest: (url) => {
          if (url.startsWith(API_BASE) && tokenRef.current) {
            return { url, headers: { Authorization: `Bearer ${tokenRef.current}` } }
          }
          return { url }
        },
      })
      map.addControl(new ml.NavigationControl({ showCompass: true }), 'bottom-right')
      map.addControl(new ml.ScaleControl({ unit: 'metric' }), 'bottom-right')

      map.on('load', () => {
        if (disposed) return
        setMapReady(true)
        setStyleSeq((s) => s + 1)
      })
      map.on('mousemove', (ev: MapMouseEvent) => {
        setHud({ lat: ev.lngLat.lat, lon: ev.lngLat.lng, zoom: map.getZoom() })
      })
      map.on('click', (ev: MapMouseEvent) => {
        const currentMode = modeRef.current
        if (currentMode === 'measure-distance' || currentMode === 'measure-area' || currentMode === 'draw') {
          const pt: [number, number] = [ev.lngLat.lng, ev.lngLat.lat]
          setMeasureResult(null)
          setToolNotice('')
          setVertices((prev) => (currentMode === 'draw' && drawGeomTypeRef.current === 'Point' ? [pt] : [...prev, pt]))
          return
        }
        const queryIds: string[] = []
        for (const l of layersRef.current) {
          const ids = mapLayerIds(l.code)
          if (map.getLayer(ids.circleId)) queryIds.push(ids.circleId)
          if (map.getLayer(ids.lineId)) queryIds.push(ids.lineId)
          if (map.getLayer(ids.fillId)) queryIds.push(ids.fillId)
        }
        if (queryIds.length === 0) return
        const hits = map.queryRenderedFeatures(ev.point, { layers: queryIds })
        if (hits.length === 0) return
        // Prefer assets/zones over blocks/farms when stacked
        const rank: Record<string, number> = { spatial_asset: 1, zone: 2, hierarchy_node: 3, block: 4, farm: 5 }
        const sorted = [...hits].sort((a, b) => {
          const ra = rank[String(a.properties?.subject_type ?? '')] ?? 9
          const rb = rank[String(b.properties?.subject_type ?? '')] ?? 9
          return ra - rb
        })
        const props = sorted[0].properties ?? {}
        const subjectType = String(props.subject_type ?? '')
        const subjectId = String(props.id ?? '')
        if (!subjectType || !subjectId) return
        setSelected({
          subjectType,
          subjectId,
          code: props.code ? String(props.code) : null,
          name: props.name ? String(props.name) : null,
          category: props.category ? String(props.category) : null,
        })
      })

      mapInstance = map
      mapRef.current = map
    }).catch((e) => {
      if (!disposed) setError(t(locale, 'gis.mapInitError', { msg: e instanceof Error ? e.message : String(e) }))
    })

    return () => {
      disposed = true
      mapRef.current = null
      setMapReady(false)
      mapInstance?.remove()
    }
  }, []) // eslint-disable-line react-hooks/exhaustive-deps

  // Basemap switcher
  const handleBasemapChange = useCallback((next: BasemapId) => {
    setBasemap(next)
    const map = mapRef.current
    if (!map) return
    map.setStyle(buildMapStyle(next))
    map.once('style.load', () => setStyleSeq((s) => s + 1))
  }, [])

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

    // Ensure highlight & draft overlay sources always sit on top
    if (!map.getSource(CHOROPLETH_SRC)) {
      map.addSource(CHOROPLETH_SRC, { type: 'geojson', data: { type: 'FeatureCollection', features: [] } })
    }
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

    if (!map.getSource(TERRAIN_SRC)) {
      map.addSource(TERRAIN_SRC, { type: 'geojson', data: { type: 'FeatureCollection', features: [] } })
    }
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

    if (!map.getSource(SATELLITE_SRC)) {
      map.addSource(SATELLITE_SRC, { type: 'geojson', data: { type: 'FeatureCollection', features: [] } })
    }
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

    if (!map.getSource(TWIN_SRC)) {
      map.addSource(TWIN_SRC, { type: 'geojson', data: { type: 'FeatureCollection', features: [] } })
    }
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

    if (!map.getSource(ALERT_SRC)) {
      map.addSource(ALERT_SRC, { type: 'geojson', data: { type: 'FeatureCollection', features: [] } })
    }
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

    if (!map.getSource(TRACE_SRC)) {
      map.addSource(TRACE_SRC, { type: 'geojson', data: { type: 'FeatureCollection', features: [] } })
    }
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

    if (!map.getSource(HIGHLIGHT_SRC)) {
      map.addSource(HIGHLIGHT_SRC, { type: 'geojson', data: { type: 'FeatureCollection', features: [] } })
    }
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

    if (!map.getSource(DRAFT_SRC)) {
      map.addSource(DRAFT_SRC, { type: 'geojson', data: { type: 'FeatureCollection', features: [] } })
    }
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
  }, [farmId, layers, mapReady, styleSeq, tileRev]) // eslint-disable-line react-hooks/exhaustive-deps

  // Update layer visibility, opacity, and asset category filter without rebuilding sources
  useEffect(() => {
    const map = mapRef.current
    if (!map || !mapReady) return
    // no isStyleLoaded() gate: a toggle must not be dropped while tiles load; getLayer guards each call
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
          map.setFilter(ids.fillId, filter ? (['all', ['==', ['geometry-type'], 'Polygon'], filter] as never) : (['==', ['geometry-type'], 'Polygon'] as never))
        }
        if (map.getLayer(ids.lineId)) {
          map.setFilter(ids.lineId, filter ? (filter as never) : null)
        }
        if (map.getLayer(ids.circleId)) {
          map.setFilter(ids.circleId, filter ? (['all', ['==', ['geometry-type'], 'Point'], filter] as never) : (['==', ['geometry-type'], 'Point'] as never))
        }
      }
    }
  }, [layers, visibility, opacity, assetCategory, mapReady, styleSeq])

  // Auto-fit once per loaded farm summary
  useEffect(() => {
    if (!mapReady || !summary || summary.farmId !== farmId) return
    if (fittedFarmRef.current === farmId) return
    fittedFarmRef.current = farmId
    fitToFarm(summary.bbox)
  }, [mapReady, summary, farmId, fitToFarm])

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

  const selectedZoneSummary = useMemo(() => {
    if (!selected || selected.subjectType !== 'zone') return null
    return zones.find((z) => z.id === selected.subjectId) ?? null
  }, [selected, zones])

  const refreshData = useCallback(() => {
    setTileRev((r) => r + 1)
    if (farmId) {
      void loadFarmMeta(farmId)
      void loadHydraulics(farmId, floraDate)
      void loadTerrain(farmId)
    }
    if (farmId && selected) {
      void api.gisFeatureHistory(farmId, selected.subjectType, selected.subjectId).then(setHistory).catch(() => {})
    }
  }, [farmId, loadFarmMeta, loadHydraulics, loadTerrain, floraDate, selected])

  const handleFocusTerrainZone = (z: ZoneTerrainStat) => {
    setSelected({ subjectType: 'zone', subjectId: z.zoneId, code: z.code, name: z.name })
    if (z.centroidLon !== null && z.centroidLat !== null && mapRef.current) {
      mapRef.current.flyTo({ center: [z.centroidLon, z.centroidLat], zoom: 17 })
    }
  }

  const handleFocusSatelliteZone = (z: VegetationIndexResult) => {
    setSelected({ subjectType: 'zone', subjectId: z.zoneId, code: z.code, name: z.name })
    if (z.centroidLon !== null && z.centroidLat !== null && mapRef.current) {
      mapRef.current.flyTo({ center: [z.centroidLon, z.centroidLat], zoom: 17 })
    }
  }

  const handleCompareSatellite = (dateA: string, dateB: string) => {
    if (!farmId) return
    void api.gisSatelliteCompare(farmId, dateA, dateB)
      .then(setSatComparison)
      .catch((e) => setError(e instanceof Error ? e.message : String(e)))
  }

  const handleFocusTwinZone = (z: DigitalTwinZone) => {
    setSelected({ subjectType: 'zone', subjectId: z.zoneId, code: z.code, name: z.name })
    if (z.centroidLon !== null && z.centroidLat !== null && mapRef.current) {
      mapRef.current.flyTo({ center: [z.centroidLon, z.centroidLat], zoom: 17 })
    }
  }

  const handleLoadTwinBenchmark = (asOf: string) => {
    if (!farmId) return
    const requestedFarm = farmId
    const requestId = ++benchmarkRequestRef.current
    void api.gisDigitalTwinBenchmark(requestedFarm, asOf || undefined)
      .then((b) => {
        // drop out-of-order responses (a newer date/farm was requested) and responses for a farm the user has left
        if (requestId !== benchmarkRequestRef.current) return
        if (b.referenceFarmId === benchmarkFarmRef.current) setTwinBenchmark(b)
      })
      .catch((e) => setError(e instanceof Error ? e.message : String(e)))
  }

  const handleCompareTwin = (dateA: string, dateB: string) => {
    if (!farmId) return
    void api.gisDigitalTwinCompare(farmId, dateA, dateB)
      .then(setTwinComparison)
      .catch((e) => setError(e instanceof Error ? e.message : String(e)))
  }

  const handleTraceNode = async (nodeId: string) => {
    if (!farmId) return
    try {
      setActiveTrace(await api.gisHydraulicTrace(farmId, nodeId, traceDirection))
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    }
  }

  const handleFocusFloraZone = (z: FloraZoneSpatial) => {
    setSelected({ subjectType: 'zone', subjectId: z.zoneId, code: z.code, name: z.name })
    if (z.centroidLon !== null && z.centroidLat !== null && mapRef.current) {
      mapRef.current.flyTo({ center: [z.centroidLon, z.centroidLat], zoom: 17 })
    }
  }

  const handleModeChange = (next: MapToolMode) => {
    setMode(next)
    setVertices([])
    setMeasureResult(null)
    setToolErr('')
    setToolNotice('')
    if (next !== 'draw') setDrawTarget('new_asset')
  }

  const handleRunMeasure = async () => {
    const gt: DrawGeomType = mode === 'measure-distance' ? 'LineString' : 'Polygon'
    const geom = buildDraftGeometry(gt, vertices)
    if (!geom || !farmId) {
      setToolErr(t(locale, 'gis.tool.needVertices'))
      return
    }
    setMeasuring(true)
    setToolErr('')
    try {
      setMeasureResult(await api.gisMeasure(farmId, { geometry: geom, sourceSrid: 4326 }))
    } catch (e) {
      setToolErr(e instanceof Error ? e.message : String(e))
    } finally {
      setMeasuring(false)
    }
  }

  const handleSaveDraw = async () => {
    const geom = buildDraftGeometry(drawGeomType, vertices)
    if (!geom || !farmId) {
      setToolErr(t(locale, 'gis.tool.needVertices'))
      return
    }
    setSaving(true)
    setToolErr('')
    setToolNotice('')
    try {
      if (drawTarget === 'edit_selected' && selected) {
        await api.gisAddFeatureVersion(farmId, selected.subjectType, selected.subjectId, {
          geometry: geom,
          sourceSrid: 4326,
          sourceType: 'manual_draw',
          changeReason: changeReason.trim() || undefined,
        })
        setToolNotice(t(locale, 'gis.tool.savedVersion'))
      } else {
        if (!assetCode.trim() || !assetName.trim()) {
          setToolErr(t(locale, 'gis.tool.needCodeName'))
          setSaving(false)
          return
        }
        await api.gisCreateAsset(farmId, {
          assetCategory: assetCatInput,
          code: assetCode.trim(),
          name: assetName.trim(),
          geometry: geom,
          sourceSrid: 4326,
          sourceType: 'manual_draw',
        })
        setAssetCode('')
        setAssetName('')
        setToolNotice(t(locale, 'gis.tool.savedAsset'))
      }
      setVertices([])
      setChangeReason('')
      refreshData()
    } catch (e) {
      setToolErr(e instanceof Error ? e.message : String(e))
    } finally {
      setSaving(false)
    }
  }

  const handleSyncZoneArea = async (zoneId: string) => {
    if (!farmId) return
    setSyncingArea(true)
    try {
      await api.gisSyncZoneArea(farmId, zoneId)
      refreshData()
      onZoneAreaSynced()
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setSyncingArea(false)
    }
  }

  const handleSearch = async () => {
    if (!farmId || !searchQuery.trim()) return
    setSearching(true)
    setHasSearched(true)
    try {
      const coord = parseCoordSearch(searchQuery)
      const res = coord
        ? await api.gisSearch(farmId, { lat: coord.lat, lon: coord.lon })
        : await api.gisSearch(farmId, { q: searchQuery.trim() })
      setSearchResults(res)
      if (coord && mapRef.current) {
        mapRef.current.flyTo({ center: [coord.lon, coord.lat], zoom: Math.max(mapRef.current.getZoom(), 16) })
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setSearching(false)
    }
  }

  const handleSelectSearch = (r: SpatialSearchResult) => {
    setSelected({
      subjectType: r.subjectType,
      subjectId: r.subjectId,
      code: r.code,
      name: r.name,
      category: r.category,
    })
    setHasSearched(false)
    if (r.centroidLon !== null && r.centroidLat !== null && mapRef.current) {
      mapRef.current.flyTo({ center: [r.centroidLon, r.centroidLat], zoom: 17 })
    }
  }

  const handleExport = async (format: 'geojson' | 'csv' | 'gpkg' | 'kml') => {
    if (!farmId || !format) return
    setExporting(true)
    setError('')
    try {
      const { blob, fileName } = await api.gisExport(farmId, format)
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = fileName ?? `farm-${farmId}.${format}`
      document.body.appendChild(a)
      a.click()
      a.remove()
      URL.revokeObjectURL(url)
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setExporting(false)
    }
  }

  if (farms.length === 0) {
    return <section className="page"><EmptyState icon={MapIcon}>{t(locale, 'gis.noFarms')}</EmptyState></section>
  }

  const drawerOpen = mode !== 'inspect' || Boolean(selected) || showHydraulics || showTerrain || showSatellite || showTwin

  const tool = (active: boolean, icon: LucideIcon, key: string, onClick: () => void, pressed = true) => {
    const Icon = icon
    return (
      <button type="button" className={`map-tool${active ? ' on' : ''}`} aria-pressed={pressed ? active : undefined} onClick={onClick}>
        <Icon size={15} aria-hidden />
        <span>{t(locale, key)}</span>
      </button>
    )
  }

  return (
    <div className={`map-shell${drawerOpen ? ' has-drawer' : ''}`}>
      <div className="map-canvas-wrap">
        <div ref={containerRef} className={`map-canvas${mode !== 'inspect' ? ' crosshair' : ''}`} />
        <div className="map-hud">
          {hud ? (
            <>
              <span>{t(locale, 'gis.hud.coords', { lat: hud.lat.toFixed(5), lon: hud.lon.toFixed(5) })}</span>
              <span>·</span>
              <span>{t(locale, 'gis.hud.zoom', { z: fmtFixed(hud.zoom, locale, 1) })}</span>
            </>
          ) : (
            <span>{t(locale, 'gis.hud.hint')}</span>
          )}
          {summary && (
            <>
              <span>·</span>
              <span>{summary.utmSrid ? t(locale, 'gis.utmBadge', { srid: summary.utmSrid }) : t(locale, 'gis.utmUnset')}</span>
            </>
          )}
        </div>
      </div>

      {trackerLayer.selected && (
        <TrackerCard tracker={trackerLayer.selected} locale={locale} onClose={trackerLayer.clear} />
      )}

      <div className="map-overlay">
        <div className="map-toolbar" role="toolbar" aria-label={t(locale, 'gis.toolbar.label')}>
          {farms.length > 1 && (
            <label className="map-farm-select">
              <span className="muted">{t(locale, 'gis.farm')}</span>
              <select value={farmId} onChange={(e) => setFarmId(e.target.value)}>
                {farms.map((f) => (
                  <option key={f.id} value={f.id}>{f.code} — {f.name}</option>
                ))}
              </select>
            </label>
          )}

          <div className="map-toolbar-group">
            {tool(mode === 'inspect', MousePointer2, 'gis.mode.inspect', () => handleModeChange('inspect'))}
            {tool(mode === 'measure-distance', Ruler, 'gis.mode.measureDistance', () => handleModeChange('measure-distance'))}
            {tool(mode === 'measure-area', Square, 'gis.mode.measureArea', () => handleModeChange('measure-area'))}
            {canManage && tool(mode === 'draw', PenLine, 'gis.mode.draw', () => handleModeChange('draw'))}
          </div>

          <div className="map-toolbar-group">
            {canManage && tool(false, Upload, 'gis.import', () => setImportOpen(true), false)}
            {canExport && (
              <label className="map-export">
                <Download size={15} aria-hidden />
                <select
                  className="map-export-select"
                  disabled={exporting}
                  defaultValue=""
                  aria-label={t(locale, 'gis.export')}
                  onChange={(e) => {
                    const v = e.target.value as 'geojson' | 'csv' | 'gpkg' | 'kml' | ''
                    if (v) void handleExport(v)
                    e.target.value = ''
                  }}
                >
                  <option value="">{exporting ? t(locale, 'gis.exporting') : t(locale, 'gis.export')}</option>
                  <option value="geojson">{t(locale, 'gis.export.geojson')}</option>
                  <option value="csv">{t(locale, 'gis.export.csv')}</option>
                  <option value="gpkg">{t(locale, 'gis.export.gpkg')}</option>
                  <option value="kml">{t(locale, 'gis.export.kml')}</option>
                </select>
              </label>
            )}
            {tool(false, Maximize, 'gis.fitFarm', () => fitToFarm(summary?.bbox), false)}
          </div>

          {trackerLayer.trackers.length > 0 && (
            <label className="map-trackers-toggle">
              <input type="checkbox" checked={trackerLayer.visible} onChange={(e) => trackerLayer.setVisible(e.target.checked)} />
              {t(locale, 'map.trackers.toggle')}
            </label>
          )}

          <div className="map-toolbar-group">
            {tool(showLayers, Layers, 'gis.toggleLayers', () => setShowLayers((v) => !v))}
            {tool(showHydraulics, Droplets, 'gis.hydraulics.toggle', () => setShowHydraulics((v) => !v))}
            {tool(showTerrain, Mountain, 'gis.terrain.toggle', () => setShowTerrain((v) => !v))}
            {tool(showSatellite, Satellite, 'gis.sat.toggle', () => setShowSatellite((v) => !v))}
            {tool(showTwin, Boxes, 'gis.twin.toggle', () => setShowTwin((v) => !v))}
          </div>

          <MapSearchBar
            locale={locale}
            query={searchQuery}
            results={searchResults}
            searching={searching}
            hasSearched={hasSearched}
            onQueryChange={setSearchQuery}
            onSubmit={() => void handleSearch()}
            onSelect={handleSelectSearch}
            onClear={() => {
              setSearchQuery('')
              setSearchResults([])
              setHasSearched(false)
            }}
          />
        </div>

        {error && <div className="error map-message" role="alert">{error}</div>}
        {summary && !summary.bbox && (
          <div className="warn map-message">{t(locale, 'gis.emptyBbox')}</div>
        )}

        <div className="map-panels">
          {showLayers && (
            <MapLayerPanel
              locale={locale}
              layers={layers}
              visibility={visibility}
              opacity={opacity}
              basemap={basemap}
              featureCounts={summary?.featureCounts ?? {}}
              assetCategory={assetCategory}
              onToggleLayer={(code) => setVisibility((prev) => ({ ...prev, [code]: !(prev[code] ?? true) }))}
              onOpacityChange={(code, val) => setOpacity((prev) => ({ ...prev, [code]: val }))}
              onBasemapChange={handleBasemapChange}
              onAssetCategoryChange={setAssetCategory}
            />
          )}

          {drawerOpen && (
          <aside className="map-drawer">
            {showTwin && (
              <DigitalTwinPanel
                locale={locale}
                state={twinState}
                timeline={twinTimeline}
                comparison={twinComparison}
                benchmark={twinBenchmark}
                onLoadBenchmark={handleLoadTwinBenchmark}
                asOfDate={twinAsOf}
                overlayActive={twinOverlay}
                loading={loadingTwin}
                onClose={() => setShowTwin(false)}
                onChangeAsOf={(d) => {
                  setTwinAsOf(d)
                  void loadTwin(farmId, d)
                }}
                onToggleOverlay={(active) => {
                  setTwinOverlay(active)
                  if (active) {
                    setChoroplethMetric('none')
                    setTerrainMetric('none')
                    setSatMetric('none')
                  }
                }}
                onCompare={handleCompareTwin}
                onFocusZone={handleFocusTwinZone}
                onOpenFlora={onOpenZoneFlora}
              />
            )}
            {showSatellite && (
              <SatelliteIntelligencePanel
                locale={locale}
                farmId={farmId}
                canManage={canManage}
                summary={satSummary}
                observations={satObs}
                runs={satRuns}
                comparison={satComparison}
                metric={satMetric}
                selectedDate={satDate}
                loading={loadingSat}
                onClose={() => setShowSatellite(false)}
                onChangeMetric={(m) => {
                  setSatMetric(m)
                  if (m !== 'none') {
                    setChoroplethMetric('none')
                    setTerrainMetric('none')
                    setTwinOverlay(false)
                  }
                }}
                onChangeDate={(d) => {
                  setSatDate(d)
                  void loadSatellite(farmId, d)
                }}
                onCompare={handleCompareSatellite}
                onFocusZone={handleFocusSatelliteZone}
                onMutated={() => void loadSatellite(farmId, satDate)}
              />
            )}
            {showTerrain && (
              <TerrainIntelligencePanel
                locale={locale}
                farmId={farmId}
                canManage={canManage}
                summary={terrainSummary}
                datasets={terrainDatasets}
                runs={terrainRuns}
                metric={terrainMetric}
                loading={loadingTerrain}
                onClose={() => setShowTerrain(false)}
                onChangeMetric={(m) => {
                  setTerrainMetric(m)
                  if (m !== 'none') {
                    setChoroplethMetric('none')
                    setSatMetric('none')
                    setTwinOverlay(false)
                  }
                }}
                onFocusZone={handleFocusTerrainZone}
                onMutated={() => void loadTerrain(farmId)}
              />
            )}
            {showHydraulics && (
              <IrrigationNetworkPanel
                locale={locale}
                farmId={farmId}
                canManage={canManage}
                network={hydNetwork}
                flora={floraSummary}
                trace={activeTrace}
                traceDirection={traceDirection}
                choroplethMetric={choroplethMetric}
                floraDate={floraDate}
                loading={loadingHyd}
                onClose={() => setShowHydraulics(false)}
                onChangeDirection={setTraceDirection}
                onTraceNode={(id) => void handleTraceNode(id)}
                onClearTrace={() => setActiveTrace(null)}
                onChangeChoropleth={(m) => {
                  setChoroplethMetric(m)
                  if (m !== 'none') {
                    setTerrainMetric('none')
                    setSatMetric('none')
                    setTwinOverlay(false)
                  }
                }}
                onChangeFloraDate={setFloraDate}
                onFocusZone={handleFocusFloraZone}
                onOpenFlora={onOpenZoneFlora}
                onMutated={refreshData}
              />
            )}

            {mode !== 'inspect' && (
              <MeasureDrawToolbar
                locale={locale}
                mode={mode}
                vertices={vertices}
                canManage={canManage}
                measuring={measuring}
                measureResult={measureResult}
                drawGeomType={drawGeomType}
                drawTarget={drawTarget}
                editTargetLabel={selected ? (selected.code ?? selected.subjectId.slice(0, 8)) : null}
                assetCode={assetCode}
                assetName={assetName}
                assetCategory={assetCatInput}
                changeReason={changeReason}
                saving={saving}
                error={toolErr}
                notice={toolNotice}
                onUndo={() => {
                  setMeasureResult(null)
                  setVertices((prev) => prev.slice(0, -1))
                }}
                onClear={() => {
                  setMeasureResult(null)
                  setVertices([])
                }}
                onRunPostGisMeasure={() => void handleRunMeasure()}
                onChangeGeomType={(gt) => {
                  setDrawGeomType(gt)
                  setVertices([])
                }}
                onChangeDrawTarget={setDrawTarget}
                onAssetCodeChange={setAssetCode}
                onAssetNameChange={setAssetName}
                onAssetCategoryChange={setAssetCatInput}
                onChangeReasonChange={setChangeReason}
                onSave={() => void handleSaveDraw()}
                onCancel={() => handleModeChange('inspect')}
              />
            )}

            {selected && (
              <FeatureInspector
                locale={locale}
                selected={selected}
                history={history}
                loading={loadingHistory}
                zoneSummary={selectedZoneSummary}
                canManage={canManage}
                syncingArea={syncingArea}
                previewVersionId={previewVersionId}
                onClose={() => setSelected(null)}
                onOpenFlora={onOpenZoneFlora}
                onSyncZoneArea={(zId) => void handleSyncZoneArea(zId)}
                onEditGeometry={(gtHint) => {
                  const mapped: DrawGeomType =
                    gtHint.includes('Point') ? 'Point' : gtHint.includes('Line') ? 'LineString' : 'Polygon'
                  setDrawGeomType(mapped)
                  setDrawTarget('edit_selected')
                  setVertices([])
                  setToolErr('')
                  setToolNotice('')
                  setMode('draw')
                }}
                onPreviewVersion={(v) => setPreviewVersionId(v ? v.id : null)}
              />
            )}
          </aside>
          )}
        </div>
      </div>

      <ImportWizardModal
        locale={locale}
        farmId={farmId}
        canManage={canManage}
        open={importOpen}
        onClose={() => setImportOpen(false)}
        onCommittedOrReverted={refreshData}
      />
    </div>
  )
}
