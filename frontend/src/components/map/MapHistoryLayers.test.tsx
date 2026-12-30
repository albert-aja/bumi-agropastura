import { describe, expect, it, vi } from 'vitest'
import { renderToStaticMarkup } from 'react-dom/server'
import TerrainIntelligencePanel from './TerrainIntelligencePanel'
import SatelliteIntelligencePanel from './SatelliteIntelligencePanel'
import type { FarmSatelliteSummary, SpatialProcessingRun, TerrainDataset } from '../../types/api'

describe('Map history layers panels', () => {
  it('renders DEM dataset version selector with completed terrain runs', () => {
    const datasets: TerrainDataset[] = [{
      id: 'ds-1',
      farmId: 'f1',
      code: 'DEM-2026',
      name: 'DEMNAS 2026',
      datasetKind: 'dem',
      sourceProvider: 'demnas_id',
      format: 'ascii_grid',
      sourceSrid: 4326,
      verticalDatum: 'EGM96',
      resolutionM: 10,
      minElevationM: 100,
      maxElevationM: 250,
      sourceUri: null,
      tileUrlTemplate: null,
      status: 'ready',
      metadata: {},
      createdAt: '2026-12-01T00:00:00Z',
    }]
    const runs: SpatialProcessingRun[] = [{
      id: 'run-1',
      farmId: 'f1',
      pipelineKey: 'terrain_zonal_v1',
      pipelineVersion: '1.0.0',
      sourceDatasetId: 'ds-1',
      status: 'completed',
      attemptCount: 1,
      maxAttempts: 3,
      configJson: {},
      resultSummary: {},
      errorDetail: null,
      requestedBy: null,
      startedAt: '2026-12-02T00:00:00Z',
      finishedAt: '2026-12-02T00:05:00Z',
      createdAt: '2026-12-02T00:00:00Z',
    }]

    const html = renderToStaticMarkup(
      <TerrainIntelligencePanel
        locale="en"
        farmId="f1"
        canManage={false}
        summary={null}
        datasets={datasets}
        runs={runs}
        selectedRunId="run-1"
        metric="elevation"
        loading={false}
        onClose={vi.fn()}
        onChangeMetric={vi.fn()}
        onChangeRun={vi.fn()}
        onFocusZone={vi.fn()}
        onMutated={vi.fn()}
      />,
    )

    expect(html).toContain('DEM dataset version')
    expect(html).toContain('DEMNAS 2026')
    expect(html).toContain('2026-12-02')
  })

  it('renders satellite capture date, cloud cover, skipped badge, and null-safe dashes', () => {
    const summary: FarmSatelliteSummary = {
      farmId: 'f1',
      observationDate: '2026-12-15',
      availableDates: ['2026-12-15', '2026-12-01'],
      observationId: 'obs-1',
      sceneId: 'S2A_MSIL2A_20261215',
      satellite: 'sentinel_2a',
      cloudCoverPct: 72,
      resolutionM: 10,
      totalZones: 1,
      validZones: 0,
      partialCloudZones: 0,
      unavailableZones: 1,
      meanNdvi: null,
      meanNdwi: null,
      meanEvi: null,
      zones: [{
        id: 'r1',
        farmId: 'f1',
        observationId: 'obs-1',
        runId: 'run-s1',
        zoneId: 'z1',
        code: 'Z-01',
        name: 'Zone 1',
        spatialFeatureVersionId: null,
        observationDate: '2026-12-15',
        latest: true,
        observationQuality: 'cloudy_masked',
        validPixelRatio: 0,
        cloudMaskedPct: 95,
        ndviMean: 0,
        ndviMin: null,
        ndviMax: null,
        ndviStd: null,
        ndwiMean: null,
        ndwiMin: null,
        ndwiMax: null,
        eviMean: null,
        eviMin: null,
        eviMax: null,
        suggestedFCover: null,
        advisoryNote: null,
        sampleCount: 0,
        centroidLon: null,
        centroidLat: null,
        geometry: null,
      }],
    }

    const html = renderToStaticMarkup(
      <SatelliteIntelligencePanel
        locale="en"
        farmId="f1"
        canManage={false}
        summary={summary}
        observations={[]}
        runs={[]}
        comparison={null}
        metric="ndvi"
        selectedDate="2026-12-15"
        loading={false}
        onClose={vi.fn()}
        onChangeMetric={vi.fn()}
        onChangeDate={vi.fn()}
        onCompare={vi.fn()}
        onFocusZone={vi.fn()}
        onMutated={vi.fn()}
      />,
    )

    expect(html).toContain('Capture date: 2026-12-15')
    expect(html).toContain('72% cloud')
    expect(html).toContain('Skipped (incomplete)')
    expect(html).toContain('never as 0')
    expect(html).toContain('<td class="tabular-nums">—</td>')
  })
})
