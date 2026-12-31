import type { Locale } from '../../i18n'
import type {
  DigitalTwinBenchmark,
  DigitalTwinComparison,
  DigitalTwinState,
  DigitalTwinTimeline,
  DigitalTwinZone,
  FarmSatelliteSummary,
  FarmTerrainSummary,
  FeatureVersion,
  FloraSpatialSummary,
  FloraZoneSpatial,
  HydraulicNetwork,
  HydraulicTrace,
  MeasureResult,
  SatelliteComparison,
  SatelliteObservation,
  SpatialProcessingRun,
  TerrainDataset,
  VegetationIndexResult,
  WaterNetwork,
  ZoneSummary,
  ZoneTerrainStat,
} from '../../types/api'
import DigitalTwinPanel from './DigitalTwinPanel'
import FeatureInspector from './FeatureInspector'
import IrrigationNetworkPanel from './IrrigationNetworkPanel'
import MeasureDrawToolbar from './MeasureDrawToolbar'
import SatelliteIntelligencePanel from './SatelliteIntelligencePanel'
import TerrainIntelligencePanel from './TerrainIntelligencePanel'
import WaterNetworkPanel, { type WaterNetworkSelection } from './WaterNetworkPanel'
import type {
  DrawGeomType,
  FloraChoroplethMetric,
  MapToolMode,
  SatelliteChoroplethMetric,
  SelectedFeatureRef,
  TerrainChoroplethMetric,
} from './mapGeometry'

interface MapDrawerProps {
  locale: Locale
  farmId: string
  canManage: boolean
  canEditWaterNet: boolean
  mode: MapToolMode
  selected: SelectedFeatureRef | null
  selectedZoneSummary: ZoneSummary | null
  history: FeatureVersion[]
  loadingHistory: boolean
  syncingArea: boolean
  previewVersionId: string | null
  onCloseSelected: () => void
  onOpenZoneFlora: (zoneId: string) => void
  onSyncZoneArea: (zoneId: string) => void
  onEditGeometry: (gtHint: string) => void
  onPreviewVersion: (v: FeatureVersion | null) => void

  showTwin: boolean
  twinState: DigitalTwinState | null
  twinTimeline: DigitalTwinTimeline | null
  twinComparison: DigitalTwinComparison | null
  twinBenchmark: DigitalTwinBenchmark | null
  twinAsOf: string
  twinOverlay: boolean
  loadingTwin: boolean
  onCloseTwin: () => void
  onChangeTwinAsOf: (date: string) => void
  onToggleTwinOverlay: (active: boolean) => void
  onLoadTwinBenchmark: (asOf: string) => void
  onCompareTwin: (dateA: string, dateB: string) => void
  onFocusTwinZone: (z: DigitalTwinZone) => void

  showSatellite: boolean
  satSummary: FarmSatelliteSummary | null
  satObs: SatelliteObservation[]
  satRuns: SpatialProcessingRun[]
  satComparison: SatelliteComparison | null
  satMetric: SatelliteChoroplethMetric
  satDate: string
  loadingSat: boolean
  onCloseSatellite: () => void
  onChangeSatMetric: (m: SatelliteChoroplethMetric) => void
  onChangeSatDate: (date: string) => void
  onCompareSatellite: (dateA: string, dateB: string) => void
  onFocusSatelliteZone: (z: VegetationIndexResult) => void
  onMutatedSatellite: () => void

  showTerrain: boolean
  terrainSummary: FarmTerrainSummary | null
  terrainDatasets: TerrainDataset[]
  terrainRuns: SpatialProcessingRun[]
  terrainRunId: string
  terrainMetric: TerrainChoroplethMetric
  loadingTerrain: boolean
  onCloseTerrain: () => void
  onChangeTerrainMetric: (m: TerrainChoroplethMetric) => void
  onChangeTerrainRun: (runId: string) => void
  onFocusTerrainZone: (z: ZoneTerrainStat) => void
  onMutatedTerrain: () => void

