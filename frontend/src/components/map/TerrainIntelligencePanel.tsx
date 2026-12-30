import { fmtFixed } from '../../lib/locale'
import { useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { Droplets, Grid3x3, Mountain, MoveVertical, TrendingUp } from 'lucide-react'
import { formatEnumLabel } from '../../lib/format'
import { SegmentedTabs, CardTable } from '../ui'
import { PanelHead, StatTile } from './panelUi'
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
  selectedRunId?: string
  metric: TerrainChoroplethMetric
  loading: boolean
  onClose: () => void
  onChangeMetric: (m: TerrainChoroplethMetric) => void
  onChangeRun?: (runId: string) => void
  onFocusZone: (stat: ZoneTerrainStat) => void
  onMutated: () => void
}

const METRICS: TerrainChoroplethMetric[] = [
  'none', 'elevation', 'slope', 'aspect', 'twi', 'drainage', 'runoff_risk',
]

export default function TerrainIntelligencePanel(props: TerrainIntelligencePanelProps) {
  const { locale, farmId, canManage, summary, datasets, runs, metric, selectedRunId = '' } = props
  const [tab, setTab] = useState<'overview' | 'runs' | 'manage'>('overview')
  const completedRuns = runs.filter((r) => r.status === 'succeeded' || r.status === 'completed')
  const datasetNameById = new Map(datasets.map((d) => [d.id, d.name || d.code]))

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
      <PanelHead icon={Mountain} title={t(locale, 'gis.terrain.title')} locale={locale} onClose={props.onClose} />

      <SegmentedTabs
        label={t(locale, 'gis.terrain.title')}
        value={tab}
        onChange={setTab}
        tabs={[
          { id: 'overview', label: t(locale, 'gis.terrain.tabOverview') },
          { id: 'runs', label: t(locale, 'gis.terrain.tabRuns') },
          ...(canManage ? [{ id: 'manage' as const, label: t(locale, 'gis.terrain.tabManage') }] : []),
        ]}
      />

      {props.loading && <p className="muted">{t(locale, 'common.loading')}</p>}
      {err && <div className="error">{err}</div>}
      {notice && <div className="map-notice">{notice}</div>}

      {tab === 'overview' && (
        <div>
          <div className="map-form-grid">
            <label>
              {t(locale, 'gis.terrain.metricLabel')}
              <select value={metric} onChange={(e) => props.onChangeMetric(e.target.value as TerrainChoroplethMetric)}>
                {METRICS.map((m) => (
                  <option key={m} value={m}>{t(locale, `gis.terrain.metric.${m}`)}</option>
                ))}
              </select>
            </label>
            {completedRuns.length > 0 && props.onChangeRun && (
              <label>
                {t(locale, 'gis.terrain.runLabel')}
                <select value={selectedRunId} onChange={(e) => props.onChangeRun?.(e.target.value)}>
                  <option value="">{t(locale, 'gis.terrain.latestRun')}</option>
                  {completedRuns.map((r) => {
                    const dsId = r.sourceDatasetId ?? ''
                    const dsLabel = datasetNameById.get(dsId) ?? r.id.slice(0, 8)
                    const dateLabel = (r.finishedAt ?? r.createdAt ?? '').slice(0, 10)
                    return (
                      <option key={r.id} value={r.id}>
                        {t(locale, 'gis.terrain.runMeta', { dataset: dsLabel, date: dateLabel })}
                      </option>
                    )
                  })}
                </select>
              </label>
            )}
          </div>

          <p className="muted text-[0.75rem] [margin:6px_0]">{t(locale, 'gis.terrain.disclaimer')}</p>

          <div className="map-stat-grid">
            <StatTile icon={Grid3x3} label={t(locale, 'gis.terrain.analyzed')} value={summary ? `${summary.analyzedZones} / ${summary.totalZones}` : '—'} />
            <StatTile
              icon={MoveVertical}
              label={t(locale, 'gis.terrain.elevRange')}
              value={summary?.elevationMinM != null && summary.elevationMaxM != null
                ? `${Math.round(summary.elevationMinM)}–${Math.round(summary.elevationMaxM)} m`
                : '—'}
            />
            <StatTile icon={TrendingUp} label={t(locale, 'gis.terrain.meanSlope')} value={summary?.slopeMeanDeg != null ? `${fmtFixed(summary.slopeMeanDeg, locale, 1)}°` : '—'} />
            <StatTile icon={Droplets} tone="water" label={t(locale, 'gis.terrain.waterlogging')} value={summary ? summary.waterloggingProneZoneIds.length : '—'} />
          </div>

          {!summary || summary.zones.length === 0 ? (
            <p className="muted mt-[8px]">{t(locale, 'gis.terrain.noStats')}</p>
          ) : (
            <div className="overflow-x-auto">
            <CardTable className="hyd-table mt-[8px]">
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
                  <tr className="[cursor:pointer]" key={z.zoneId} onClick={() => props.onFocusZone(z)}>
                    <td><strong>{z.code ?? z.zoneId.slice(0, 8)}</strong></td>
                    <td>{z.elevationMeanM !== null ? fmtFixed(z.elevationMeanM, locale, 1) : '—'}</td>
                    <td>
                      {z.slopeMeanDeg !== null ? `${fmtFixed(z.slopeMeanDeg, locale, 1)}°` : '—'}
                      {z.slopeClass && <div className="muted text-[0.75rem]">{t(locale, `gis.terrain.slope.${z.slopeClass}`)}</div>}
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
            </CardTable>
            </div>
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
                    <div className="meta">{formatEnumLabel(ds.sourceProvider, locale)} · {formatEnumLabel(ds.format, locale)} · {ds.resolutionM ? `${ds.resolutionM} m` : '—'}</div>
                  </div>
                  <span className="badge OK">{formatEnumLabel(ds.status, locale)}</span>
                </div>
              ))}
            </div>
          )}

          <div className="map-section-title mt-[10px]">{t(locale, 'gis.terrain.runs')}</div>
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
                    {r.errorDetail && <div className="error text-[0.75rem] [padding:2px_5px]">{r.errorDetail}</div>}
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
        <div className="map-form-grid gap-[10px]">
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
              {TERRAIN_PROVIDERS.map((p) => <option key={p} value={p}>{formatEnumLabel(p, locale)}</option>)}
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
              {TERRAIN_PROVIDERS.map((p) => <option key={p} value={p}>{formatEnumLabel(p, locale)}</option>)}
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
