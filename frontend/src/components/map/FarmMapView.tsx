import { fmtFixed } from '../../lib/locale'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import type { Map as MapLibreMap, MapMouseEvent } from 'maplibre-gl'
import 'maplibre-gl/dist/maplibre-gl.css'
import { Map as MapIcon } from 'lucide-react'
import { EmptyState } from '../ui'
import { API_BASE, api, getAccessToken } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { atLeast } from '../../lib/roles'
import type {
  Farm,
  Role,
  SpatialLayer,
  SpatialSearchResult,
  ZoneSummary,
} from '../../types/api'
import ImportWizardModal from './ImportWizardModal'
import MapDrawer from './MapDrawer'
import MapLayerPanel from './MapLayerPanel'
import MapToolbar from './MapToolbar'
import TrackerCard from './TrackerCard'
import type { WaterNetworkSelection } from './WaterNetworkPanel'
import {
  buildMapStyle,
  DEFAULT_BASEMAP,
  parseCoordSearch,
  type BasemapId,
  type DrawGeomType,
  type FloraChoroplethMetric,
  type MapToolMode,
  type SatelliteChoroplethMetric,
  type SelectedFeatureRef,
  type TerrainChoroplethMetric,
} from './mapGeometry'
import { DEFAULT_CENTER, mapLayerIds } from './mapLayers'
import { useFarmMapData } from './useFarmMapData'
import { useFarmMapOverlays } from './useFarmMapOverlays'
import { useMapDrawMeasure } from './useMapDrawMeasure'
import { useTrackerLayer } from './useTrackerLayer'

interface FarmMapViewProps {
  farms: Farm[]
  zones: ZoneSummary[]
  locale: Locale
  roleOf: (farmId: string) => Role | undefined
  onOpenZoneFlora: (zoneId: string) => void
  onZoneAreaSynced: () => void
  initialCenter?: [number, number] | null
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

  const [basemap, setBasemap] = useState<BasemapId>(DEFAULT_BASEMAP)
  const [assetCategory, setAssetCategory] = useState('')
  const [showLayers, setShowLayers] = useState(() => typeof window === 'undefined' || window.innerWidth > 960)
  const [selected, setSelected] = useState<SelectedFeatureRef | null>(null)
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

  const [showHydraulics, setShowHydraulics] = useState(false)
  const [showWaterNetwork, setShowWaterNetwork] = useState(false)
  const [wnSelected, setWnSelected] = useState<WaterNetworkSelection | null>(null)
  const [wnPendingCoord, setWnPendingCoord] = useState<[number, number] | null>(null)
  const [wnDraftCoords, setWnDraftCoords] = useState<[number, number][]>([])
  const [wnMovingNodeId, setWnMovingNodeId] = useState<string | null>(null)
  const [choroplethMetric, setChoroplethMetric] = useState<FloraChoroplethMetric>('none')
  const [showTerrain, setShowTerrain] = useState(false)
  const [terrainMetric, setTerrainMetric] = useState<TerrainChoroplethMetric>('none')
  const [showSatellite, setShowSatellite] = useState(false)
  const [satMetric, setSatMetric] = useState<SatelliteChoroplethMetric>('none')
  const [showTwin, setShowTwin] = useState(false)
  const [twinOverlay, setTwinOverlay] = useState(false)

  const containerRef = useRef<HTMLDivElement | null>(null)
  const mapRef = useRef<MapLibreMap | null>(null)
  const tokenRef = useRef<string | null>(null)
  const fittedFarmRef = useRef<string | null>(null)

  const refreshCallbackRef = useRef<() => void>(() => {})
  const draw = useMapDrawMeasure({
    farmId,
    locale,
    selected,
    onSaved: () => refreshCallbackRef.current(),
  })

  const data = useFarmMapData({
    farmId,
    selected,
    setError,
    onFarmReset: () => {
      setSelected(null)
      setWnSelected(null)
      setWnPendingCoord(null)
      setWnDraftCoords([])
      setWnMovingNodeId(null)
      draw.resetOnFarmChange()
      setSearchResults([])
      setHasSearched(false)
      fittedFarmRef.current = null
    },
  })
  refreshCallbackRef.current = data.refreshData

  const wnMovingNodeIdRef = useRef<string | null>(null)
  const wnNodesRef = useRef(data.waterNetwork?.nodes ?? [])
  const showWaterNetRef = useRef(showWaterNetwork)
  const farmIdRef = useRef(farmId)
  wnMovingNodeIdRef.current = wnMovingNodeId
  wnNodesRef.current = data.waterNetwork?.nodes ?? []
  showWaterNetRef.current = showWaterNetwork
  farmIdRef.current = farmId