  showHydraulics: boolean
  hydNetwork: HydraulicNetwork | null
  floraSummary: FloraSpatialSummary | null
  activeTrace: HydraulicTrace | null
  traceDirection: 'both' | 'downstream' | 'upstream'
  choroplethMetric: FloraChoroplethMetric
  floraDate: string
  loadingHyd: boolean
  onCloseHydraulics: () => void
  onChangeDirection: (d: 'both' | 'downstream' | 'upstream') => void
  onTraceNode: (id: string) => void
  onClearTrace: () => void
  onChangeChoropleth: (m: FloraChoroplethMetric) => void
  onChangeFloraDate: (date: string) => void
  onFocusFloraZone: (z: FloraZoneSpatial) => void
  onMutatedHydraulics: () => void

  showWaterNetwork: boolean
  waterNetwork: WaterNetwork | null
  zones: ZoneSummary[]
  loadingWaterNet: boolean
  wnSelected: WaterNetworkSelection | null
  wnPendingCoord: [number, number] | null
  wnDraftCoords: [number, number][]
  wnMovingNodeId: string | null
  onCloseWaterNetwork: () => void
  onSelectWaterNet: (sel: WaterNetworkSelection | null) => void
  onWaterNetModeChange: (m: MapToolMode) => void
  onStartMoveWaterNode: (nodeId: string) => void
  onClearWnPending: () => void
  onUndoWnVertex: () => void
  onClearWnVertices: () => void
  onFocusWaterCoord: (lon: number, lat: number) => void
  onFocusWaterZone: (zoneId: string) => void
  onMutatedWaterNet: () => void

  vertices: [number, number][]
  measuring: boolean
  measureResult: MeasureResult | null
  drawGeomType: DrawGeomType
  drawTarget: 'new_asset' | 'edit_selected'
  assetCode: string
  assetName: string
  assetCatInput: string
  changeReason: string
  saving: boolean
  toolErr: string
  toolNotice: string
  onUndo: () => void
  onClearVertices: () => void
  onRunMeasure: () => void
  onChangeGeomType: (gt: DrawGeomType) => void
  onChangeDrawTarget: (t: 'new_asset' | 'edit_selected') => void
  onAssetCodeChange: (v: string) => void
  onAssetNameChange: (v: string) => void
  onAssetCategoryChange: (v: string) => void
  onChangeReasonChange: (v: string) => void
  onSaveDraw: () => void
  onCancelDraw: () => void
}

