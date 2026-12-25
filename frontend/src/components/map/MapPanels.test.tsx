import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import type { FeatureVersion, HydraulicNetwork, SpatialLayer, ZoneSummary } from '../../types/api'
import DigitalTwinPanel from './DigitalTwinPanel'
import FeatureInspector from './FeatureInspector'
import ImportWizardModal from './ImportWizardModal'
import IrrigationNetworkPanel from './IrrigationNetworkPanel'
import MapLayerPanel from './MapLayerPanel'
import MeasureDrawToolbar from './MeasureDrawToolbar'
import SatelliteIntelligencePanel from './SatelliteIntelligencePanel'
import TerrainIntelligencePanel from './TerrainIntelligencePanel'
import { buildHydraulicAlertGeoJson } from './mapGeometry'
import { palette } from '../../theme/colors'

const noop = () => {}

const layers: SpatialLayer[] = [
  {
    id: 'l1', farmId: 'f1', code: 'farms', nameKey: 'gis.layer.farms',
    layerGroup: 'boundary', sourceKind: 'mvt_vector', styleJson: {},
    zOrder: 10, defaultVisible: true, minZoom: 0, maxZoom: 22,
  },
  {
    id: 'l2', farmId: 'f1', code: 'zones', nameKey: 'gis.layer.zones',
    layerGroup: 'agronomy', sourceKind: 'mvt_vector', styleJson: {},
    zOrder: 30, defaultVisible: true, minZoom: 0, maxZoom: 22,
  },
]

const zoneSummary: ZoneSummary = {
  id: 'z1', farmId: 'f1', farmName: 'Alpha', code: 'Z-CORN-01', name: 'Corn Plot',
  areaM2: 1000, soilCode: 'LOAM', fieldCapacityMm: 100, wiltingPointMm: 50, cropCode: 'CORN', stage: 'vegetative',
  latestSnapshotId: 's1', latestRunId: 'r1', activePhiUntilDate: null, latestSnapshotDate: '2026-03-01', latestClosingMm: 88, latestWaterStatus: 'OK', openAlertCount: 1,
}

const featureHistory: FeatureVersion[] = [
  {
    id: 'v2', farmId: 'f1', subjectType: 'zone', subjectId: 'z1', version: 2, current: true,
    validDuring: '[2026-03-01,)', geometry: { type: 'Polygon', coordinates: [[[107.6, -6.9], [107.61, -6.9], [107.61, -6.91], [107.6, -6.9]]] },
    geomType: 'Polygon', sourceSrid: 4326, calcSrid: 32748, areaM2: 1200, perimeterM: 140, lengthM: null,
    centroidLon: 107.606, centroidLat: -6.915, sourceType: 'manual_draw', importId: null,
    changeReason: 'GPS update', createdBy: 'u1', createdAt: '2026-03-01T00:00:00Z', areaDiscrepancyPct: 20,
  },
]

