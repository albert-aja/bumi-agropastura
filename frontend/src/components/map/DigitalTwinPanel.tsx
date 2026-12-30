import { fmtFixed } from '../../lib/locale'
import { useState } from 'react'
import { t, type Locale } from '../../i18n'
import { Bell, Boxes, Cpu, Leaf, Link2, MapPinned, Satellite } from 'lucide-react'
import { formatEnumLabel } from '../../lib/format'
import { SegmentedTabs, CardTable } from '../ui'
import { PanelHead, StatTile } from './panelUi'
import DigitalTwinBenchmarkTable from './DigitalTwinBenchmarkTable'
import type {
  DigitalTwinBenchmark,
  DigitalTwinComparison,
  DigitalTwinState,
  DigitalTwinTimeline,
  DigitalTwinZone,
} from '../../types/api'
import { TraceButton, Traceable } from '../TraceDrawer'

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
      <PanelHead icon={Boxes} title={t(locale, 'gis.twin.title')} locale={locale} onClose={props.onClose} />

      <SegmentedTabs
        label={t(locale, 'gis.twin.title')}
        value={tab}
        onChange={(id) => (id === 'benchmark' ? openBenchmark() : setTab(id))}
        tabs={[
          { id: 'state', label: t(locale, 'gis.twin.tabState') },
          { id: 'timeline', label: t(locale, 'gis.twin.tabTimeline') },
          { id: 'compare', label: t(locale, 'gis.twin.tabCompare') },
          { id: 'benchmark', label: t(locale, 'gis.twin.tabBenchmark') },
        ]}
      />

      <div className="warn text-[0.75rem] [padding:6px_8px] [margin:0_0_8px]">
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
              <div className="map-stat-grid mt-[8px]">
                <StatTile icon={MapPinned} label={t(locale, 'gis.twin.kpi.mapped')} value={`${state.mappedZones}/${state.totalZones}`} />
                <StatTile icon={Link2} label={t(locale, 'gis.twin.kpi.connected')} value={`${state.connectedZones}/${state.totalZones}`} />
                <StatTile icon={Leaf} label={t(locale, 'gis.twin.kpi.flora')} value={`${state.zonesWithFlora}/${state.totalZones}`} />
                <StatTile icon={Satellite} label={t(locale, 'gis.twin.kpi.satellite')} value={`${state.zonesWithValidSatellite}/${state.totalZones}`} />
                <StatTile icon={Bell} tone={state.totalActiveAlerts ? 'warn' : undefined} label={t(locale, 'gis.twin.kpi.alerts')} value={state.totalActiveAlerts} />
                <StatTile icon={Cpu} label={t(locale, 'gis.twin.kpi.devices')} value={state.totalAttachedDevices} />
              </div>

              <div className="map-section-title mt-[10px]">
                {t(locale, 'gis.twin.insights', { count: state.insights.length })}
              </div>
              {state.insights.length === 0 ? (
                <p className="muted [margin:4px_0]">{t(locale, 'gis.twin.noInsights')}</p>
              ) : (
                <div className="map-history-list max-h-[150px] [overflow-y:auto]">
                  {state.insights.map((ins, idx) => (
                    <div key={`${ins.code}-${ins.zoneId}-${idx}`} className="hyd-row">
                      <div>
                        <span className={`text-[0.75rem] badge ${ins.severity}`}>{formatEnumLabel(ins.severity, locale)}</span>
                        <strong>{ins.zoneCode ?? ''}</strong>
                        <div className="meta">{t(locale, `gis.twin.insight.${ins.code}`)} · {ins.domain === 'iot' ? 'IoT' : formatEnumLabel(ins.domain, locale)}</div>
                      </div>
                    </div>
                  ))}
                </div>
              )}

              <div className="map-section-title mt-[10px]">{t(locale, 'gis.twin.zones')}</div>
              <div className="overflow-x-auto">
              <CardTable className="hyd-table">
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
                    <tr className="[cursor:pointer]" key={z.zoneId} onClick={() => props.onFocusZone(z)}>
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
                          <TraceButton farmId={state.farmId} runId={z.runId} locale={locale} className="map-link-btn" />
                        </div>
                      </td>
                      <td>
                        <span className={`badge ${z.conditionBand === 'optimal' ? 'OK' : z.conditionBand === 'attention' ? 'CRITICAL' : z.conditionBand === 'watch' ? 'WARNING' : 'OPEN'}`}>
                          {t(locale, `gis.twin.band.${z.conditionBand}`)}
                        </span>
                      </td>
                      <td>{formatEnumLabel(z.cropCode, locale)}</td>
                      <td><Traceable farmId={state.farmId} runId={z.runId} locale={locale}>{formatEnumLabel(z.waterStatus, locale)}</Traceable></td>
                      <td>{z.ndviMean !== null ? fmtFixed(z.ndviMean, locale, 2) : '—'}</td>
                      <td>{z.attachedDeviceCount}</td>
                    </tr>
                  ))}
                </tbody>
              </CardTable>
              </div>
            </>
          )}
        </div>
      )}

      {tab === 'timeline' && (
        <div>
          <p className="muted text-[0.75rem] [margin:0_0_6px]">{t(locale, 'gis.twin.timelineHint')}</p>
          {!timeline || timeline.events.length === 0 ? (
            <p className="muted">{t(locale, 'gis.twin.noTimeline')}</p>
          ) : (
            <div className="map-history-list max-h-[340px] [overflow-y:auto]">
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
                    <strong>{ev.eventDate}</strong> · <span className="badge flag text-[0.75rem]">{formatEnumLabel(ev.category, locale)}</span>
                    {ev.subjectCode}
                  </div>
                  <div className="meta">{formatEnumLabel(ev.eventCode, locale)}{ev.detail ? ` — ${ev.detail}` : ''}</div>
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
              <div className="muted text-[0.75rem] [margin:8px_0_4px]">
                {t(locale, 'gis.twin.geomChanged', { count: comparison.geometryChangedZones })}
              </div>
              <CardTable className="hyd-table">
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
                      <td>{formatEnumLabel(d.cropStageA, locale)} → {formatEnumLabel(d.cropStageB, locale)}</td>
                      <td>{d.closingDeltaMm !== null ? `${d.closingDeltaMm >= 0 ? '+' : ''}${fmtFixed(d.closingDeltaMm, locale, 1)}` : '—'}</td>
                      <td>{d.ndviDelta !== null ? `${d.ndviDelta >= 0 ? '+' : ''}${fmtFixed(d.ndviDelta, locale, 2)}` : '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </CardTable>
            </>
          )}
        </div>
      )}

      {tab === 'benchmark' && (
        <div>
          <p className="muted text-[0.75rem] [margin:0_0_6px]">{t(locale, 'gis.twin.bench.hint')}</p>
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
                <p className="muted text-[0.75rem]">{t(locale, 'gis.twin.bench.onlyFarm')}</p>
              )}
              <DigitalTwinBenchmarkTable locale={locale} benchmark={benchmark} />
            </>
          )}
        </div>
      )}
    </div>
  )
}
