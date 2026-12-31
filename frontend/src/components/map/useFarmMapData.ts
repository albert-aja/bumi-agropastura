import { useCallback, useEffect, useRef, useState } from 'react'
import { api } from '../../api/client'
import { createLatest } from '../../lib/loads'
import type {
  DigitalTwinBenchmark,
  DigitalTwinComparison,
  DigitalTwinState,
  DigitalTwinTimeline,
  FarmSatelliteSummary,
  FarmTerrainSummary,
  FeatureVersion,
  FloraSpatialSummary,
  GisSummary,
  HydraulicNetwork,
  HydraulicTrace,
  SatelliteComparison,
  SatelliteObservation,
  SpatialLayer,
  SpatialProcessingRun,
  TerrainDataset,
  WaterNetwork,
} from '../../types/api'
import type { SelectedFeatureRef } from './mapGeometry'

interface UseFarmMapDataParams {
  farmId: string
  selected: SelectedFeatureRef | null
  setError: (msg: string) => void
  onFarmReset: () => void
}

export function useFarmMapData({ farmId, selected, setError, onFarmReset }: UseFarmMapDataParams) {
  const [summary, setSummary] = useState<GisSummary | null>(null)
  const [layers, setLayers] = useState<SpatialLayer[]>([])
  const [visibility, setVisibility] = useState<Record<string, boolean>>({})
  const [opacity, setOpacity] = useState<Record<string, number>>({})
  const [tileRev, setTileRev] = useState(0)

  const [history, setHistory] = useState<FeatureVersion[]>([])
  const [loadingHistory, setLoadingHistory] = useState(false)
  const [previewVersionId, setPreviewVersionId] = useState<string | null>(null)

  // Phase 3: Hydraulics & Flora spatial state
  const [hydNetwork, setHydNetwork] = useState<HydraulicNetwork | null>(null)
  const [floraSummary, setFloraSummary] = useState<FloraSpatialSummary | null>(null)
  const [loadingHyd, setLoadingHyd] = useState(false)
  const [floraDate, setFloraDate] = useState('')
  const [activeTrace, setActiveTrace] = useState<HydraulicTrace | null>(null)
  const [traceDirection, setTraceDirection] = useState<'both' | 'downstream' | 'upstream'>('both')

  // Unified Water-Network Model state (PR 2)
  const [waterNetwork, setWaterNetwork] = useState<WaterNetwork | null>(null)
  const [loadingWaterNet, setLoadingWaterNet] = useState(false)
  const wnLatestRef = useRef(createLatest())

  // Phase 4: Terrain Intelligence state
  const [terrainSummary, setTerrainSummary] = useState<FarmTerrainSummary | null>(null)
  const [terrainDatasets, setTerrainDatasets] = useState<TerrainDataset[]>([])
  const [terrainRuns, setTerrainRuns] = useState<SpatialProcessingRun[]>([])
  const [terrainRunId, setTerrainRunId] = useState('')
  const [loadingTerrain, setLoadingTerrain] = useState(false)

  // Phase 5: Satellite Intelligence state
  const [satSummary, setSatSummary] = useState<FarmSatelliteSummary | null>(null)
  const [satObs, setSatObs] = useState<SatelliteObservation[]>([])
  const [satRuns, setSatRuns] = useState<SpatialProcessingRun[]>([])
  const [satComparison, setSatComparison] = useState<SatelliteComparison | null>(null)
  const [satDate, setSatDate] = useState('')
  const [loadingSat, setLoadingSat] = useState(false)

  // Phase 6: Farm Digital Twin state
  const [twinState, setTwinState] = useState<DigitalTwinState | null>(null)
  const [twinTimeline, setTwinTimeline] = useState<DigitalTwinTimeline | null>(null)
  const [twinComparison, setTwinComparison] = useState<DigitalTwinComparison | null>(null)
  const [twinBenchmark, setTwinBenchmark] = useState<DigitalTwinBenchmark | null>(null)
  const [twinAsOf, setTwinAsOf] = useState('')
  const [loadingTwin, setLoadingTwin] = useState(false)

  const benchmarkFarmRef = useRef<string>('')
  benchmarkFarmRef.current = farmId
  const benchmarkRequestRef = useRef(0)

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
  }, [setError])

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
  }, [setError])

  const loadWaterNetwork = useCallback(async (targetFarmId: string) => {
    if (!targetFarmId) return
    const isLatest = wnLatestRef.current.next()
    setLoadingWaterNet(true)
    try {
      const wn = await api.waterNetwork(targetFarmId)
      if (!isLatest()) return
      setWaterNetwork(wn)
    } catch (e) {
      if (!isLatest()) return
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      if (isLatest()) setLoadingWaterNet(false)
    }
  }, [setError])

  const loadTerrain = useCallback(async (targetFarmId: string, runId?: string) => {
    if (!targetFarmId) return
    setLoadingTerrain(true)
    try {
      const [sum, ds, rns] = await Promise.all([
        api.gisTerrainZones(targetFarmId, runId || undefined),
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
  }, [setError])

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
  }, [setError])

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
  }, [setError])

  useEffect(() => {
    if (!farmId) return
    setHistory([])
    setPreviewVersionId(null)
    setActiveTrace(null)
    setWaterNetwork(null)
    setTerrainRunId('')
    setSatComparison(null)
    setSatDate('')
    setTwinComparison(null)
    setTwinBenchmark(null)
    setTwinAsOf('')
    onFarmReset()
    void loadFarmMeta(farmId)
    void loadHydraulics(farmId, floraDate)
    void loadWaterNetwork(farmId)
    void loadTerrain(farmId)
    void loadSatellite(farmId, '')
    void loadTwin(farmId, '')
  }, [farmId, loadFarmMeta, loadHydraulics, loadWaterNetwork, loadTerrain, loadSatellite, loadTwin]) // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    if (!farmId) return
    void api.gisFloraWaterBalance(farmId, floraDate || undefined)
      .then(setFloraSummary)
      .catch((e) => setError(e instanceof Error ? e.message : String(e)))
  }, [farmId, floraDate, setError])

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
  }, [farmId, selected, setError])

  const refreshData = useCallback(() => {
    setTileRev((r) => r + 1)
    if (farmId) {
      void loadFarmMeta(farmId)
      void loadHydraulics(farmId, floraDate)
      void loadWaterNetwork(farmId)
      void loadTerrain(farmId)
    }
    if (farmId && selected) {
      void api.gisFeatureHistory(farmId, selected.subjectType, selected.subjectId).then(setHistory).catch(() => {})
    }
  }, [farmId, loadFarmMeta, loadHydraulics, loadWaterNetwork, loadTerrain, floraDate, selected])

  const handleCompareSatellite = useCallback((dateA: string, dateB: string) => {
    if (!farmId) return
    void api.gisSatelliteCompare(farmId, dateA, dateB)
      .then(setSatComparison)
      .catch((e) => setError(e instanceof Error ? e.message : String(e)))
  }, [farmId, setError])

  const handleLoadTwinBenchmark = useCallback((asOf: string) => {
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
  }, [farmId, setError])

  const handleCompareTwin = useCallback((dateA: string, dateB: string) => {
    if (!farmId) return
    void api.gisDigitalTwinCompare(farmId, dateA, dateB)
      .then(setTwinComparison)
      .catch((e) => setError(e instanceof Error ? e.message : String(e)))
  }, [farmId, setError])

  const handleTraceNode = useCallback(async (nodeId: string) => {
    if (!farmId) return
    try {
      setActiveTrace(await api.gisHydraulicTrace(farmId, nodeId, traceDirection))
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    }
  }, [farmId, traceDirection, setError])

  return {
    summary,
    layers,
    visibility,
    setVisibility,
    opacity,
    setOpacity,
    tileRev,
    history,
    loadingHistory,
    previewVersionId,
    setPreviewVersionId,
    hydNetwork,
    floraSummary,
    loadingHyd,
    floraDate,
    setFloraDate,
    activeTrace,
    setActiveTrace,
    traceDirection,
    setTraceDirection,
    waterNetwork,
    loadingWaterNet,
    loadWaterNetwork,
    terrainSummary,
    terrainDatasets,
    terrainRuns,
    terrainRunId,
    setTerrainRunId,
    loadingTerrain,
    satSummary,
    satObs,
    satRuns,
    satComparison,
    satDate,
    setSatDate,
    loadingSat,
    twinState,
    twinTimeline,
    twinComparison,
    twinBenchmark,
    twinAsOf,
    setTwinAsOf,
    loadingTwin,
    loadTerrain,
    loadSatellite,
    loadTwin,
    refreshData,
    handleCompareSatellite,
    handleLoadTwinBenchmark,
    handleCompareTwin,
    handleTraceNode,
  }
}