describe('GIS Phase 2 UI Panels', () => {
  it('MapLayerPanel renders localized EN/ID groups, legend swatches, and basemap options', () => {
    const enHtml = renderToString(
      <MapLayerPanel
        locale="en"
        layers={layers}
        visibility={{ farms: true, zones: true }}
        opacity={{ farms: 1, zones: 0.8 }}
        basemap="osm"
        featureCounts={{ farm: 1, zone: 3 }}
        assetCategory=""
        onToggleLayer={noop}
        onOpacityChange={noop}
        onBasemapChange={noop}
        onAssetCategoryChange={noop}
      />,
    )
    expect(enHtml).toContain('Agricultural zones')
    expect(enHtml).toContain('OSM')
    expect(enHtml).toContain('legend-swatch')

    const idHtml = renderToString(
      <MapLayerPanel
        locale="id"
        layers={layers}
        visibility={{ farms: true, zones: true }}
        opacity={{ farms: 1, zones: 0.8 }}
        basemap="topo"
        featureCounts={{ farm: 1, zone: 3 }}
        assetCategory=""
        onToggleLayer={noop}
        onOpacityChange={noop}
        onBasemapChange={noop}
        onAssetCategoryChange={noop}
      />,
    )
    expect(idHtml).toContain('Zona pertanian')
    expect(idHtml).toContain('Peta dasar')
  })

  it('FeatureInspector gates Sync Zone Area and Edit Geometry to managers and shows Flora link', () => {
    const mgr = renderToString(
      <FeatureInspector
        locale="en"
        selected={{ subjectType: 'zone', subjectId: 'z1', code: 'Z-CORN-01', name: 'Corn Plot' }}
        history={featureHistory}
        loading={false}
        zoneSummary={zoneSummary}
        canManage={true}
        syncingArea={false}
        previewVersionId={null}
        onClose={noop}
        onOpenFlora={noop}
        onSyncZoneArea={noop}
        onEditGeometry={noop}
        onPreviewVersion={noop}
      />,
    )
    expect(mgr).toContain('EPSG:32748')
    expect(mgr).toContain('20.0%')
    expect(mgr).toContain('Sync zone area')
    expect(mgr).toContain('Edit geometry')
    expect(mgr).toContain('View Flora water balance')

    const op = renderToString(
      <FeatureInspector
        locale="id"
        selected={{ subjectType: 'zone', subjectId: 'z1', code: 'Z-CORN-01', name: 'Corn Plot' }}
        history={featureHistory}
        loading={false}
        zoneSummary={zoneSummary}
        canManage={false}
        syncingArea={false}
        previewVersionId={null}
        onClose={noop}
        onOpenFlora={noop}
        onSyncZoneArea={noop}
        onEditGeometry={noop}
        onPreviewVersion={noop}
      />,
    )
    expect(op).toContain('Lihat neraca air Flora')
    expect(op).not.toContain('Sinkronkan luas zona')
    expect(op).not.toContain('Ubah geometri')
  })

  it('MeasureDrawToolbar shows PostGIS verified result and gates draw save controls', () => {
    const html = renderToString(
      <MeasureDrawToolbar
        locale="en"
        mode="measure-area"
        vertices={[[107.6, -6.9], [107.61, -6.9], [107.61, -6.91]]}
        canManage={false}
        measuring={false}
        measureResult={{ geomType: 'Polygon', calcSrid: 32748, method: 'utm', areaM2: 1000, areaHa: 0.1, perimeterM: 130, lengthM: null }}
        drawGeomType="Polygon"
        drawTarget="new_asset"
        editTargetLabel={null}
        assetCode=""
        assetName=""
        assetCategory="warehouse"
        changeReason=""
        saving={false}
        error=""
        notice=""
        onUndo={noop}
        onClear={noop}
        onRunPostGisMeasure={noop}
        onChangeGeomType={noop}
        onChangeDrawTarget={noop}
        onAssetCodeChange={noop}
        onAssetNameChange={noop}
        onAssetCategoryChange={noop}
        onChangeReasonChange={noop}
        onSave={noop}
        onCancel={noop}
      />,
    )
    expect(html).toContain('PostGIS verified')
    expect(html).toContain('EPSG:32748')
    expect(html).not.toContain('Save asset')
  })

  it('ImportWizardModal renders empty when closed and localized form when open', () => {
    const closed = renderToString(
      <ImportWizardModal locale="en" farmId="f1" canManage={true} open={false} onClose={noop} onCommittedOrReverted={noop} />,
    )
    expect(closed).toBe('')

    const openedId = renderToString(
      <ImportWizardModal locale="id" farmId="f1" canManage={true} open={true} onClose={noop} onCommittedOrReverted={noop} />,
    )
    expect(openedId).toContain('Impor data spasial')
    expect(openedId).toContain('.gpkg')
    expect(openedId).toContain('.zip')
  })

  it('IrrigationNetworkPanel renders EN/ID topology counts and gates Manage tab to managers', () => {
    const net = {
      farmId: 'f1',
      waterSources: [{ id: 'w1', farmId: 'f1', code: 'WS-01', name: 'Reservoir', sourceType: 'reservoir', capacityM3: 1000, reliableFlowLMin: 500, status: 'active', spatialAssetId: null, metadata: {}, createdAt: '2026-03-01T00:00:00Z' }],
      nodes: [{ id: 'n1', farmId: 'f1', nodeKind: 'manifold', code: 'HN-M-1', name: 'Manifold 1', linkedTable: null, linkedId: null, spatialAssetId: null, elevationM: null, status: 'active', geometry: null, centroidLon: 107.6, centroidLat: -6.9, metadata: {}, alerts: [] }],
      edges: [],
      connectedZoneIds: ['z1'],
      unconnectedZoneIds: ['z2'],
    }
    const mgr = renderToString(
      <IrrigationNetworkPanel
        locale="en"
        farmId="f1"
        canManage={true}
        network={net}
        flora={null}
        trace={null}
        traceDirection="both"
        choroplethMetric="water_status"
        floraDate=""
        loading={false}
        onClose={noop}
        onChangeDirection={noop}
        onTraceNode={noop}
        onClearTrace={noop}
        onChangeChoropleth={noop}
        onChangeFloraDate={noop}
        onFocusZone={noop}
        onOpenFlora={noop}
        onMutated={noop}
      />,
    )
    expect(mgr).toContain('HN-M-1')
    expect(mgr).toContain('Manage')
    expect(mgr).toContain('WS-01')

    const op = renderToString(
      <IrrigationNetworkPanel
        locale="id"
        farmId="f1"
        canManage={false}
        network={net}
        flora={null}
        trace={null}
        traceDirection="downstream"
        choroplethMetric="water_status"
        floraDate=""
        loading={false}
        onClose={noop}
        onChangeDirection={noop}
        onTraceNode={noop}
        onClearTrace={noop}
        onChangeChoropleth={noop}
        onChangeFloraDate={noop}
        onFocusZone={noop}
        onOpenFlora={noop}
        onMutated={noop}
      />,
    )
    expect(op).toContain('Topologi &amp; telusur')
    expect(op).not.toContain('>Kelola<')
  })

  it('TerrainIntelligencePanel renders EN/ID metrics and gates Manage tab to managers', () => {
    const summary = {
      farmId: 'f1', activeDatasetId: 'd1', activeDatasetCode: 'DEM-1', activeTileUrlTemplate: null, activeRunId: 'r1',
      totalZones: 1, analyzedZones: 1, elevationMinM: 760, elevationMaxM: 780, elevationMeanM: 770, slopeMeanDeg: 4.5,
      slopeClassCounts: { gentle: 1 }, drainageClassCounts: { moderately_drained: 1 }, runoffRiskCounts: { moderate: 1 },
      highRunoffZoneIds: [], waterloggingProneZoneIds: [],
      zones: [{
        id: 'st1', farmId: 'f1', runId: 'r1', terrainDatasetId: 'd1', zoneId: 'z1', code: 'Z-CORN-01', name: 'Corn',
        spatialFeatureVersionId: 'fv1', current: true, centroidLon: 107.6, centroidLat: -6.9, geometry: null,
        elevationMinM: 760, elevationMaxM: 780, elevationMeanM: 770, elevationReliefM: 20,
        slopeMeanDeg: 4.5, slopeMaxDeg: 6.0, slopeMeanPct: 7.9, slopeClass: 'gentle',
        aspectMeanDeg: 148, aspectCardinal: 'SE', twiMean: 7.1, twiMax: 7.6, flowAccumulationMax: 3920,
        drainageClass: 'moderately_drained', runoffRiskClass: 'moderate', sampleCount: 2, samplingMethod: 'zonal_cells',
        createdAt: '2026-01-02T00:00:00Z',
      }],
    }
    const mgr = renderToString(
      <TerrainIntelligencePanel
        locale="en" farmId="f1" canManage={true} summary={summary} datasets={[]} runs={[]}
        metric="elevation" loading={false} onClose={noop} onChangeMetric={noop} onFocusZone={noop} onMutated={noop}
      />,
    )
    expect(mgr).toContain('Z-CORN-01')
    expect(mgr).toContain('DEM terrain heuristics')
    expect(mgr).toContain('Manage')

    const op = renderToString(
      <TerrainIntelligencePanel
        locale="id" farmId="f1" canManage={false} summary={summary} datasets={[]} runs={[]}
        metric="slope" loading={false} onClose={noop} onChangeMetric={noop} onFocusZone={noop} onMutated={noop}
      />,
    )
    expect(op).toContain('heuristik DEM')
    expect(op).not.toContain('>Kelola<')
  })

  it('SatelliteIntelligencePanel shows non-diagnostic disclaimer and cloudy distinction in EN/ID', () => {
    const sum = {
      farmId: 'f1', observationDate: '2026-02-25', availableDates: ['2026-02-25'],
      observationId: 'o1', sceneId: 'S2B_TEST', satellite: 'sentinel_2b', cloudCoverPct: 78, resolutionM: 10,
      totalZones: 1, validZones: 0, partialCloudZones: 0, unavailableZones: 1,
      meanNdvi: null, meanNdwi: null, meanEvi: null,
      zones: [{
        id: 'v1', farmId: 'f1', observationId: 'o1', runId: 'r1', zoneId: 'z1', code: 'Z-NAPIER-01', name: 'Napier',
        spatialFeatureVersionId: 'fv1', observationDate: '2026-02-25', latest: true,
        observationQuality: 'cloudy_masked', validPixelRatio: 0, cloudMaskedPct: 100,
        ndviMean: null, ndviMin: null, ndviMax: null, ndviStd: null,
        ndwiMean: null, ndwiMin: null, ndwiMax: null, eviMean: null, eviMin: null, eviMax: null,
        suggestedFCover: null, advisoryNote: null, sampleCount: 0, centroidLon: 107.6, centroidLat: -6.9, geometry: null,
      }],
    }
    const enHtml = renderToString(
      <SatelliteIntelligencePanel
        locale="en" farmId="f1" canManage={false} summary={sum} observations={[]} runs={[]}
        comparison={null} metric="ndvi" selectedDate="2026-02-25" loading={false}
        onClose={noop} onChangeMetric={noop} onChangeDate={noop} onCompare={noop} onFocusZone={noop} onMutated={noop}
      />,
    )
    expect(enHtml).toContain('NOT definitive crop-health diagnoses')
    expect(enHtml).toContain('cloudy')

    const idHtml = renderToString(
      <SatelliteIntelligencePanel
        locale="id" farmId="f1" canManage={false} summary={sum} observations={[]} runs={[]}
        comparison={null} metric="ndvi" selectedDate="2026-02-25" loading={false}
        onClose={noop} onChangeMetric={noop} onChangeDate={noop} onCompare={noop} onFocusZone={noop} onMutated={noop}
      />,
    )
    expect(idHtml).toContain('BUKAN diagnosis definitif')
    expect(idHtml).toContain('berawan')
  })

  it('DigitalTwinPanel renders unified state, insights, and EN/ID disclaimer', () => {
    const state = {
      farmId: 'f1', farmCode: 'ALPHA', farmName: 'Alpha', utmSrid: 32748, asOfDate: '2026-03-01',
      totalZones: 1, mappedZones: 1, activeBatchZones: 1, connectedZones: 1,
      zonesWithFlora: 1, zonesWithTerrain: 1, zonesWithValidSatellite: 1,
      totalActiveAlerts: 0, totalAttachedDevices: 0,
      conditionCounts: { watch: 1 },
      insights: [{ code: 'IOT_COVERAGE_GAP', severity: 'INFO', zoneId: 'z1', zoneCode: 'Z-1', domain: 'iot', metrics: {} }],
      zones: [{
        zoneId: 'z1', code: 'Z-1', name: 'Zone 1', blockCode: 'B-1', areaM2: 1000, gisAreaM2: 1000,
        featureVersionId: 'fv1', geometryVersion: 1, centroidLon: 107.6, centroidLat: -6.9, geometry: null,
        cropCode: 'CORN', cropStage: 'growing', batchStatus: 'active', runId: 'r1', snapshotDate: '2026-03-01',
        waterStatus: 'OK', openingMm: 100, closingMm: 95, plannedIrrigationMm: 10, actualIrrigationMm: 10,
        effectiveIrrigationMm: 9, rainfallMm: 5, tempMaxC: 31, et0Mm: 5, activeAlertCount: 0,
        hydraulicallyConnected: true, connectedWaterSourceCount: 1, elevationMeanM: 770, slopeMeanDeg: 3,
        slopeClass: 'gentle', drainageClass: 'moderately_drained', runoffRiskClass: 'low',
        satelliteDate: '2026-03-01', satelliteQuality: 'valid', ndviMean: 0.78, ndwiMean: -0.65,
        eviMean: 0.55, suggestedFCover: 0.9, attachedDeviceCount: 0, conditionBand: 'watch',
      }],
    }
    const enHtml = renderToString(
      <DigitalTwinPanel
        locale="en" state={state} timeline={null} comparison={null} asOfDate="2026-03-01"
        overlayActive={true} loading={false}
        onClose={noop} onChangeAsOf={noop} onToggleOverlay={noop} onCompare={noop} onFocusZone={noop} onOpenFlora={noop}
      />,
    )
    expect(enHtml).toContain('Farm digital twin')
    expect(enHtml).toContain('No IoT sensor attached')
    expect(enHtml).toContain('0.78')

    const idHtml = renderToString(
      <DigitalTwinPanel
        locale="id" state={state} timeline={null} comparison={null} asOfDate="2026-03-01"
        overlayActive={false} loading={false}
        onClose={noop} onChangeAsOf={noop} onToggleOverlay={noop} onCompare={noop} onFocusZone={noop} onOpenFlora={noop}
      />,
    )
    expect(idHtml).toContain('Digital twin kebun')
    expect(idHtml).toContain('Belum ada sensor IoT')
  })
})

