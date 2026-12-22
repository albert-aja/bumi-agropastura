import { useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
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

  return (
    <div className="map-drawer-card">
      <div className="map-drawer-head">
        <strong>{t(locale, 'gis.sat.title')}</strong>
        <button type="button" className="map-btn" onClick={props.onClose} aria-label={t(locale, 'common.close')}>
          ×
        </button>
      </div>

      <div className="tabs" style={{ marginBottom: 8 }}>
        <button type="button" className={tab === 'indices' ? 'on' : ''} onClick={() => setTab('indices')}>
          {t(locale, 'gis.sat.tabIndices')}
        </button>
        <button type="button" className={tab === 'compare' ? 'on' : ''} onClick={() => setTab('compare')}>
          {t(locale, 'gis.sat.tabCompare')}
        </button>
        <button type="button" className={tab === 'manage' ? 'on' : ''} onClick={() => setTab('manage')}>
          {t(locale, 'gis.sat.tabManage')}
        </button>
      </div>

      <div className="warn" style={{ fontSize: 11, padding: '6px 8px', margin: '0 0 8px' }}>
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
            <div className="muted" style={{ fontSize: 11, margin: '6px 0' }}>
              {summary.sceneId}
              <div>
                {t(locale, 'gis.sat.sceneMeta', {
                  sat: summary.satellite ?? '—',
                  cloud: summary.cloudCoverPct ?? '—',
                  res: summary.resolutionM ?? 10,
                })}
              </div>
            </div>
          )}

          <div className="hyd-pills">
            <span className="metric"><strong>{summary?.validZones ?? 0}</strong> <span className="muted">{t(locale, 'gis.sat.validCount')}</span></span>
            <span className="metric"><strong>{summary?.partialCloudZones ?? 0}</strong> <span className="muted">{t(locale, 'gis.sat.partialCount')}</span></span>
            <span className="metric"><strong>{summary?.unavailableZones ?? 0}</strong> <span className="muted">{t(locale, 'gis.sat.unavailCount')}</span></span>
            <span className="metric"><strong>{summary?.meanNdvi !== null && summary?.meanNdvi !== undefined ? summary.meanNdvi.toFixed(2) : '—'}</strong> <span className="muted">NDVI</span></span>
          </div>

          {!summary || summary.zones.length === 0 ? (
            <p className="muted" style={{ marginTop: 8 }}>{t(locale, 'gis.sat.noData')}</p>
          ) : (
            <>
              <table className="hyd-table" style={{ marginTop: 8 }}>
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
                  {summary.zones.map((z) => (
                    <tr key={z.zoneId} onClick={() => props.onFocusZone(z)} style={{ cursor: 'pointer' }}>
                      <td><strong>{z.code ?? z.zoneId.slice(0, 8)}</strong></td>
                      <td>
                        <span className={`badge ${z.observationQuality === 'valid' ? 'OK' : z.observationQuality === 'partial_cloud' ? 'WARNING' : 'OPEN'}`}>
                          {t(locale, `gis.sat.quality.${z.observationQuality}`)}
                        </span>
                      </td>
                      <td>{z.ndviMean !== null ? z.ndviMean.toFixed(2) : '—'}</td>
                      <td>{z.ndwiMean !== null ? z.ndwiMean.toFixed(2) : '—'}</td>
                      <td>{z.eviMean !== null ? z.eviMean.toFixed(2) : '—'}</td>
                      <td>{z.suggestedFCover !== null ? z.suggestedFCover.toFixed(2) : '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              <p className="muted" style={{ fontSize: 10, margin: '4px 0 0' }}>{t(locale, 'gis.sat.fCoverHint')}</p>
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
              <div className="muted" style={{ fontSize: 11, margin: '8px 0 4px' }}>
                {t(locale, 'gis.sat.compareSummary', {
                  comp: comparison.comparableZones,
                  total: comparison.totalZones,
                })}
              </div>
              <table className="hyd-table">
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
                      <td>{d.ndviA !== null ? d.ndviA.toFixed(2) : '—'}</td>
                      <td>{d.ndviB !== null ? d.ndviB.toFixed(2) : '—'}</td>
                      <td>
                        {d.comparable && d.ndviDelta !== null ? (
                          <span className={`badge ${d.ndviDelta >= 0 ? 'OK' : 'WARNING'}`}>
                            {d.ndviDelta >= 0 ? '+' : ''}{d.ndviDelta.toFixed(2)}
                          </span>
                        ) : (
                          <span className="muted" title={t(locale, 'gis.sat.notComparable')}>—</span>
                        )}
                      </td>
                      <td>{d.ndwiDelta !== null ? `${d.ndwiDelta >= 0 ? '+' : ''}${d.ndwiDelta.toFixed(2)}` : '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </>
          )}
        </div>
      )}

      {tab === 'manage' && (
        <div className="map-form-grid" style={{ gap: 10 }}>
          <div className="map-section-title">{t(locale, 'gis.sat.scenes')}</div>
          {observations.length === 0 ? (
            <p className="muted">{t(locale, 'gis.sat.noScenes')}</p>
          ) : (
            <div className="map-history-list" style={{ maxHeight: 160, overflowY: 'auto' }}>
              {observations.map((o) => (
                <div key={o.id} className="hyd-row">
                  <div>
                    <strong>{o.observationDate}</strong> · {o.satellite}
                    <div className="meta">{o.sceneId} · {o.cloudCoverPct ?? '—'}%</div>
                  </div>
                  <span className={`badge ${o.processingStatus === 'processed' ? 'OK' : o.processingStatus === 'failed' ? 'CRITICAL' : 'OPEN'}`}>
                    {o.processingStatus}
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
                <div className="muted" style={{ fontSize: 10 }}>{t(locale, 'gis.sat.uploadHint')}</div>
                <input type="file" accept=".csv" onChange={(e) => setFile(e.target.files?.[0] ?? null)} />
                <input placeholder={t(locale, 'gis.sat.sceneId')} value={sceneId} onChange={(e) => setSceneId(e.target.value)} />
                <input type="date" value={obsDate} onChange={(e) => setObsDate(e.target.value)} />
                <input type="number" step="0.1" placeholder={t(locale, 'gis.sat.cloudPct')} value={cloudPct} onChange={(e) => setCloudPct(e.target.value)} />
                <button type="submit" className="primary" disabled={busy || !file || !sceneId.trim() || !obsDate}>
                  {t(locale, 'gis.sat.uploadBtn')}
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
                    <span className={`badge ${r.status === 'completed' ? 'OK' : r.status === 'failed' ? 'CRITICAL' : 'WARNING'}`}>{r.status}</span>
                    <span className="meta">v{r.pipelineVersion} · #{r.attemptCount}/{r.maxAttempts}</span>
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
