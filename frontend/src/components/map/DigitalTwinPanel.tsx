import { useState } from 'react'
import { t, type Locale } from '../../i18n'
import DigitalTwinBenchmarkTable from './DigitalTwinBenchmarkTable'
import type {
  DigitalTwinBenchmark,
  DigitalTwinComparison,
  DigitalTwinState,
  DigitalTwinTimeline,
  DigitalTwinZone,
} from '../../types/api'

interface DigitalTwinPanelProps {
  locale: Locale
  state: DigitalTwinState | null
  timeline: DigitalTwinTimeline | null
  comparison: DigitalTwinComparison | null
  asOfDate: string
  overlayActive: boolean
  loading: boolean
  onClose: () => void
  onChangeAsOf: (date: string) => void
  onToggleOverlay: (active: boolean) => void
  onCompare: (dateA: string, dateB: string) => void
  onFocusZone: (zone: DigitalTwinZone) => void
  onOpenFlora: (zoneId: string) => void
  /** Same-organization farm benchmark at the as-of date; null until loaded. */
  benchmark?: DigitalTwinBenchmark | null
  /** Called with the as-of date ('' = let the server resolve it) when the Benchmark tab needs data. */
  onLoadBenchmark?: (asOf: string) => void
  initialTab?: TwinTab
}

type TwinTab = 'state' | 'timeline' | 'compare' | 'benchmark'