const alertNet: HydraulicNetwork = {
  farmId: 'f1',
  waterSources: [],
  nodes: [{ id: 'n1', farmId: 'f1', nodeKind: 'pump', code: 'HN-P-1', name: 'Pump 1', linkedTable: 'pumps', linkedId: 'p1', spatialAssetId: null, elevationM: null, status: 'active', geometry: null, centroidLon: 107.6, centroidLat: -6.9, metadata: {},
    alerts: [{ id: 'a1', code: 'PUMP_CAPACITY_EXCEEDED', severity: 'WARNING', status: 'OPEN', message: 'Pump over rated flow', lastSeenDate: '2026-03-10' }] }],
  edges: [{ id: 'e1', farmId: 'f1', code: 'HE-L-A', name: 'Lateral A', edgeKind: 'lateral_line', fromNodeId: 'n1', toNodeId: 'n2', linkedIrrigationLineId: 'l1', spatialAssetId: null, diameterMm: null, ratedFlowLMin: null, allocationFraction: 1, status: 'active', geometry: { type: 'LineString', coordinates: [[107.6, -6.9], [107.61, -6.9]] }, metadata: {},
    alerts: [{ id: 'a2', code: 'PIPE_BURST_LEAK', severity: 'CRITICAL', status: 'ACKNOWLEDGED', message: 'High flow, low pressure', lastSeenDate: '2026-03-10' }] }],
  connectedZoneIds: [],
  unconnectedZoneIds: [],
}