  const modeRef = useRef<MapToolMode>(draw.mode)
  const drawGeomTypeRef = useRef<DrawGeomType>(draw.drawGeomType)
  const layersRef = useRef<SpatialLayer[]>(data.layers)
  modeRef.current = draw.mode
  drawGeomTypeRef.current = draw.drawGeomType
  layersRef.current = data.layers

  const trackerLayer = useTrackerLayer(mapReady ? mapRef.current : null, farmId, styleSeq, draw.mode === 'inspect')

  useEffect(() => {
    const map = mapRef.current
    if (map && mapReady && initialCenter) map.flyTo({ center: initialCenter, zoom: 17 })
  }, [initialCenter, mapReady])

  // Keep Supabase JWT cached in ref for synchronous MapLibre transformRequest
  useEffect(() => {
    void getAccessToken().then((tok) => { tokenRef.current = tok })
    const timer = setInterval(() => {
      void getAccessToken().then((tok) => { tokenRef.current = tok })
    }, 30_000)
    return () => clearInterval(timer)
  }, [])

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
        if (currentMode === 'wn-place-source' || currentMode === 'wn-place-node') {
          setWnPendingCoord([ev.lngLat.lng, ev.lngLat.lat])
          return
        }
        if (currentMode === 'wn-draw-edge') {
          setWnDraftCoords((prev) => [...prev, [ev.lngLat.lng, ev.lngLat.lat]])
          return
        }
        if (currentMode === 'wn-move-node' && wnMovingNodeIdRef.current) {
          const targetNode = wnNodesRef.current.find((n) => n.id === wnMovingNodeIdRef.current)
          if (targetNode && farmIdRef.current) {
            const newPt: [number, number] = [ev.lngLat.lng, ev.lngLat.lat]
            const key = typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
              ? `wn-move-${crypto.randomUUID()}` : `wn-move-${Date.now()}`
            void api.updateWaterNetworkNode(farmIdRef.current, targetNode.id, {
              nodeKind: targetNode.nodeKind,
              code: targetNode.code,
              name: targetNode.name,
              elevationM: targetNode.elevationM,
              ratedFlowLMin: targetNode.ratedFlowLMin,
              status: targetNode.status,
              geometry: { type: 'Point', coordinates: newPt },
              changeReason: 'Repositioned on map',
            }, key).then(() => {
              setWnMovingNodeId(null)
              draw.handleModeChange('inspect')
              refreshCallbackRef.current()
            }).catch((e) => setError(e instanceof Error ? e.message : String(e)))
          }
          return
        }
        if (currentMode === 'measure-distance' || currentMode === 'measure-area' || currentMode === 'draw') {
          const pt: [number, number] = [ev.lngLat.lng, ev.lngLat.lat]
          draw.setMeasureResult(null)
          draw.setVertices((prev) => (currentMode === 'draw' && drawGeomTypeRef.current === 'Point' ? [pt] : [...prev, pt]))
          return
        }
        if (showWaterNetRef.current) {
          const wnLayers = ['bumi-wn-node-circle', 'bumi-wn-edge-line'].filter((id) => Boolean(map.getLayer(id)))
          if (wnLayers.length > 0) {
            const wnHits = map.queryRenderedFeatures(ev.point, { layers: wnLayers })
            if (wnHits.length > 0) {
              const p = wnHits[0].properties ?? {}
              const kind = String(p.wnKind ?? '')
              const id = String(p.id ?? '')
              if ((kind === 'node' || kind === 'edge') && id) {
                setWnSelected({ kind, id })
                return
              }
            }
          }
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
      requestAnimationFrame(() => { if (!disposed) map.resize() })
    }).catch((e) => {
      if (!disposed) setError(t(locale, 'gis.mapInitError', { msg: e instanceof Error ? e.message : String(e) }))
    })

    const el = containerRef.current
    const ro = typeof ResizeObserver !== 'undefined'
      ? new ResizeObserver(() => { mapRef.current?.resize() })
      : null
    if (ro && el) ro.observe(el)

    return () => {
      disposed = true
      ro?.disconnect()
      mapRef.current = null
      setMapReady(false)
      mapInstance?.remove()
    }
  }, []) // eslint-disable-line react-hooks/exhaustive-deps

  const handleBasemapChange = useCallback((next: BasemapId) => {
    setBasemap(next)
    const map = mapRef.current
    if (!map) return
    map.setStyle(buildMapStyle(next))
    map.once('style.load', () => setStyleSeq((s) => s + 1))
  }, [])

  useFarmMapOverlays({
    mapRef,
    mapReady,
    farmId,
    styleSeq,
    setStyleSeq,
    tileRev: data.tileRev,
    layers: data.layers,
    visibility: data.visibility,
    opacity: data.opacity,
    assetCategory,
    history: data.history,
    previewVersionId: data.previewVersionId,
    mode: draw.mode,
    drawGeomType: draw.drawGeomType,
    vertices: draw.vertices,
    floraSummary: data.floraSummary,
    choroplethMetric,
    terrainSummary: data.terrainSummary,
    terrainMetric,
    satSummary: data.satSummary,
    satComparison: data.satComparison,
    satMetric,
    twinState: data.twinState,
    twinOverlay,
    hydNetwork: data.hydNetwork,
    showHydraulics,
    activeTrace: data.activeTrace,
    waterNetwork: data.waterNetwork,
    showWaterNetwork,
    wnSelectedNodeId: wnSelected?.kind === 'node' ? wnSelected.id : null,
    wnSelectedEdgeId: wnSelected?.kind === 'edge' ? wnSelected.id : null,
    wnDraftCoords: draw.mode === 'wn-place-source' || draw.mode === 'wn-place-node'
      ? (wnPendingCoord ? [wnPendingCoord] : [])
      : wnDraftCoords,
    wnDraftAsLine: draw.mode === 'wn-draw-edge',
  })

  // Auto-fit once per loaded farm summary
  useEffect(() => {
    if (!mapReady || !data.summary || data.summary.farmId !== farmId) return
    if (fittedFarmRef.current === farmId) return
    fittedFarmRef.current = farmId
    fitToFarm(data.summary.bbox)
  }, [mapReady, data.summary, farmId, fitToFarm])

  const selectedZoneSummary = useMemo(() => {
    if (!selected || selected.subjectType !== 'zone') return null
    return zones.find((z) => z.id === selected.subjectId) ?? null
  }, [selected, zones])

  const focusZone = (z: { zoneId: string; code: string | null; name: string | null; centroidLon: number | null; centroidLat: number | null }) => {
    setSelected({ subjectType: 'zone', subjectId: z.zoneId, code: z.code, name: z.name })
    if (z.centroidLon !== null && z.centroidLat !== null && mapRef.current) {
      mapRef.current.flyTo({ center: [z.centroidLon, z.centroidLat], zoom: 17 })
    }
  }

  const handleSyncZoneArea = async (zoneId: string) => {
    if (!farmId) return
    setSyncingArea(true)
    try {
      await api.gisSyncZoneArea(farmId, zoneId)
      data.refreshData()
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

  const drawerOpen = draw.mode !== 'inspect' || Boolean(selected) || showHydraulics || showWaterNetwork || showTerrain || showSatellite || showTwin

  return (
    <div className={`map-shell${drawerOpen ? ' has-drawer' : ''}`}>
      <div className="map-canvas-wrap">
        <div ref={containerRef} className={`map-canvas${draw.mode !== 'inspect' ? ' crosshair' : ''}`} />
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
          {data.summary && (
            <>
              <span>·</span>
              <span>{data.summary.utmSrid ? t(locale, 'gis.utmBadge', { srid: data.summary.utmSrid }) : t(locale, 'gis.utmUnset')}</span>
            </>
          )}
        </div>
      </div>

      {trackerLayer.selected && (
        <TrackerCard tracker={trackerLayer.selected} locale={locale} onClose={trackerLayer.clear} />
      )}

      <div className="map-overlay">
        <MapToolbar
          locale={locale}
          farms={farms}
          farmId={farmId}
          onFarmChange={setFarmId}
          mode={draw.mode}
          onModeChange={draw.handleModeChange}
          canManage={canManage}
          canExport={canExport}
          exporting={exporting}
          onImport={() => setImportOpen(true)}
          onExport={(f) => void handleExport(f)}
          onFitFarm={() => fitToFarm(data.summary?.bbox)}
          hasTrackers={trackerLayer.trackers.length > 0}
          trackersVisible={trackerLayer.visible}
          onToggleTrackers={trackerLayer.setVisible}
          showLayers={showLayers}
          onToggleLayers={() => setShowLayers((v) => !v)}
          showHydraulics={showHydraulics}
          onToggleHydraulics={() => setShowHydraulics((v) => !v)}
          showWaterNetwork={showWaterNetwork}
          onToggleWaterNetwork={() => setShowWaterNetwork((v) => !v)}
          showTerrain={showTerrain}
          onToggleTerrain={() => setShowTerrain((v) => !v)}
          showSatellite={showSatellite}
          onToggleSatellite={() => setShowSatellite((v) => !v)}
          showTwin={showTwin}
          onToggleTwin={() => setShowTwin((v) => !v)}
          searchQuery={searchQuery}
          searchResults={searchResults}
          searching={searching}
          hasSearched={hasSearched}
          onSearchQueryChange={setSearchQuery}
          onSearchSubmit={() => void handleSearch()}
          onSelectSearch={handleSelectSearch}
          onClearSearch={() => {
            setSearchQuery('')
            setSearchResults([])
            setHasSearched(false)
          }}
        />

        {error && <div className="error map-message" role="alert">{error}</div>}
        {data.summary && !data.summary.bbox && (
          <div className="map-empty-overlay" role="status">
            <div className="map-empty-card">
              <MapIcon size={24} aria-hidden />
              <h4>{t(locale, 'gis.noGeometryTitle')}</h4>
              <p>{t(locale, 'gis.noGeometryBody')}</p>
            </div>
          </div>
        )}

        <div className="map-panels">
          {showLayers && (
            <MapLayerPanel
              locale={locale}
              layers={data.layers}
              visibility={data.visibility}
              opacity={data.opacity}
              basemap={basemap}
              featureCounts={data.summary?.featureCounts ?? {}}
              assetCategory={assetCategory}
              onToggleLayer={(code) => data.setVisibility((prev) => ({ ...prev, [code]: !(prev[code] ?? true) }))}
              onOpacityChange={(code, val) => data.setOpacity((prev) => ({ ...prev, [code]: val }))}
              onBasemapChange={handleBasemapChange}
              onAssetCategoryChange={setAssetCategory}
            />
          )}

          {drawerOpen && (
            <MapDrawer
              locale={locale}
              farmId={farmId}
              canManage={canManage}
              canEditWaterNet={canExport}
              mode={draw.mode}
              selected={selected}
              selectedZoneSummary={selectedZoneSummary}
              history={data.history}
              loadingHistory={data.loadingHistory}
              syncingArea={syncingArea}
              previewVersionId={data.previewVersionId}
              onCloseSelected={() => setSelected(null)}
              onOpenZoneFlora={onOpenZoneFlora}
              onSyncZoneArea={(zId) => void handleSyncZoneArea(zId)}
              onEditGeometry={draw.handleEditGeometry}
              onPreviewVersion={(v) => data.setPreviewVersionId(v ? v.id : null)}
              showTwin={showTwin}
              twinState={data.twinState}
              twinTimeline={data.twinTimeline}
              twinComparison={data.twinComparison}
              twinBenchmark={data.twinBenchmark}
              twinAsOf={data.twinAsOf}
              twinOverlay={twinOverlay}
              loadingTwin={data.loadingTwin}
              onCloseTwin={() => setShowTwin(false)}
              onChangeTwinAsOf={(d) => {
                data.setTwinAsOf(d)
                void data.loadTwin(farmId, d)
              }}
              onToggleTwinOverlay={(active) => {
                setTwinOverlay(active)
                if (active) {
                  setChoroplethMetric('none')
                  setTerrainMetric('none')
                  setSatMetric('none')
                }
              }}
              onLoadTwinBenchmark={data.handleLoadTwinBenchmark}
              onCompareTwin={data.handleCompareTwin}
              onFocusTwinZone={focusZone}
              showSatellite={showSatellite}
              satSummary={data.satSummary}
              satObs={data.satObs}
              satRuns={data.satRuns}
              satComparison={data.satComparison}
              satMetric={satMetric}
              satDate={data.satDate}
              loadingSat={data.loadingSat}
              onCloseSatellite={() => setShowSatellite(false)}
              onChangeSatMetric={(m) => {
                setSatMetric(m)
                if (m !== 'none') {
                  setChoroplethMetric('none')
                  setTerrainMetric('none')
                  setTwinOverlay(false)
                }
              }}
              onChangeSatDate={(d) => {
                data.setSatDate(d)
                void data.loadSatellite(farmId, d)
              }}
              onCompareSatellite={data.handleCompareSatellite}
              onFocusSatelliteZone={focusZone}
              onMutatedSatellite={() => void data.loadSatellite(farmId, data.satDate)}
              showTerrain={showTerrain}
              terrainSummary={data.terrainSummary}
              terrainDatasets={data.terrainDatasets}
              terrainRuns={data.terrainRuns}
              terrainRunId={data.terrainRunId}
              terrainMetric={terrainMetric}
              loadingTerrain={data.loadingTerrain}
              onCloseTerrain={() => setShowTerrain(false)}
              onChangeTerrainMetric={(m) => {
                setTerrainMetric(m)
                if (m !== 'none') {
                  setChoroplethMetric('none')
                  setSatMetric('none')
                  setTwinOverlay(false)
                }
              }}
              onChangeTerrainRun={(runId) => {
                data.setTerrainRunId(runId)
                void data.loadTerrain(farmId, runId)
              }}
              onFocusTerrainZone={focusZone}
              onMutatedTerrain={() => void data.loadTerrain(farmId, data.terrainRunId)}
              showHydraulics={showHydraulics}
              hydNetwork={data.hydNetwork}
              floraSummary={data.floraSummary}
              activeTrace={data.activeTrace}
              traceDirection={data.traceDirection}
              choroplethMetric={choroplethMetric}
              floraDate={data.floraDate}
              loadingHyd={data.loadingHyd}
              onCloseHydraulics={() => setShowHydraulics(false)}
              onChangeDirection={data.setTraceDirection}
              onTraceNode={(id) => void data.handleTraceNode(id)}
              onClearTrace={() => data.setActiveTrace(null)}
              onChangeChoropleth={(m) => {
                setChoroplethMetric(m)
                if (m !== 'none') {
                  setTerrainMetric('none')
                  setSatMetric('none')
                  setTwinOverlay(false)
                }
              }}
              onChangeFloraDate={data.setFloraDate}
              onFocusFloraZone={focusZone}
              onMutatedHydraulics={data.refreshData}
              showWaterNetwork={showWaterNetwork}
              waterNetwork={data.waterNetwork}
              zones={zones}
              loadingWaterNet={data.loadingWaterNet}
              wnSelected={wnSelected}
              wnPendingCoord={wnPendingCoord}
              wnDraftCoords={wnDraftCoords}
              wnMovingNodeId={wnMovingNodeId}
              onCloseWaterNetwork={() => {
                setShowWaterNetwork(false)
                setWnMovingNodeId(null)
                setWnPendingCoord(null)
                setWnDraftCoords([])
                if (draw.mode.startsWith('wn-')) draw.handleModeChange('inspect')
              }}
              onSelectWaterNet={setWnSelected}
              onWaterNetModeChange={(m) => {
                if (m !== 'wn-move-node') setWnMovingNodeId(null)
                draw.handleModeChange(m)
              }}
              onStartMoveWaterNode={(nodeId) => {
                setWnMovingNodeId(nodeId)
                draw.handleModeChange('wn-move-node')
              }}
              onClearWnPending={() => setWnPendingCoord(null)}
              onUndoWnVertex={() => setWnDraftCoords((prev) => prev.slice(0, -1))}
              onClearWnVertices={() => setWnDraftCoords([])}
              onFocusWaterCoord={(lon, lat) => {
                if (mapRef.current) mapRef.current.flyTo({ center: [lon, lat], zoom: Math.max(mapRef.current.getZoom(), 17) })
              }}
              onFocusWaterZone={(zId) => {
                const fz = data.floraSummary?.zones.find((z) => z.zoneId === zId)
                if (fz) focusZone(fz)
              }}
              onMutatedWaterNet={data.refreshData}
              vertices={draw.vertices}
              measuring={draw.measuring}
              measureResult={draw.measureResult}
              drawGeomType={draw.drawGeomType}
              drawTarget={draw.drawTarget}
              assetCode={draw.assetCode}
              assetName={draw.assetName}
              assetCatInput={draw.assetCatInput}
              changeReason={draw.changeReason}
              saving={draw.saving}
              toolErr={draw.toolErr}
              toolNotice={draw.toolNotice}
              onUndo={() => {
                draw.setMeasureResult(null)
                draw.setVertices((prev) => prev.slice(0, -1))
              }}
              onClearVertices={() => {
                draw.setMeasureResult(null)
                draw.setVertices([])
              }}
              onRunMeasure={() => void draw.handleRunMeasure()}
              onChangeGeomType={(gt) => {
                draw.setDrawGeomType(gt)
                draw.setVertices([])
              }}
              onChangeDrawTarget={draw.setDrawTarget}
              onAssetCodeChange={draw.setAssetCode}
              onAssetNameChange={draw.setAssetName}
              onAssetCategoryChange={draw.setAssetCatInput}
              onChangeReasonChange={draw.setChangeReason}
              onSaveDraw={() => void draw.handleSaveDraw()}
              onCancelDraw={() => draw.handleModeChange('inspect')}
            />
          )}
        </div>
      </div>

      <ImportWizardModal
        locale={locale}
        farmId={farmId}
        canManage={canManage}
        open={importOpen}
        onClose={() => setImportOpen(false)}
        onCommittedOrReverted={data.refreshData}
      />
    </div>
  )
}