export default function DigitalTwinPanel(props: DigitalTwinPanelProps) {
  const { locale, state, timeline, comparison, asOfDate, overlayActive } = props
  const [tab, setTab] = useState<TwinTab>(props.initialTab ?? 'state')
  const benchmark = props.benchmark ?? null
  const effAsOf = asOfDate || state?.asOfDate || ''
  const openBenchmark = () => {
    setTab('benchmark')
    if (!benchmark || (effAsOf && benchmark.asOfDate !== effAsOf)) props.onLoadBenchmark?.(effAsOf)
  }
  const avail = timeline?.availableDates ?? []
  const [dateA, setDateA] = useState(avail[avail.length - 1] ?? '')
  const [dateB, setDateB] = useState(avail[0] ?? '')

  const effDateA = dateA || avail[avail.length - 1] || ''
  const effDateB = dateB || avail[0] || ''

  return (
    <div className="map-drawer-card">
      <div className="map-drawer-head">
        <strong>{t(locale, 'gis.twin.title')}</strong>
        <button type="button" className="map-btn" onClick={props.onClose} aria-label={t(locale, 'common.close')}>
          ×
        </button>
      </div>

      <div className="tabs" style={{ marginBottom: 8 }}>
        <button type="button" className={tab === 'state' ? 'on' : ''} onClick={() => setTab('state')}>
          {t(locale, 'gis.twin.tabState')}
        </button>
        <button type="button" className={tab === 'timeline' ? 'on' : ''} onClick={() => setTab('timeline')}>
          {t(locale, 'gis.twin.tabTimeline')}
        </button>
        <button type="button" className={tab === 'compare' ? 'on' : ''} onClick={() => setTab('compare')}>
          {t(locale, 'gis.twin.tabCompare')}
        </button>
        <button type="button" className={tab === 'benchmark' ? 'on' : ''} onClick={openBenchmark}>
          {t(locale, 'gis.twin.tabBenchmark')}
        </button>
      </div>

      <div className="warn" style={{ fontSize: 11, padding: '6px 8px', margin: '0 0 8px' }}>
        {t(locale, 'gis.twin.disclaimer')}
      </div>

      {props.loading && <p className="muted">{t(locale, 'common.loading')}</p>}

      {tab === 'state' && (
        <div>
          <div className="map-form-grid">
            <label>
              {t(locale, 'gis.twin.asOf')}
              <input
                type="date"
                value={asOfDate || state?.asOfDate || ''}
                onChange={(e) => props.onChangeAsOf(e.target.value)}
              />
            </label>
            <label className="map-inline-check">
              <input
                type="checkbox"
                checked={overlayActive}
                onChange={(e) => props.onToggleOverlay(e.target.checked)}
              />
              <span>{t(locale, 'gis.twin.overlay')}</span>
            </label>
          </div>

          {state && (
            <>
              <div className="hyd-pills" style={{ marginTop: 8 }}>
                <span className="metric"><strong>{state.mappedZones}/{state.totalZones}</strong> <span className="muted">{t(locale, 'gis.twin.kpi.mapped')}</span></span>
                <span className="metric"><strong>{state.connectedZones}/{state.totalZones}</strong> <span className="muted">{t(locale, 'gis.twin.kpi.connected')}</span></span>
                <span className="metric"><strong>{state.zonesWithFlora}/{state.totalZones}</strong> <span className="muted">{t(locale, 'gis.twin.kpi.flora')}</span></span>
                <span className="metric"><strong>{state.zonesWithValidSatellite}/{state.totalZones}</strong> <span className="muted">{t(locale, 'gis.twin.kpi.satellite')}</span></span>
                <span className="metric"><strong>{state.totalActiveAlerts}</strong> <span className="muted">{t(locale, 'gis.twin.kpi.alerts')}</span></span>
                <span className="metric"><strong>{state.totalAttachedDevices}</strong> <span className="muted">{t(locale, 'gis.twin.kpi.devices')}</span></span>
              </div>

              <div className="map-section-title" style={{ marginTop: 10 }}>
                {t(locale, 'gis.twin.insights', { count: state.insights.length })}
              </div>
              {state.insights.length === 0 ? (
                <p className="muted" style={{ margin: '4px 0' }}>{t(locale, 'gis.twin.noInsights')}</p>
              ) : (
                <div className="map-history-list" style={{ maxHeight: 150, overflowY: 'auto' }}>
                  {state.insights.map((ins, idx) => (
                    <div key={`${ins.code}-${ins.zoneId}-${idx}`} className="hyd-row">
                      <div>
                        <span className={`badge ${ins.severity}`} style={{ fontSize: 10 }}>{ins.severity}</span>
                        <strong>{ins.zoneCode ?? ''}</strong>
                        <div className="meta">{t(locale, `gis.twin.insight.${ins.code}`)} · {ins.domain}</div>
                      </div>
                    </div>
                  ))}
                </div>
              )}

              <div className="map-section-title" style={{ marginTop: 10 }}>{t(locale, 'gis.twin.zones')}</div>
              <table className="hyd-table">
                <thead>
                  <tr>
                    <th>{t(locale, 'gis.twin.colZone')}</th>
                    <th>{t(locale, 'gis.twin.colCond')}</th>
                    <th>{t(locale, 'gis.twin.colCrop')}</th>
                    <th>{t(locale, 'gis.twin.colFlora')}</th>
                    <th>{t(locale, 'gis.twin.colSat')}</th>
                    <th>{t(locale, 'gis.twin.colIot')}</th>
                  </tr>
                </thead>
                <tbody>
                  {state.zones.map((z) => (
                    <tr key={z.zoneId} onClick={() => props.onFocusZone(z)} style={{ cursor: 'pointer' }}>
                      <td>
                        <strong>{z.code}</strong>
                        <div>
                          <button
                            type="button"
                            className="map-link-btn"
                            onClick={(e) => {
                              e.stopPropagation()
                              props.onOpenFlora(z.zoneId)
                            }}
                          >
                            {t(locale, 'gis.inspector.openFlora')}
                          </button>
                        </div>
                      </td>
                      <td>
                        <span className={`badge ${z.conditionBand === 'optimal' ? 'OK' : z.conditionBand === 'attention' ? 'CRITICAL' : z.conditionBand === 'watch' ? 'WARNING' : 'OPEN'}`}>
                          {t(locale, `gis.twin.band.${z.conditionBand}`)}
                        </span>
                      </td>
                      <td>{z.cropCode ?? '—'}</td>
                      <td>{z.waterStatus ?? '—'}</td>
                      <td>{z.ndviMean !== null ? z.ndviMean.toFixed(2) : '—'}</td>
                      <td>{z.attachedDeviceCount}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </>
          )}
        </div>
      )}

      {tab === 'timeline' && (
        <div>
          <p className="muted" style={{ fontSize: 11, margin: '0 0 6px' }}>{t(locale, 'gis.twin.timelineHint')}</p>
          {!timeline || timeline.events.length === 0 ? (
            <p className="muted">{t(locale, 'gis.twin.noTimeline')}</p>
          ) : (
            <div className="map-history-list" style={{ maxHeight: 340, overflowY: 'auto' }}>
              {timeline.events.map((ev, idx) => (
                <button
                  key={`${ev.eventDate}-${ev.category}-${ev.subjectCode}-${idx}`}
                  type="button"
                  className={`map-history-item${ev.eventDate === (asOfDate || state?.asOfDate) ? ' on' : ''}`}
                  onClick={() => {
                    props.onChangeAsOf(ev.eventDate)
                    setTab('state')
                  }}
                >
                  <div>
                    <strong>{ev.eventDate}</strong> · <span className="badge flag" style={{ fontSize: 10 }}>{ev.category}</span>
                    {ev.subjectCode}
                  </div>
                  <div className="meta">{ev.eventCode}{ev.detail ? ` — ${ev.detail}` : ''}</div>
                </button>
              ))}
            </div>
          )}
        </div>
      )}

      {tab === 'compare' && (
        <div>
          <div className="map-form-grid">
            <label>
              {t(locale, 'gis.twin.dateA')}
              <input type="date" value={effDateA} onChange={(e) => setDateA(e.target.value)} />
            </label>
            <label>
              {t(locale, 'gis.twin.dateB')}
              <input type="date" value={effDateB} onChange={(e) => setDateB(e.target.value)} />
            </label>
            <button
              type="button"
              className="primary"
              disabled={!effDateA || !effDateB}
              onClick={() => props.onCompare(effDateA, effDateB)}
            >
              {t(locale, 'gis.twin.compareBtn')}
            </button>
          </div>

          {comparison && (
            <>
              <div className="muted" style={{ fontSize: 11, margin: '8px 0 4px' }}>
                {t(locale, 'gis.twin.geomChanged', { count: comparison.geometryChangedZones })}
              </div>
              <table className="hyd-table">
                <thead>
                  <tr>
                    <th>{t(locale, 'gis.twin.colZone')}</th>
                    <th>{t(locale, 'gis.twin.colGeom')}</th>
                    <th>{t(locale, 'gis.twin.colStage')}</th>
                    <th>{t(locale, 'gis.twin.colCloseDelta')}</th>
                    <th>{t(locale, 'gis.twin.colNdviDelta')}</th>
                  </tr>
                </thead>
                <tbody>
                  {comparison.zones.map((d) => (
                    <tr key={d.zoneId}>
                      <td><strong>{d.code}</strong></td>
                      <td>
                        <span className={`badge ${d.geometryChanged ? 'WARNING' : 'OK'}`}>
                          {t(locale, d.geometryChanged ? 'gis.twin.changed' : 'gis.twin.same')}
                        </span>
                      </td>
                      <td>{d.cropStageA ?? '—'} → {d.cropStageB ?? '—'}</td>
                      <td>{d.closingDeltaMm !== null ? `${d.closingDeltaMm >= 0 ? '+' : ''}${d.closingDeltaMm.toFixed(1)}` : '—'}</td>
                      <td>{d.ndviDelta !== null ? `${d.ndviDelta >= 0 ? '+' : ''}${d.ndviDelta.toFixed(2)}` : '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </>
          )}
        </div>
      )}

      {tab === 'benchmark' && (
        <div>
          <p className="muted" style={{ fontSize: 11, margin: '0 0 6px' }}>{t(locale, 'gis.twin.bench.hint')}</p>
          <div className="map-form-grid">
            <label>
              {t(locale, 'gis.twin.asOf')}
              <input
                type="date"
                value={effAsOf || benchmark?.asOfDate || ''}
                onChange={(e) => {
                  props.onChangeAsOf(e.target.value)
                  props.onLoadBenchmark?.(e.target.value)
                }}
              />
            </label>
            <button type="button" className="primary" onClick={() => props.onLoadBenchmark?.(effAsOf)}>
              {t(locale, 'gis.twin.bench.load')}
            </button>
          </div>
          {!benchmark ? (
            <p className="muted">{t(locale, 'gis.twin.bench.empty')}</p>
          ) : (
            <>
              {benchmark.farms.length <= 1 && (
                <p className="muted" style={{ fontSize: 11 }}>{t(locale, 'gis.twin.bench.onlyFarm')}</p>
              )}
              <DigitalTwinBenchmarkTable locale={locale} benchmark={benchmark} />
            </>
          )}
        </div>
      )}
    </div>
  )
}