describe('hydraulic alerts on the network', () => {
  const render = (locale: 'en' | 'id') => renderToString(
    <IrrigationNetworkPanel
      locale={locale} farmId="f1" canManage={false} network={alertNet} flora={null} trace={null}
      traceDirection="both" choroplethMetric="none" floraDate="" loading={false}
      onClose={noop} onChangeDirection={noop} onTraceNode={noop} onClearTrace={noop}
      onChangeChoropleth={noop} onChangeFloraDate={noop} onFocusZone={noop} onOpenFlora={noop} onMutated={noop}
    />,
  )

  it('lists each affected edge and node with its alert, in both languages', () => {
    for (const [locale, title, pump] of [['en', 'Active alerts', 'Pump capacity exceeded'], ['id', 'Peringatan aktif', 'Kapasitas pompa terlampaui']] as const) {
      const html = render(locale)
      expect(html).toContain(title)
      expect(html).toContain('HE-L-A')
      expect(html).toContain('HN-P-1')
      expect(html).toContain(pump)
    }
  })

  it('draws affected edges and nodes in the severity colour', () => {
    const features = buildHydraulicAlertGeoJson(alertNet).features
    expect(features.map((f) => [f.properties.code, f.properties.color])).toEqual([
      ['HE-L-A', palette.red800],
      ['HN-P-1', palette.orange800],
    ])
    expect(buildHydraulicAlertGeoJson(null).features).toEqual([])
  })
})

