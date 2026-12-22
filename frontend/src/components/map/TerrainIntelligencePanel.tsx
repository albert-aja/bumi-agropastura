import { useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import type {
  FarmTerrainSummary,
  SpatialProcessingRun,
  TerrainDataset,
  ZoneTerrainStat,
} from '../../types/api'
import { TERRAIN_PROVIDERS, type TerrainChoroplethMetric } from './mapGeometry'

interface TerrainIntelligencePanelProps {
  locale: Locale
  farmId: string
  canManage: boolean
  summary: FarmTerrainSummary | null
  datasets: TerrainDataset[]
  runs: SpatialProcessingRun[]
  metric: TerrainChoroplethMetric
  loading: boolean
  onClose: () => void
  onChangeMetric: (m: TerrainChoroplethMetric) => void
  onFocusZone: (stat: ZoneTerrainStat) => void
  onMutated: () => void
}

const METRICS: TerrainChoroplethMetric[] = [
  'none', 'elevation', 'slope', 'aspect', 'twi', 'drainage', 'runoff_risk',
]

export default function TerrainIntelligencePanel(props: TerrainIntelligencePanelProps) {
  const { locale, farmId, canManage, summary, datasets, runs, metric } = props
  const [tab, setTab] = useState<'overview' | 'runs' | 'manage'>('overview')

  // Upload DEM state
  const [demFile, setDemFile] = useState<File | null>(null)
  const [demCode, setDemCode] = useState('')
  const [demName, setDemName] = useState('')
  const [demProvider, setDemProvider] = useState<string>('ascii_grid_upload')

  // External COG/XYZ registration state
  const [extCode, setExtCode] = useState('')
  const [extName, setExtName] = useState('')
  const [extProvider, setExtProvider] = useState<string>('copernicus_glo30')
  const [extTileUrl, setExtTileUrl] = useState('')

  // Queue run state
  const [selectedDatasetId, setSelectedDatasetId] = useState('')
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState('')
  const [notice, setNotice] = useState('')

  const effectiveDsId = selectedDatasetId || datasets[0]?.id || ''

  const handleUpload = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!demFile || !demCode.trim() || !demName.trim()) return
    setBusy(true); setErr(''); setNotice('')
    try {
      const ds = await api.gisUploadTerrainDem(farmId, demFile, demCode.trim(), demName.trim(), demProvider, 4326)
      setSelectedDatasetId(ds.id)
      setDemFile(null); setDemCode(''); setDemName('')
      setNotice(t(locale, 'gis.terrain.uploadedMsg'))
      props.onMutated()
    } catch (ex) {
      setErr(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setBusy(false)
    }
  }

  const handleRegisterExternal = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!extCode.trim() || !extName.trim()) return
    setBusy(true); setErr(''); setNotice('')
    try {
      await api.gisCreateTerrainDataset(farmId, {
        code: extCode.trim(),
        name: extName.trim(),
        datasetKind: 'dem',
        sourceProvider: extProvider,
        format: extTileUrl.trim() ? 'xyz_tiles' : 'cog',
        sourceSrid: 4326,
        tileUrlTemplate: extTileUrl.trim() || null,
      })
      setExtCode(''); setExtName(''); setExtTileUrl('')
      setNotice(t(locale, 'gis.terrain.uploadedMsg'))
      props.onMutated()
    } catch (ex) {
      setErr(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setBusy(false)
    }
  }

  const handleQueueRun = async () => {
    if (!effectiveDsId) return
    setBusy(true); setErr(''); setNotice('')
    try {
      const key = typeof crypto !== 'undefined' && 'randomUUID' in crypto ? crypto.randomUUID() : `ter-${Date.now()}`
      await api.gisQueueTerrainRun(farmId, key, { datasetId: effectiveDsId })
      setNotice(t(locale, 'gis.terrain.queuedMsg'))
      props.onMutated()
    } catch (ex) {
      setErr(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setBusy(false)
    }
  }

  const handleRetry = async (runId: string) => {
    setBusy(true); setErr(''); setNotice('')
    try {
      await api.gisRetryTerrainRun(farmId, runId)
      setNotice(t(locale, 'gis.terrain.queuedMsg'))
      props.onMutated()
    } catch (ex) {
      setErr(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="map-drawer-card">
      <div className="map-drawer-head">
        <strong>{t(locale, 'gis.terrain.title')}</strong>
        <button type="button" className="map-btn" onClick={props.onClose} aria-label={t(locale, 'common.close')}>
          ×
        </button>
      </div>

      <div className="tabs" style={{ marginBottom: 10 }}>
        <button type="button" className={tab === 'overview' ? 'on' : ''} onClick={() => setTab('overview')}>
          {t(locale, 'gis.terrain.tabOverview')}
        </button>
        <button type="button" className={tab === 'runs' ? 'on' : ''} onClick={() => setTab('runs')}>
          {t(locale, 'gis.terrain.tabRuns')}
        </button>
        {canManage && (
          <button type="button" className={tab === 'manage' ? 'on' : ''} onClick={() => setTab('manage')}>
            {t(locale, 'gis.terrain.tabManage')}
          </button>
        )}
      </div>

      {props.loading && <p className="muted">{t(locale, 'common.loading')}</p>}
      {err && <div className="error">{err}</div>}
      {notice && <div className="map-notice">{notice}</div>}

      {tab === 'overview' && (
        <div>
          <label>
            {t(locale, 'gis.terrain.metricLabel')}
            <select value={metric} onChange={(e) => props.onChangeMetric(e.target.value as TerrainChoroplethMetric)}>
              {METRICS.map((m) => (
                <option key={m} value={m}>{t(locale, `gis.terrain.metric.${m}`)}</option>
              ))}
            </select>
          </label>

          <p className="muted" style={{ fontSize: 11, margin: '6px 0' }}>{t(locale, 'gis.terrain.disclaimer')}</p>

          <div className="hyd-pills">
            <span className="metric"><strong>{summary?.analyzedZones ?? 0} / {summary?.totalZones ?? 0}</strong> <span className="muted">{t(locale, 'gis.terrain.analyzed')}</span></span>
            <span className="metric">
              <strong>
                {summary?.elevationMinM !== null && summary?.elevationMinM !== undefined && summary?.elevationMaxM !== null && summary?.elevationMaxM !== undefined
                  ? `${Math.round(summary.elevationMinM)}–${Math.round(summary.elevationMaxM)} m`
                  : '—'}
              </strong>
              <span className="muted">{t(locale, 'gis.terrain.elevRange')}</span>
            </span>
            <span className="metric"><strong>{summary?.slopeMeanDeg !== null && summary?.slopeMeanDeg !== undefined ? `${summary.slopeMeanDeg.toFixed(1)}°` : '—'}</strong> <span className="muted">{t(locale, 'gis.terrain.meanSlope')}</span></span>
            <span className="metric"><strong>{summary?.waterloggingProneZoneIds.length ?? 0}</strong> <span className="muted">{t(locale, 'gis.terrain.waterlogging')}</span></span>
          </div>

          {!summary || summary.zones.length === 0 ? (
            <p className="muted" style={{ marginTop: 8 }}>{t(locale, 'gis.terrain.noStats')}</p>
          ) : (
            <table className="hyd-table" style={{ marginTop: 8 }}>
              <thead>
                <tr>
                  <th>{t(locale, 'gis.terrain.colZone')}</th>
                  <th>{t(locale, 'gis.terrain.colElev')}</th>
                  <th>{t(locale, 'gis.terrain.colSlope')}</th>
                  <th>{t(locale, 'gis.terrain.colAspect')}</th>
                  <th>{t(locale, 'gis.terrain.colDrain')}</th>
                </tr>
              </thead>
              <tbody>
                {summary.zones.map((z) => (
                  <tr key={z.zoneId} onClick={() => props.onFocusZone(z)} style={{ cursor: 'pointer' }}>
                    <td><strong>{z.code ?? z.zoneId.slice(0, 8)}</strong></td>
                    <td>{z.elevationMeanM !== null ? z.elevationMeanM.toFixed(1) : '—'}</td>
                    <td>
                      {z.slopeMeanDeg !== null ? `${z.slopeMeanDeg.toFixed(1)}°` : '—'}
                      {z.slopeClass && <div className="muted" style={{ fontSize: 10 }}>{t(locale, `gis.terrain.slope.${z.slopeClass}`)}</div>}
                    </td>
                    <td>{z.aspectCardinal ?? '—'}</td>
                    <td>
                      {z.drainageClass ? (
                        <span className={`badge ${z.drainageClass === 'waterlogging_prone' ? 'CRITICAL' : z.drainageClass === 'imperfectly_drained' ? 'WARNING' : 'OK'}`}>
                          {t(locale, `gis.terrain.drain.${z.drainageClass}`)}
                        </span>
                      ) : '—'}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      )}

      {tab === 'runs' && (
        <div>
          <div className="map-section-title">{t(locale, 'gis.terrain.datasets')}</div>
          {datasets.length === 0 ? (
            <p className="muted">{t(locale, 'gis.terrain.noDatasets')}</p>
          ) : (
            <div className="map-history-list">
              {datasets.map((ds) => (
                <div key={ds.id} className="hyd-row">
                  <div>
                    <strong>{ds.code}</strong> — {ds.name}
                    <div className="meta">{ds.sourceProvider} · {ds.format} · {ds.resolutionM ? `${ds.resolutionM} m` : '—'}</div>
                  </div>
                  <span className="badge OK">{ds.status}</span>
                </div>
              ))}
            </div>
          )}

          <div className="map-section-title" style={{ marginTop: 10 }}>{t(locale, 'gis.terrain.runs')}</div>
          {runs.length === 0 ? (
            <p className="muted">{t(locale, 'gis.terrain.noRuns')}</p>
          ) : (
            <div className="map-history-list">
              {runs.map((r) => (
                <div key={r.id} className="hyd-row">
                  <div>
                    <span className={`badge ${r.status === 'completed' ? 'OK' : r.status === 'failed' ? 'CRITICAL' : 'WARNING'}`}>
                      {t(locale, `gis.terrain.status.${r.status}`)}
                    </span>
                    <div className="meta">v{r.pipelineVersion} · #{r.attemptCount}/{r.maxAttempts}</div>
                    {r.errorDetail && <div className="error" style={{ fontSize: 10, padding: '2px 5px' }}>{r.errorDetail}</div>}
                  </div>
                  {canManage && r.status === 'failed' && (
                    <button type="button" className="map-btn" disabled={busy} onClick={() => void handleRetry(r.id)}>
                      {t(locale, 'gis.terrain.retryBtn')}
                    </button>
                  )}
                </div>
              ))}
            </div>
          )}
        </div>
      )}

      {tab === 'manage' && canManage && (
        <div className="map-form-grid" style={{ gap: 10 }}>
          <div className="hyd-subform">
            <div className="map-section-title">{t(locale, 'gis.terrain.queueRun')}</div>
            <select value={effectiveDsId} onChange={(e) => setSelectedDatasetId(e.target.value)}>
              <option value="">{t(locale, 'gis.terrain.selectDataset')}</option>
              {datasets.map((ds) => <option key={ds.id} value={ds.id}>{ds.code} — {ds.name}</option>)}
            </select>
            <button type="button" className="primary" disabled={busy || !effectiveDsId} onClick={() => void handleQueueRun()}>
              {t(locale, 'gis.terrain.queueRun')}
            </button>
          </div>

          <form className="hyd-subform" onSubmit={(e) => void handleUpload(e)}>
            <div className="map-section-title">{t(locale, 'gis.terrain.uploadTitle')}</div>
            <input type="file" accept=".asc,.txt,.csv" onChange={(e) => setDemFile(e.target.files?.[0] ?? null)} />
            <input placeholder={t(locale, 'gis.hydraulics.code')} value={demCode} onChange={(e) => setDemCode(e.target.value)} />
            <input placeholder={t(locale, 'gis.hydraulics.name')} value={demName} onChange={(e) => setDemName(e.target.value)} />
            <select value={demProvider} onChange={(e) => setDemProvider(e.target.value)}>
              {TERRAIN_PROVIDERS.map((p) => <option key={p} value={p}>{p}</option>)}
            </select>
            <button type="submit" className="primary" disabled={busy || !demFile || !demCode.trim() || !demName.trim()}>
              {t(locale, 'gis.terrain.uploadBtn')}
            </button>
          </form>

          <form className="hyd-subform" onSubmit={(e) => void handleRegisterExternal(e)}>
            <div className="map-section-title">{t(locale, 'gis.terrain.externalTitle')}</div>
            <input placeholder={t(locale, 'gis.hydraulics.code')} value={extCode} onChange={(e) => setExtCode(e.target.value)} />
            <input placeholder={t(locale, 'gis.hydraulics.name')} value={extName} onChange={(e) => setExtName(e.target.value)} />
            <select value={extProvider} onChange={(e) => setExtProvider(e.target.value)}>
              {TERRAIN_PROVIDERS.map((p) => <option key={p} value={p}>{p}</option>)}
            </select>
            <input placeholder={t(locale, 'gis.terrain.tileUrl')} value={extTileUrl} onChange={(e) => setExtTileUrl(e.target.value)} />
            <button type="submit" className="primary" disabled={busy || !extCode.trim() || !extName.trim()}>
              {t(locale, 'common.save')}
            </button>
          </form>
        </div>
      )}
    </div>
  )
}
