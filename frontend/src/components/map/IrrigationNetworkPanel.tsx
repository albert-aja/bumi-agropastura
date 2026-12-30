import { fmtFixed, fmtNum } from '../../lib/locale'
import { useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { CircleDot, Droplets, Link2, Spline, TriangleAlert, Unlink, Waves } from 'lucide-react'
import { formatEnumLabel } from '../../lib/format'
import { Traceable } from '../TraceDrawer'
import { SegmentedTabs, CardTable } from '../ui'
import { PanelHead, StatTile } from './panelUi'
import type {
  FloraSpatialSummary,
  FloraZoneSpatial,
  HydraulicNetwork,
  HydraulicTrace,
} from '../../types/api'
import {
  HYDRAULIC_EDGE_KINDS,
  HYDRAULIC_NODE_KINDS,
  WATER_SOURCE_TYPES,
  floraLegendStops,
  type FloraChoroplethMetric,
} from './mapGeometry'

interface IrrigationNetworkPanelProps {
  locale: Locale
  farmId: string
  canManage: boolean
  network: HydraulicNetwork | null
  flora: FloraSpatialSummary | null
  trace: HydraulicTrace | null
  traceDirection: 'both' | 'downstream' | 'upstream'
  choroplethMetric: FloraChoroplethMetric
  floraDate: string
  loading: boolean
  onClose: () => void
  onChangeDirection: (d: 'both' | 'downstream' | 'upstream') => void
  onTraceNode: (nodeId: string) => void
  onClearTrace: () => void
  onChangeChoropleth: (m: FloraChoroplethMetric) => void
  onChangeFloraDate: (date: string) => void
  onFocusZone: (zone: FloraZoneSpatial) => void
  onOpenFlora: (zoneId: string) => void
  onMutated: () => void
}

const METRICS: FloraChoroplethMetric[] = [
  'none',
  'water_status',
  'planned_irrigation',
  'actual_irrigation',
  'effective_irrigation',
  'plan_actual_delta',
]

export default function IrrigationNetworkPanel(props: IrrigationNetworkPanelProps) {
  const { locale, farmId, canManage, network, flora, trace, traceDirection, choroplethMetric, floraDate } = props
  const [tab, setTab] = useState<'topology' | 'flora' | 'manage'>('topology')

  // Manage forms (manager+ only)
  const [wsCode, setWsCode] = useState('')
  const [wsName, setWsName] = useState('')
  const [wsType, setWsType] = useState<string>('reservoir')
  const [wsFlow, setWsFlow] = useState('')

  const [ndCode, setNdCode] = useState('')
  const [ndName, setNdName] = useState('')
  const [ndKind, setNdKind] = useState<string>('junction')

  const [edCode, setEdCode] = useState('')
  const [edName, setEdName] = useState('')
  const [edKind, setEdKind] = useState<string>('distribution')
  const [edFrom, setEdFrom] = useState('')
  const [edTo, setEdTo] = useState('')
  const [edFlow, setEdFlow] = useState('')

  const [saving, setSaving] = useState(false)
  const [err, setErr] = useState('')
  const [notice, setNotice] = useState('')

  const alerted = [...(network?.edges ?? []), ...(network?.nodes ?? [])].filter((part) => part.alerts.length > 0)

  const stops = floraLegendStops(
    choroplethMetric,
    t(locale, 'gis.hydraulics.legend.noData'),
    t(locale, 'gis.hydraulics.legend.deficit'),
    t(locale, 'gis.hydraulics.legend.onTarget'),
    t(locale, 'gis.hydraulics.legend.surplus'),
  )

  const submitSource = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!wsCode.trim() || !wsName.trim()) return
    setSaving(true); setErr(''); setNotice('')
    try {
      await api.gisCreateWaterSource(farmId, {
        code: wsCode.trim(),
        name: wsName.trim(),
        sourceType: wsType,
        reliableFlowLMin: wsFlow.trim() ? Number(wsFlow) : null,
      })
      setWsCode(''); setWsName(''); setWsFlow('')
      setNotice(t(locale, 'gis.hydraulics.saved'))
      props.onMutated()
    } catch (ex) {
      setErr(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setSaving(false)
    }
  }

  const submitNode = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!ndCode.trim() || !ndName.trim()) return
    setSaving(true); setErr(''); setNotice('')
    try {
      await api.gisCreateHydraulicNode(farmId, {
        nodeKind: ndKind,
        code: ndCode.trim(),
        name: ndName.trim(),
      })
      setNdCode(''); setNdName('')
      setNotice(t(locale, 'gis.hydraulics.saved'))
      props.onMutated()
    } catch (ex) {
      setErr(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setSaving(false)
    }
  }

  const submitEdge = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!edCode.trim() || !edName.trim() || !edFrom || !edTo) return
    setSaving(true); setErr(''); setNotice('')
    try {
      await api.gisCreateHydraulicEdge(farmId, {
        code: edCode.trim(),
        name: edName.trim(),
        edgeKind: edKind,
        fromNodeId: edFrom,
        toNodeId: edTo,
        ratedFlowLMin: edFlow.trim() ? Number(edFlow) : null,
      })
      setEdCode(''); setEdName(''); setEdFlow('')
      setNotice(t(locale, 'gis.hydraulics.saved'))
      props.onMutated()
    } catch (ex) {
      setErr(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setSaving(false)
    }
  }

  return (
    <div className="map-drawer-card">
      <PanelHead icon={Droplets} title={t(locale, 'gis.hydraulics.title')} locale={locale} onClose={props.onClose} />

      <SegmentedTabs
        label={t(locale, 'gis.hydraulics.title')}
        value={tab}
        onChange={setTab}
        tabs={[
          { id: 'topology', label: t(locale, 'gis.hydraulics.tabTopology') },
          { id: 'flora', label: t(locale, 'gis.hydraulics.tabFlora') },
          ...(canManage ? [{ id: 'manage' as const, label: t(locale, 'gis.hydraulics.tabManage') }] : []),
        ]}
      />

      {props.loading && <p className="muted">{t(locale, 'common.loading')}</p>}
      {err && <div className="error">{err}</div>}
      {notice && <div className="map-notice">{notice}</div>}

      {tab === 'topology' && (
        <div>
          <p className="muted [margin:0_0_8px] text-[0.75rem]">{t(locale, 'gis.hydraulics.proximityNote')}</p>
          <div className="map-stat-grid">
            <StatTile icon={Droplets} tone="water" label={t(locale, 'gis.hydraulics.sources')} value={network ? network.waterSources.length : '—'} />
            <StatTile icon={CircleDot} label={t(locale, 'gis.hydraulics.nodes')} value={network ? network.nodes.length : '—'} />
            <StatTile icon={Spline} label={t(locale, 'gis.hydraulics.edges')} value={network ? network.edges.length : '—'} />
            <StatTile icon={Link2} tone="ok" label={t(locale, 'gis.hydraulics.connected')} value={network ? network.connectedZoneIds.length : '—'} />
            <StatTile icon={Unlink} tone={network?.unconnectedZoneIds.length ? 'warn' : undefined} label={t(locale, 'gis.hydraulics.gaps')} value={network ? network.unconnectedZoneIds.length : '—'} />
          </div>

          <div className="map-form-grid mt-[8px]">
            <label>
              {t(locale, 'gis.hydraulics.direction')}
              <select
                value={traceDirection}
                onChange={(e) => props.onChangeDirection(e.target.value as 'both' | 'downstream' | 'upstream')}
              >
                <option value="both">{t(locale, 'gis.hydraulics.dir.both')}</option>
                <option value="downstream">{t(locale, 'gis.hydraulics.dir.downstream')}</option>
                <option value="upstream">{t(locale, 'gis.hydraulics.dir.upstream')}</option>
              </select>
            </label>
          </div>

          {trace && (
            <div className="map-notice [display:flex] [justify-content:space-between] [align-items:center] gap-[6px]">
              <span>
                {t(locale, 'gis.hydraulics.traceResult', {
                  up: trace.upstreamNodeIds.length,
                  down: trace.downstreamNodeIds.length,
                  edges: trace.traversedEdgeIds.length,
                  zones: trace.reachedZoneIds.length,
                })}
              </span>
              <button type="button" className="map-btn" onClick={props.onClearTrace}>
                {t(locale, 'gis.hydraulics.clearTrace')}
              </button>
            </div>
          )}

          {alerted.length > 0 && (
            <>
              <div className="map-section-title mt-[10px]">{t(locale, 'gis.hydraulics.alerts')}</div>
              <div className="map-history-list max-h-[200px] [overflow-y:auto]">
                {alerted.flatMap((part) => part.alerts.map((a) => (
                  <div key={`${part.id}:${a.id}`} className="hyd-row map-node-card">
                    <TriangleAlert size={16} className="map-node-icon" aria-hidden />
                    <div className="map-node-text">
                      <strong>{part.code}</strong>
                      <div className="meta">{t(locale, `gis.hydraulics.alert.${a.code}`)} · {a.lastSeenDate}</div>
                    </div>
                    <span className={`badge ${a.severity}`}>{formatEnumLabel(a.severity, locale)}</span>
                  </div>
                )))}
              </div>
            </>
          )}

          <div className="map-section-title mt-[10px]">{t(locale, 'gis.hydraulics.nodes')}</div>
          {!network || network.nodes.length === 0 ? (
            <p className="muted">{t(locale, 'gis.hydraulics.noNodes')}</p>
          ) : (
            <div className="map-history-list max-h-[240px] [overflow-y:auto]">
              {network.nodes.map((n) => (
                <div key={n.id} className={`hyd-row map-node-card${trace?.rootNodeId === n.id ? ' on' : ''}`}>
                  <Waves size={16} className="map-node-icon" aria-hidden />
                  <div className="map-node-text">
                    <strong>{n.code}</strong>
                    <div className="meta">{formatEnumLabel(n.nodeKind, locale)} · {n.name}</div>
                  </div>
                  <button
                    type="button"
                    className={`map-chip${trace?.rootNodeId === n.id ? ' on' : ''}`}
                    onClick={() => props.onTraceNode(n.id)}
                  >
                    {t(locale, 'gis.hydraulics.traceBtn')}
                  </button>
                </div>
              ))}
            </div>
          )}

          <div className="map-section-title mt-[10px]">{t(locale, 'gis.hydraulics.sources')}</div>
          {!network || network.waterSources.length === 0 ? (
            <p className="muted">{t(locale, 'gis.hydraulics.noSources')}</p>
          ) : (
            <div className="map-history-list">
              {network.waterSources.map((ws) => (
                <div key={ws.id} className="hyd-row map-node-card">
                  <Droplets size={16} className="map-node-icon" aria-hidden />
                  <div className="map-node-text">
                    <strong>{ws.code}</strong> — {ws.name}
                    <div className="meta">
                      {formatEnumLabel(ws.sourceType, locale)}
                      {ws.reliableFlowLMin !== null ? ` · ${ws.reliableFlowLMin} L/min` : ''}
                    </div>
                  </div>
                  <span className={`badge ${ws.status === 'active' ? 'OK' : 'OPEN'}`}>{formatEnumLabel(ws.status, locale)}</span>
                </div>
              ))}
            </div>
          )}
        </div>
      )}

      {tab === 'flora' && (
        <div>
          <div className="map-form-grid">
            <label>
              {t(locale, 'gis.hydraulics.choropleth')}
              <select
                value={choroplethMetric}
                onChange={(e) => props.onChangeChoropleth(e.target.value as FloraChoroplethMetric)}
              >
                {METRICS.map((m) => (
                  <option key={m} value={m}>{t(locale, `gis.hydraulics.metric.${m}`)}</option>
                ))}
              </select>
            </label>
            <label>
              {t(locale, 'gis.hydraulics.floraDate')}
              <input type="date" value={floraDate} onChange={(e) => props.onChangeFloraDate(e.target.value)} />
            </label>
          </div>

          {stops.length > 0 && (
            <div className="hyd-legend">
              {stops.map((s) => (
                <span key={s.label} className="hyd-legend-item">
                  <span className="legend-swatch" style={{ background: s.color, borderColor: 'var(--c-card)' }} />
                  <span>{s.label}</span>
                </span>
              ))}
            </div>
          )}

          {flora && (
            <>
              <div className="muted text-[0.75rem] [margin:8px_0_6px]">
                {t(locale, 'gis.hydraulics.totals', {
                  plan: fmtFixed(flora.totalPlannedMm, locale, 1),
                  act: fmtFixed(flora.totalActualMm, locale, 1),
                  eff: fmtFixed(flora.totalEffectiveMm, locale, 1),
                })}
              </div>
              <div className="overflow-x-auto">
              <CardTable className="hyd-table">
                <thead>
                  <tr>
                    <th>{t(locale, 'gis.hydraulics.colZone')}</th>
                    <th>{t(locale, 'gis.hydraulics.colStatus')}</th>
                    <th>{t(locale, 'gis.hydraulics.colPlanned')}</th>
                    <th>{t(locale, 'gis.hydraulics.colActual')}</th>
                    <th>{t(locale, 'gis.hydraulics.colEffective')}</th>
                    <th>{t(locale, 'gis.hydraulics.colLink')}</th>
                  </tr>
                </thead>
                <tbody>
                  {flora.zones.map((z) => (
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
                        </div>
                      </td>
                      <td>
                        {z.waterStatus ? (
                          <Traceable farmId={farmId} runId={z.runId} locale={locale}>
                            <span className={`badge ${z.waterStatus}`}>{formatEnumLabel(z.waterStatus, locale)}</span>
                          </Traceable>
                        ) : '—'}
                      </td>
                      <td>{fmtNum(z.plannedIrrigationMm, locale)}</td>
                      <td>{fmtNum(z.actualIrrigationMm, locale)}</td>
                      <td>{fmtNum(z.effectiveIrrigationMm, locale)}</td>
                      <td>
                        <span className={`badge ${z.hydraulicallyConnected ? 'OK' : 'WARNING'}`}>
                          {z.hydraulicallyConnected ? t(locale, 'gis.hydraulics.linked') : t(locale, 'gis.hydraulics.gap')}
                        </span>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </CardTable>
              </div>
            </>
          )}
        </div>
      )}

      {tab === 'manage' && canManage && (
        <div className="map-form-grid gap-[12px]">
          <form className="hyd-subform" onSubmit={(e) => void submitSource(e)}>
            <div className="map-section-title">{t(locale, 'gis.hydraulics.addSource')}</div>
            <input placeholder={t(locale, 'gis.hydraulics.code')} value={wsCode} onChange={(e) => setWsCode(e.target.value)} />
            <input placeholder={t(locale, 'gis.hydraulics.name')} value={wsName} onChange={(e) => setWsName(e.target.value)} />
            <select value={wsType} onChange={(e) => setWsType(e.target.value)}>
              {WATER_SOURCE_TYPES.map((st) => <option key={st} value={st}>{formatEnumLabel(st, locale)}</option>)}
            </select>
            <input type="number" step="0.1" placeholder={t(locale, 'gis.hydraulics.flowLMin')} value={wsFlow} onChange={(e) => setWsFlow(e.target.value)} />
            <button type="submit" className="primary" disabled={saving || !wsCode.trim() || !wsName.trim()}>
              {t(locale, 'common.save')}
            </button>
          </form>

          <form className="hyd-subform" onSubmit={(e) => void submitNode(e)}>
            <div className="map-section-title">{t(locale, 'gis.hydraulics.addNode')}</div>
            <input placeholder={t(locale, 'gis.hydraulics.code')} value={ndCode} onChange={(e) => setNdCode(e.target.value)} />
            <input placeholder={t(locale, 'gis.hydraulics.name')} value={ndName} onChange={(e) => setNdName(e.target.value)} />
            <select value={ndKind} onChange={(e) => setNdKind(e.target.value)}>
              {HYDRAULIC_NODE_KINDS.map((k) => <option key={k} value={k}>{formatEnumLabel(k, locale)}</option>)}
            </select>
            <button type="submit" className="primary" disabled={saving || !ndCode.trim() || !ndName.trim()}>
              {t(locale, 'common.save')}
            </button>
          </form>

          <form className="hyd-subform" onSubmit={(e) => void submitEdge(e)}>
            <div className="map-section-title">{t(locale, 'gis.hydraulics.addEdge')}</div>
            <input placeholder={t(locale, 'gis.hydraulics.code')} value={edCode} onChange={(e) => setEdCode(e.target.value)} />
            <input placeholder={t(locale, 'gis.hydraulics.name')} value={edName} onChange={(e) => setEdName(e.target.value)} />
            <select value={edKind} onChange={(e) => setEdKind(e.target.value)}>
              {HYDRAULIC_EDGE_KINDS.map((k) => <option key={k} value={k}>{formatEnumLabel(k, locale)}</option>)}
            </select>
            <select value={edFrom} onChange={(e) => setEdFrom(e.target.value)}>
              <option value="">{t(locale, 'gis.hydraulics.fromNode')}</option>
              {(network?.nodes ?? []).map((n) => <option key={n.id} value={n.id}>{n.code} — {n.name}</option>)}
            </select>
            <select value={edTo} onChange={(e) => setEdTo(e.target.value)}>
              <option value="">{t(locale, 'gis.hydraulics.toNode')}</option>
              {(network?.nodes ?? []).map((n) => <option key={n.id} value={n.id}>{n.code} — {n.name}</option>)}
            </select>
            <input type="number" step="0.1" placeholder={t(locale, 'gis.hydraulics.flowLMin')} value={edFlow} onChange={(e) => setEdFlow(e.target.value)} />
            <button type="submit" className="primary" disabled={saving || !edCode.trim() || !edName.trim() || !edFrom || !edTo || edFrom === edTo}>
              {t(locale, 'common.save')}
            </button>
          </form>
        </div>
      )}
    </div>
  )
}
