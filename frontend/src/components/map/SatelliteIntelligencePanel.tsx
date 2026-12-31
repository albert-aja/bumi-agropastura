import { fmtFixed } from '../../lib/locale'
import { useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { Cloud, CloudOff, CloudSun, Leaf, Satellite } from 'lucide-react'
import { formatEnumLabel } from '../../lib/format'
import { SegmentedTabs, CardTable } from '../ui'
import { PanelHead, StatTile } from './panelUi'
import type {
  FarmSatelliteSummary,
  SatelliteComparison,
  SatelliteObservation,
  SpatialProcessingRun,
  VegetationIndexResult,
} from '../../types/api'
import type { SatelliteChoroplethMetric } from './mapGeometry'

interface SatelliteIntelligencePanelProps {
  locale: Locale
  farmId: string
  canManage: boolean
  summary: FarmSatelliteSummary | null
  observations: SatelliteObservation[]
  runs: SpatialProcessingRun[]
  comparison: SatelliteComparison | null
  metric: SatelliteChoroplethMetric
  selectedDate: string
  loading: boolean
  onClose: () => void
  onChangeMetric: (m: SatelliteChoroplethMetric) => void
  onChangeDate: (date: string) => void
  onCompare: (dateA: string, dateB: string) => void
  onFocusZone: (z: VegetationIndexResult) => void
  onMutated: () => void
}

const METRICS: SatelliteChoroplethMetric[] = [
  'none', 'ndvi', 'ndwi', 'evi', 'quality', 'ndvi_delta',
]

export default function SatelliteIntelligencePanel(props: SatelliteIntelligencePanelProps) {
  const { locale, farmId, canManage, summary, observations, runs, comparison, metric, selectedDate } = props
  const [tab, setTab] = useState<'indices' | 'compare' | 'manage'>('indices')
  const avail = summary?.availableDates ?? []
  const [dateA, setDateA] = useState(avail[avail.length - 1] ?? '')
  const [dateB, setDateB] = useState(avail[0] ?? '')

  // Upload scene state
  const [file, setFile] = useState<File | null>(null)
  const [sceneId, setSceneId] = useState('')
  const [obsDate, setObsDate] = useState('2026-03-05')
  const [cloudPct, setCloudPct] = useState('15')
  const [selectedObsId, setSelectedObsId] = useState('')
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState('')
  const [notice, setNotice] = useState('')

  const effObsId = selectedObsId || observations[0]?.id || ''
  const effDateA = dateA || avail[avail.length - 1] || ''
  const effDateB = dateB || avail[0] || ''

  const handleUpload = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!file || !sceneId.trim() || !obsDate) return
    setBusy(true); setErr(''); setNotice('')
    try {
      const obs = await api.gisUploadSatelliteBands(
        farmId, file, sceneId.trim(), obsDate, 'sentinel_2a', cloudPct ? Number(cloudPct) : undefined,
      )
      setSelectedObsId(obs.id)
      setFile(null); setSceneId('')
      setNotice(t(locale, 'gis.sat.uploadedMsg'))
      props.onMutated()
    } catch (ex) {
      setErr(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setBusy(false)
    }
  }

  const handleQueueRun = async () => {
    if (!effObsId) return
    setBusy(true); setErr(''); setNotice('')
    try {
      const key = typeof crypto !== 'undefined' && 'randomUUID' in crypto ? crypto.randomUUID() : `sat-${Date.now()}`
      await api.gisQueueSatelliteRun(farmId, key, { observationId: effObsId })
      setNotice(t(locale, 'gis.sat.queuedMsg'))
      props.onMutated()
    } catch (ex) {
      setErr(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setBusy(false)
    }
  }

  const handleRetryRun = async (runId: string) => {
    setBusy(true); setErr(''); setNotice('')
    try {
      await api.gisRetrySatelliteRun(farmId, runId)
      setNotice(t(locale, 'gis.sat.queuedMsg'))
      props.onMutated()
    } catch (ex) {
      setErr(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setBusy(false)
    }
  }

  const handleCreateObservation = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!sceneId.trim() || !obsDate) return
    setBusy(true); setErr(''); setNotice('')
    try {
      const obs = await api.gisCreateSatelliteObservation(farmId, {
        sceneId: sceneId.trim(),
        observationDate: obsDate,
        satellite: 'sentinel_2a',
        cloudCoverPct: cloudPct ? Number(cloudPct) : undefined,
      })
      setSelectedObsId(obs.id)
      setSceneId('')
      setNotice(t(locale, 'gis.sat.uploadedMsg'))
      props.onMutated()
    } catch (ex) {
      setErr(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="map-drawer-card">
      <PanelHead icon={Satellite} title={t(locale, 'gis.sat.title')} locale={locale} onClose={props.onClose} />

      <SegmentedTabs
        label={t(locale, 'gis.sat.title')}
        value={tab}
        onChange={setTab}
        tabs={[
          { id: 'indices', label: t(locale, 'gis.sat.tabIndices') },
          { id: 'compare', label: t(locale, 'gis.sat.tabCompare') },
          { id: 'manage', label: t(locale, 'gis.sat.tabManage') },
        ]}
      />

      <div className="warn text-[0.75rem] [padding:6px_8px] [margin:0_0_8px]">
        {t(locale, 'gis.sat.disclaimer')}
      </div>

      {props.loading && <p className="muted">{t(locale, 'common.loading')}</p>}
      {err && <div className="error">{err}</div>}
      {notice && <div className="map-notice">{notice}</div>}

      {tab === 'indices' && (
        <div>
          <div className="map-form-grid">
            <label>
              {t(locale, 'gis.sat.metricLabel')}
              <select value={metric} onChange={(e) => props.onChangeMetric(e.target.value as SatelliteChoroplethMetric)}>
                {METRICS.map((m) => (
                  <option key={m} value={m}>{t(locale, `gis.sat.metric.${m}`)}</option>
                ))}
              </select>
            </label>
            {avail.length > 0 && (
              <label>
                {t(locale, 'gis.sat.dateLabel')}
                <select value={selectedDate || summary?.observationDate || ''} onChange={(e) => props.onChangeDate(e.target.value)}>
                  {avail.map((d) => <option key={d} value={d}>{d}</option>)}
                </select>
              </label>
            )}
          </div>

          {summary?.sceneId && (
            <div className="muted text-[0.75rem] [margin:6px_0]">
              <strong>{summary.sceneId}</strong>
              {summary.observationDate && (
                <div className="tabular-nums">
                  {t(locale, 'gis.sat.sceneDate', { date: summary.observationDate })}
                </div>
              )}
              <div className="tabular-nums">
                {t(locale, 'gis.sat.sceneMeta', {
                  sat: formatEnumLabel(summary.satellite, locale),
                  cloud: summary.cloudCoverPct ?? '—',
                  res: summary.resolutionM ?? 10,
                })}
              </div>
            </div>
          )}

          <div className="map-stat-grid">
            <StatTile icon={CloudSun} tone="ok" label={t(locale, 'gis.sat.validCount')} value={summary ? summary.validZones : '—'} />
            <StatTile icon={Cloud} tone="warn" label={t(locale, 'gis.sat.partialCount')} value={summary ? summary.partialCloudZones : '—'} />
            <StatTile icon={CloudOff} label={t(locale, 'gis.sat.unavailCount')} value={summary ? summary.unavailableZones : '—'} />
            <StatTile icon={Leaf} label="NDVI" value={summary?.meanNdvi != null ? fmtFixed(summary.meanNdvi, locale, 2) : '—'} />
          </div>

          {!summary || summary.zones.length === 0 ? (
            <p className="muted mt-[8px]">{t(locale, 'gis.sat.noData')}</p>
          ) : (
            <>
              <div className="overflow-x-auto">
              <CardTable className="hyd-table mt-[8px]">
                <thead>
                  <tr>
                    <th>{t(locale, 'gis.sat.colZone')}</th>
                    <th>{t(locale, 'gis.sat.colQuality')}</th>
                    <th>NDVI</th>
                    <th>NDWI</th>
                    <th>EVI</th>
                    <th>{t(locale, 'gis.sat.colFCover')}</th>
                  </tr>
                </thead>
                <tbody>
                  {summary.zones.map((z) => {
                    const isSkipped = z.observationQuality === 'cloudy_masked'
                      || z.observationQuality === 'missing'
                      || z.observationQuality === 'out_of_footprint'
                    const handleRetryRun = async (runId: string) => {
    setBusy(true); setErr(''); setNotice('')
    try {
      await api.gisRetrySatelliteRun(farmId, runId)
      setNotice(t(locale, 'gis.sat.queuedMsg'))
      props.onMutated()
    } catch (ex) {
      setErr(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setBusy(false)
    }
  }

  const handleCreateObservation = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!sceneId.trim() || !obsDate) return
    setBusy(true); setErr(''); setNotice('')
    try {
      const obs = await api.gisCreateSatelliteObservation(farmId, {
        sceneId: sceneId.trim(),
        observationDate: obsDate,
        satellite: 'sentinel_2a',
        cloudCoverPct: cloudPct ? Number(cloudPct) : undefined,
      })
      setSelectedObsId(obs.id)
      setSceneId('')
      setNotice(t(locale, 'gis.sat.uploadedMsg'))
      props.onMutated()
    } catch (ex) {
      setErr(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setBusy(false)
    }
  }

  return (
                    <tr className="[cursor:pointer]" key={z.zoneId} onClick={() => props.onFocusZone(z)}>
                      <td><strong>{z.code ?? z.zoneId.slice(0, 8)}</strong></td>
                      <td>
                        <span className={`badge ${z.observationQuality === 'valid' ? 'OK' : z.observationQuality === 'partial_cloud' ? 'WARNING' : 'OPEN'}`}>
                          {t(locale, `gis.sat.quality.${z.observationQuality}`)}
                          {isSkipped ? ` · ${t(locale, 'gis.sat.skippedBadge')}` : ''}
                        </span>
                      </td>
                      <td className="tabular-nums">{isSkipped || z.ndviMean === null ? '—' : fmtFixed(z.ndviMean, locale, 2)}</td>
                      <td className="tabular-nums">{isSkipped || z.ndwiMean === null ? '—' : fmtFixed(z.ndwiMean, locale, 2)}</td>
                      <td className="tabular-nums">{isSkipped || z.eviMean === null ? '—' : fmtFixed(z.eviMean, locale, 2)}</td>
                      <td className="tabular-nums">{isSkipped || z.suggestedFCover === null ? '—' : fmtFixed(z.suggestedFCover, locale, 2)}</td>
                    </tr>
                    )
                  })}
                </tbody>
              </CardTable>
              </div>
              {summary.unavailableZones > 0 && (
                <p className="muted text-[0.75rem] [margin:4px_0_0]">{t(locale, 'gis.sat.cloudSkippedNote')}</p>
              )}
              <p className="muted text-[0.75rem] [margin:4px_0_0]">{t(locale, 'gis.sat.fCoverHint')}</p>
            </>
          )}
        </div>
      )}

      {tab === 'compare' && (
        <div>
          <div className="map-form-grid">
            <label>
              {t(locale, 'gis.sat.dateA')}
              <select value={effDateA} onChange={(e) => setDateA(e.target.value)}>
                {avail.map((d) => <option key={d} value={d}>{d}</option>)}
              </select>
            </label>
            <label>
              {t(locale, 'gis.sat.dateB')}
              <select value={effDateB} onChange={(e) => setDateB(e.target.value)}>
                {avail.map((d) => <option key={d} value={d}>{d}</option>)}
              </select>
            </label>
            <button
              type="button"
              className="primary"
              disabled={!effDateA || !effDateB}
              onClick={() => {
                props.onCompare(effDateA, effDateB)
                props.onChangeMetric('ndvi_delta')
              }}
            >
              {t(locale, 'gis.sat.compareBtn')}
            </button>
          </div>

          {comparison && (
            <>
              <div className="muted text-[0.75rem] [margin:8px_0_4px]">
                {t(locale, 'gis.sat.compareSummary', {
                  comp: comparison.comparableZones,
                  total: comparison.totalZones,
                })}
              </div>
              <CardTable className="hyd-table">
                <thead>
                  <tr>
                    <th>{t(locale, 'gis.sat.colZone')}</th>
                    <th>A</th>
                    <th>B</th>
                    <th>ΔNDVI</th>
                    <th>ΔNDWI</th>
                  </tr>
                </thead>
                <tbody>
                  {comparison.zones.map((d) => (
                    <tr key={d.zoneId}>
                      <td><strong>{d.code ?? d.zoneId.slice(0, 8)}</strong></td>
                      <td>{d.ndviA !== null ? fmtFixed(d.ndviA, locale, 2) : '—'}</td>
                      <td>{d.ndviB !== null ? fmtFixed(d.ndviB, locale, 2) : '—'}</td>
                      <td>
                        {d.comparable && d.ndviDelta !== null ? (
                          <span className={`badge ${d.ndviDelta >= 0 ? 'OK' : 'WARNING'}`}>
                            {d.ndviDelta >= 0 ? '+' : ''}{fmtFixed(d.ndviDelta, locale, 2)}
                          </span>
                        ) : (
                          <span className="muted" title={t(locale, 'gis.sat.notComparable')}>—</span>
                        )}
                      </td>
                      <td>{d.ndwiDelta !== null ? `${d.ndwiDelta >= 0 ? '+' : ''}${fmtFixed(d.ndwiDelta, locale, 2)}` : '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </CardTable>
            </>
          )}
        </div>
      )}

      {tab === 'manage' && (
        <div className="map-form-grid gap-[10px]">
          <div className="map-section-title">{t(locale, 'gis.sat.scenes')}</div>
          {observations.length === 0 ? (
            <p className="muted">{t(locale, 'gis.sat.noScenes')}</p>
          ) : (
            <div className="map-history-list max-h-[160px] [overflow-y:auto]">
              {observations.map((o) => (
                <div key={o.id} className="hyd-row">
                  <div>
                    <strong>{o.observationDate}</strong> · {formatEnumLabel(o.satellite, locale)}
                    <div className="meta">{o.sceneId} · {o.cloudCoverPct ?? '—'}%</div>
                  </div>
                  <span className={`badge ${o.processingStatus === 'processed' ? 'OK' : o.processingStatus === 'failed' ? 'CRITICAL' : 'OPEN'}`}>
                    {formatEnumLabel(o.processingStatus, locale)}
                  </span>
                </div>
              ))}
            </div>
          )}

          {canManage && (
            <>
              <div className="hyd-subform">
                <div className="map-section-title">{t(locale, 'gis.sat.queueRun')}</div>
                <select value={effObsId} onChange={(e) => setSelectedObsId(e.target.value)}>
                  {observations.map((o) => <option key={o.id} value={o.id}>{o.observationDate} — {o.sceneId}</option>)}
                </select>
                <button type="button" className="primary" disabled={busy || !effObsId} onClick={() => void handleQueueRun()}>
                  {t(locale, 'gis.sat.queueRun')}
                </button>
              </div>

              <form className="hyd-subform" onSubmit={(e) => void handleUpload(e)}>
                <div className="map-section-title">{t(locale, 'gis.sat.uploadTitle')}</div>
                <div className="muted text-[0.75rem]">{t(locale, 'gis.sat.uploadHint')}</div>
                <input type="file" accept=".csv" onChange={(e) => setFile(e.target.files?.[0] ?? null)} />
                <input placeholder={t(locale, 'gis.sat.sceneId')} value={sceneId} onChange={(e) => setSceneId(e.target.value)} />
                <input type="date" value={obsDate} onChange={(e) => setObsDate(e.target.value)} />
                <input type="number" step="0.1" placeholder={t(locale, 'gis.sat.cloudPct')} value={cloudPct} onChange={(e) => setCloudPct(e.target.value)} />
                <button type="submit" className="primary" disabled={busy || !file || !sceneId.trim() || !obsDate}>
                  {t(locale, 'gis.sat.uploadBtn')}
                </button>
                <button type="button" disabled={busy || !sceneId.trim() || !obsDate} onClick={(e) => void handleCreateObservation(e)}>
                  {t(locale, 'gis.sat.registerBtn')}
                </button>
              </form>
            </>
          )}

          {runs.length > 0 && (
            <div>
              <div className="map-section-title">{t(locale, 'gis.sat.runs')}</div>
              <div className="map-history-list">
                {runs.map((r) => (
                  <div key={r.id} className="hyd-row">
                    <span className={`badge ${r.status === 'completed' ? 'OK' : r.status === 'failed' ? 'CRITICAL' : 'WARNING'}`}>{formatEnumLabel(r.status, locale)}</span>
                    <span className="meta">v{r.pipelineVersion} · #{r.attemptCount}/{r.maxAttempts}</span>
                    {canManage && r.status === 'failed' && (
                      <button type="button" disabled={busy} onClick={() => void handleRetryRun(r.id)}>
                        {t(locale, 'gis.sat.retryBtn')}
                      </button>
                    )}
                  </div>
                ))}
              </div>
            </div>
          )}
        </div>
      )}
    </div>
  )
}