export default function MapDrawer(props: MapDrawerProps) {
  const { locale, farmId, canManage, mode, selected } = props

  return (
    <aside className="map-drawer">
      {props.showTwin && (
        <DigitalTwinPanel
          locale={locale}
          state={props.twinState}
          timeline={props.twinTimeline}
          comparison={props.twinComparison}
          benchmark={props.twinBenchmark}
          onLoadBenchmark={props.onLoadTwinBenchmark}
          asOfDate={props.twinAsOf}
          overlayActive={props.twinOverlay}
          loading={props.loadingTwin}
          onClose={props.onCloseTwin}
          onChangeAsOf={props.onChangeTwinAsOf}
          onToggleOverlay={props.onToggleTwinOverlay}
          onCompare={props.onCompareTwin}
          onFocusZone={props.onFocusTwinZone}
          onOpenFlora={props.onOpenZoneFlora}
        />
      )}
      {props.showSatellite && (
        <SatelliteIntelligencePanel
          locale={locale}
          farmId={farmId}
          canManage={canManage}
          summary={props.satSummary}
          observations={props.satObs}
          runs={props.satRuns}
          comparison={props.satComparison}
          metric={props.satMetric}
          selectedDate={props.satDate}
          loading={props.loadingSat}
          onClose={props.onCloseSatellite}
          onChangeMetric={props.onChangeSatMetric}
          onChangeDate={props.onChangeSatDate}
          onCompare={props.onCompareSatellite}
          onFocusZone={props.onFocusSatelliteZone}
          onMutated={props.onMutatedSatellite}
        />
      )}
      {props.showTerrain && (
        <TerrainIntelligencePanel
          locale={locale}
          farmId={farmId}
          canManage={canManage}
          summary={props.terrainSummary}
          datasets={props.terrainDatasets}
          runs={props.terrainRuns}
          selectedRunId={props.terrainRunId}
          metric={props.terrainMetric}
          loading={props.loadingTerrain}
          onClose={props.onCloseTerrain}
          onChangeMetric={props.onChangeTerrainMetric}
          onChangeRun={props.onChangeTerrainRun}
          onFocusZone={props.onFocusTerrainZone}
          onMutated={props.onMutatedTerrain}
        />
      )}
      {props.showHydraulics && (
        <IrrigationNetworkPanel
          locale={locale}
          farmId={farmId}
          canManage={canManage}
          network={props.hydNetwork}
          flora={props.floraSummary}
          trace={props.activeTrace}
          traceDirection={props.traceDirection}
          choroplethMetric={props.choroplethMetric}
          floraDate={props.floraDate}
          loading={props.loadingHyd}
          onClose={props.onCloseHydraulics}
          onChangeDirection={props.onChangeDirection}
          onTraceNode={props.onTraceNode}
          onClearTrace={props.onClearTrace}
          onChangeChoropleth={props.onChangeChoropleth}
          onChangeFloraDate={props.onChangeFloraDate}
          onFocusZone={props.onFocusFloraZone}
          onOpenFlora={props.onOpenZoneFlora}
          onMutated={props.onMutatedHydraulics}
        />
      )}

      {props.showWaterNetwork && (
        <WaterNetworkPanel
          locale={locale}
          farmId={farmId}
          canEdit={props.canEditWaterNet}
          network={props.waterNetwork}
          zones={props.zones}
          loading={props.loadingWaterNet}
          mode={mode}
          selected={props.wnSelected}
          pendingCoord={props.wnPendingCoord}
          draftCoords={props.wnDraftCoords}
          movingNodeId={props.wnMovingNodeId}
          onClose={props.onCloseWaterNetwork}
          onSelect={props.onSelectWaterNet}
          onModeChange={props.onWaterNetModeChange}
          onStartMoveNode={props.onStartMoveWaterNode}
          onClearPending={props.onClearWnPending}
          onUndoVertex={props.onUndoWnVertex}
          onClearVertices={props.onClearWnVertices}
          onFocusCoord={props.onFocusWaterCoord}
          onFocusZone={props.onFocusWaterZone}
          onMutated={props.onMutatedWaterNet}
        />
      )}

      {(mode === 'measure-distance' || mode === 'measure-area' || mode === 'draw') && (
        <MeasureDrawToolbar
          locale={locale}
          mode={mode}
          vertices={props.vertices}
          canManage={canManage}
          measuring={props.measuring}
          measureResult={props.measureResult}
          drawGeomType={props.drawGeomType}
          drawTarget={props.drawTarget}
          editTargetLabel={selected ? (selected.code ?? selected.subjectId.slice(0, 8)) : null}
          assetCode={props.assetCode}
          assetName={props.assetName}
          assetCategory={props.assetCatInput}
          changeReason={props.changeReason}
          saving={props.saving}
          error={props.toolErr}
          notice={props.toolNotice}
          onUndo={props.onUndo}
          onClear={props.onClearVertices}
          onRunPostGisMeasure={props.onRunMeasure}
          onChangeGeomType={props.onChangeGeomType}
          onChangeDrawTarget={props.onChangeDrawTarget}
          onAssetCodeChange={props.onAssetCodeChange}
          onAssetNameChange={props.onAssetNameChange}
          onAssetCategoryChange={props.onAssetCategoryChange}
          onChangeReasonChange={props.onChangeReasonChange}
          onSave={props.onSaveDraw}
          onCancel={props.onCancelDraw}
        />
      )}

      {selected && (
        <FeatureInspector
          locale={locale}
          selected={selected}
          history={props.history}
          loading={props.loadingHistory}
          zoneSummary={props.selectedZoneSummary}
          canManage={canManage}
          syncingArea={props.syncingArea}
          previewVersionId={props.previewVersionId}
          onClose={props.onCloseSelected}
          onOpenFlora={props.onOpenZoneFlora}
          onSyncZoneArea={props.onSyncZoneArea}
          onEditGeometry={props.onEditGeometry}
          onPreviewVersion={props.onPreviewVersion}
        />
      )}
    </aside>
  )
}
