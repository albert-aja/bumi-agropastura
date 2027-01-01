import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent } from 'react'
import { api, getUserId, type AlertQuery } from '../api/client'
import { alertText } from '../lib/alertText'
import { mergePage, PAGE_LIMIT } from '../lib/paging'
import { atLeast } from '../lib/roles'
import { t, type Locale } from '../i18n'
import type {
  Alert, AlertTransition, CropObservation, CropStageTimeline, Farm, FieldReport, HarvestReport,
  IrrigationEvent, IrrigationLine, IrrigationPlan, Member, Snapshot, ZoneSummary,
} from '../types/api'
import { fmtDate, fmtNum } from '../lib/locale'
import { formatEnumLabel } from '../lib/format'
import { farmLocalDate } from '../lib/dates'
import AlertActionDialog from './AlertActionDialog'
import AlertHistory from './AlertHistory'
import HealthScoutingSection from './HealthScoutingSection'
import HorticultureSection from './HorticultureSection'
import SoilTestSection, { canAddSoilTest } from './SoilTestSection'
import UnconfirmedNotice from './UnconfirmedNotice'
import { SprayAdvisory } from './WeatherForecastCard'
import {
  Badge, Button, Card, EmptyState, Notice, PageHeader, Pagination, SectionHeader, TableCard,
} from './ui'

const message = (error: unknown) => error instanceof Error ? error.message : String(error)
const uid = () => crypto.randomUUID()

type AlertRow = { farm: Farm; alert: Alert }

export function AlertsPage({ farms, zones, locale, onOpenZone, onChanged }: {
  farms: Farm[]; zones: ZoneSummary[]; locale: Locale; onOpenZone: (zoneId: string) => void; onChanged: () => void
}) {
  const [rows, setRows] = useState<AlertRow[]>([])
  const [offsets, setOffsets] = useState<Record<string, number>>({})
  const [moreByFarm, setMoreByFarm] = useState<Record<string, boolean>>({})
  const [loadingMore, setLoadingMore] = useState(false)
  const [failedFarms, setFailedFarms] = useState<string[]>([])
  const [members, setMembers] = useState<Record<string, Member[]>>({})
  const [currentUser, setCurrentUser] = useState<string | null>(null)
  const [status, setStatus] = useState('')
  const [severity, setSeverity] = useState('')
  const [farmId, setFarmId] = useState('')
  const [query, setQuery] = useState('')
  const [debouncedQuery, setDebouncedQuery] = useState('')
  const [fromDate, setFromDate] = useState('')
  const [toDate, setToDate] = useState('')
  const [page, setPage] = useState(1)
  const [asking, setAsking] = useState<{ row: AlertRow; verb: 'acknowledge' | 'resolve' } | null>(null)
  const [history, setHistory] = useState<{ farmId: string; alert: Alert } | null>(null)
  const [transitions, setTransitions] = useState<AlertTransition[] | null>(null)
  const [historyError, setHistoryError] = useState('')
  const [error, setError] = useState('')
  const [revision, setRevision] = useState(0)
  const reqRef = useRef(0)

  useEffect(() => {
    const timer = window.setTimeout(() => setDebouncedQuery(query.trim()), 250)
    return () => window.clearTimeout(timer)
  }, [query])

  const targetFarms = useMemo(() => (farmId ? farms.filter((f) => f.id === farmId) : farms), [farms, farmId])
  const baseQuery = useMemo<AlertQuery>(() => ({
    includeResolved: !status,
    ...(status ? { status } : {}),
    ...(severity ? { severity } : {}),
    ...(debouncedQuery ? { q: debouncedQuery } : {}),
    ...(fromDate ? { from: fromDate } : {}),
    ...(toDate ? { to: toDate } : {}),
    limit: PAGE_LIMIT,
  }), [status, severity, debouncedQuery, fromDate, toDate])

  useEffect(() => {
    let current = true
    reqRef.current += 1
    setError('')
    setFailedFarms([])
    Promise.all([
      Promise.allSettled(targetFarms.map(async (farm) => ({
        farm,
        alerts: await api.alerts(farm.id, { ...baseQuery, offset: 0 }),
        members: await api.members(farm.id),
      }))),
      getUserId(),
    ]).then(([results, user]) => {
      if (!current) return
      const nextRows: AlertRow[] = []
      const nextMembers: Record<string, Member[]> = {}
      const nextOffsets: Record<string, number> = {}
      const nextMore: Record<string, boolean> = {}
      const failed: string[] = []
      results.forEach((res, idx) => {
        if (res.status === 'fulfilled') {
          const { farm, alerts, members: list } = res.value
          nextRows.push(...alerts.map((alert) => ({ farm, alert })))
          nextMembers[farm.id] = list
          nextOffsets[farm.id] = alerts.length
          nextMore[farm.id] = alerts.length === PAGE_LIMIT
        } else {
          failed.push(targetFarms[idx].name)
        }
      })
      setRows(nextRows)
      setMembers(nextMembers)
      setOffsets(nextOffsets)
      setMoreByFarm(nextMore)
      setFailedFarms(failed)
      setCurrentUser(user)
    }).catch((e: unknown) => { if (current) setError(message(e)) })
    return () => { current = false }
  }, [targetFarms, baseQuery, revision])

  const hasMore = useMemo(() => Object.values(moreByFarm).some(Boolean), [moreByFarm])

  const loadMore = async () => {
    const farmsToLoad = targetFarms.filter((f) => moreByFarm[f.id])
    if (farmsToLoad.length === 0) return
    const seq = reqRef.current
    setLoadingMore(true)
    setError('')
    try {
      const results = await Promise.allSettled(farmsToLoad.map(async (farm) => ({
        farm,
        alerts: await api.alerts(farm.id, { ...baseQuery, offset: offsets[farm.id] ?? 0 }),
      })))
      if (reqRef.current !== seq) return
      const failed: string[] = []
      const addedByFarm = new Map<string, { farm: Farm; alerts: Alert[] }>()
      results.forEach((res, idx) => {
        if (res.status === 'fulfilled') addedByFarm.set(res.value.farm.id, res.value)
        else failed.push(farmsToLoad[idx].name)
      })
      setRows((cur) => {
        const merged = mergePage(
          cur.map((r) => ({ ...r, id: r.alert.id })),
          Array.from(addedByFarm.values()).flatMap(({ farm, alerts }) => alerts.map((alert) => ({ id: alert.id, farm, alert }))),
        )
        return merged.map(({ farm, alert }) => ({ farm, alert }))
      })
      setOffsets((cur) => {
        const next = { ...cur }
        for (const [id, { alerts }] of addedByFarm) next[id] = (cur[id] ?? 0) + alerts.length
        return next
      })
      setMoreByFarm((cur) => {
        const next = { ...cur }
        for (const [id, { alerts }] of addedByFarm) next[id] = alerts.length === PAGE_LIMIT
        return next
      })
      if (failed.length > 0) setFailedFarms((cur) => Array.from(new Set([...cur, ...failed])))
    } catch (e: unknown) {
      if (reqRef.current === seq) setError(message(e))
    } finally {
      if (reqRef.current === seq) setLoadingMore(false)
    }
  }

  useEffect(() => {
    if (!history) return
    let current = true
    setTransitions(null)
    setHistoryError('')
    api.alertTransitions(history.farmId, history.alert.id)
      .then((list) => { if (current) setTransitions(list) })
      .catch((e: unknown) => { if (current) setHistoryError(message(e)) })
    return () => { current = false }
  }, [history])

  const names = useMemo(() => Object.fromEntries(
    Object.values(members).flat().flatMap((member) => member.displayName ? [[member.userId, member.displayName]] : []),
  ), [members])
  const zoneById = useMemo(() => new Map(zones.map((zone) => [zone.id, zone])), [zones])
  const filtered = useMemo(() => rows.filter(({ farm, alert }) => {
    const zone = alert.zoneId ? zoneById.get(alert.zoneId) : undefined
    const label = formatEnumLabel(alert.code, locale)
    const text = `${farm.name} ${alert.code} ${label} ${alert.message} ${alertText(alert, locale)} ${zone?.code ?? ''} ${zone?.name ?? ''}`.toLowerCase()
    return !query.trim() || text.includes(query.trim().toLowerCase())
  }), [rows, query, zoneById, locale])
  const pages = Math.max(1, Math.ceil(filtered.length / 20))
  const visible = filtered.slice((page - 1) * 20, page * 20)
  useEffect(() => setPage(1), [status, severity, farmId, query, fromDate, toDate])

  const act = async (row: AlertRow, verb: 'acknowledge' | 'resolve', reason?: string) => {
    setError('')
    try {
      await api[verb](row.farm.id, row.alert.id, reason)
      setRevision((value) => value + 1)
      onChanged()
    } catch (e) { setError(message(e)) }
  }

  return (
    <section className="page">
      <PageHeader title={t(locale, 'nav.alerts')} />
      <UnconfirmedNotice farmIds={targetFarms.map((f) => f.id)} prefixes={null} locale={locale} />
      {error && <Notice tone="error">{error}</Notice>}
      {failedFarms.length > 0 && <Notice tone="warn">{t(locale, 'alerts.farmsFailed', { farms: failedFarms.join(', ') })}</Notice>}
      <div className="filter-row mb-3">
        <input type="search" aria-label={t(locale, 'ui.search')} value={query} onChange={(e) => setQuery(e.target.value)} />
        <label>{t(locale, 'alerts.filterFarm')}
          <select value={farmId} onChange={(e) => setFarmId(e.target.value)}>
            <option value="">{t(locale, 'alerts.allFarms')}</option>
            {farms.map((farm) => <option key={farm.id} value={farm.id}>{farm.name}</option>)}
          </select>
        </label>
        <label>{t(locale, 'alerts.filterStatus')}
          <select value={status} onChange={(e) => setStatus(e.target.value)}>
            <option value="">{t(locale, 'alerts.allStatuses')}</option>
            {['OPEN', 'ACKNOWLEDGED', 'RESOLVED'].map((value) => <option key={value} value={value}>{formatEnumLabel(value, locale)}</option>)}
          </select>
        </label>
        <label>{t(locale, 'alerts.filterSeverity')}
          <select value={severity} onChange={(e) => setSeverity(e.target.value)}>
            <option value="">{t(locale, 'alerts.allSeverities')}</option>
            {['CRITICAL', 'WARNING', 'INFO'].map((value) => <option key={value} value={value}>{formatEnumLabel(value, locale)}</option>)}
          </select>
        </label>
        <label>{t(locale, 'alerts.fromDate')}<input type="date" value={fromDate} onChange={(e) => setFromDate(e.target.value)} /></label>
        <label>{t(locale, 'alerts.toDate')}<input type="date" value={toDate} onChange={(e) => setToDate(e.target.value)} /></label>
      </div>
      {hasMore && query.trim() && (
        <Notice tone="warn">{t(locale, 'alerts.searchLoadedOnly', { count: rows.length })}</Notice>
      )}
      {visible.length === 0 ? <EmptyState>{t(locale, 'alerts.empty')}</EmptyState> : (
        <TableCard>
          <thead><tr>
            <th>{t(locale, 'alerts.filterFarm')}</th><th>{t(locale, 'alerts.colSeverity')}</th>
            <th>{t(locale, 'alerts.colCode')}</th><th>{t(locale, 'alerts.colStatus')}</th>
            <th>{t(locale, 'alerts.colSeen')}</th><th />
          </tr></thead>
          <tbody>{visible.map((row) => {
            const { alert, farm } = row
            const zone = alert.zoneId ? zoneById.get(alert.zoneId) : undefined
            return <tr key={alert.id}>
              <td>{farm.name}</td>
              <td><Badge tone={alert.severity}>{formatEnumLabel(alert.severity, locale)}</Badge></td>
              <td>
                <strong>{formatEnumLabel(alert.code, locale)}</strong>
                <div className="muted">{zone ? `${zone.code} · ${zone.name}` : farm.name}</div>
                <div className="muted">{alertText(alert, locale)}</div>
              </td>
              <td><Badge tone={alert.status}>{formatEnumLabel(alert.status, locale)}</Badge></td>
              <td>{fmtDate(alert.firstSeenDate, locale)} → {fmtDate(alert.lastSeenDate, locale)} ({alert.occurrenceCount}×)</td>
              <td className="table-actions">
                <Button onClick={() => setHistory({ farmId: farm.id, alert })}>{t(locale, 'alerts.history')}</Button>
                {alert.zoneId && <Button onClick={() => onOpenZone(alert.zoneId!)}>{t(locale, 'alerts.openZone')}</Button>}
                {atLeast(farm.role, 'supervisor') && alert.status === 'OPEN' &&
                  <Button onClick={() => setAsking({ row, verb: 'acknowledge' })}>{t(locale, 'alerts.acknowledge')}</Button>}
                {atLeast(farm.role, 'supervisor') && alert.status !== 'RESOLVED' &&
                  <Button onClick={() => setAsking({ row, verb: 'resolve' })}>{t(locale, 'alerts.resolve')}</Button>}
              </td>
            </tr>
          })}</tbody>
        </TableCard>
      )}
      <div className="mt-3 flex flex-wrap items-center justify-between gap-2">
        <Pagination page={page} pages={pages} onChange={setPage} locale={locale} />
        {hasMore && (
          <Button disabled={loadingMore} onClick={() => void loadMore()}>
            {t(locale, 'ui.loadMore')}
          </Button>
        )}
      </div>
      {asking && (
        <AlertActionDialog
          alert={asking.row.alert}
          verb={asking.verb}
          place={asking.row.alert.zoneId ? zoneById.get(asking.row.alert.zoneId)?.code ?? asking.row.farm.name : asking.row.farm.name}
          locale={locale}
          onClose={() => setAsking(null)}
          onConfirm={(reason) => {
            const { row, verb } = asking
            setAsking(null)
            void act(row, verb, reason)
          }}
        />
      )}
      {history && <AlertHistory
        code={formatEnumLabel(history.alert.code, locale)}
        transitions={transitions}
        currentUserId={currentUser}
        actorNames={names}
        error={historyError}
        locale={locale}
        onClose={() => setHistory(null)}
      />}
    </section>
  )
}

function recommendation(snapshot: Snapshot | undefined): number | null {
  const outputs = snapshot?.outputs
  if (!outputs || typeof outputs !== 'object' || Array.isArray(outputs)) return null
  const value = outputs.recommendedIrrigationMm
  if (typeof value === 'number' && Number.isFinite(value)) return value
  if (value && typeof value === 'object' && 'value' in value && typeof value.value === 'number') return value.value
  return null
}

export function IrrigationPage({ farm, zones, locale, onChanged }: {
  farm: Farm; zones: ZoneSummary[]; locale: Locale; onChanged: () => void
}) {
  const [plans, setPlans] = useState<IrrigationPlan[]>([])
  const [events, setEvents] = useState<IrrigationEvent[]>([])
  const [lines, setLines] = useState<IrrigationLine[]>([])
  const [advice, setAdvice] = useState<Record<string, number | null>>({})
  const [selectedMonth, setSelectedMonth] = useState(() => farmLocalDate(farm.timezone).slice(0, 7))
  const [zoneId, setZoneId] = useState('')
  const [date, setDate] = useState(farmLocalDate(farm.timezone))
  const [depth, setDepth] = useState('')
  const [lineId, setLineId] = useState('')
  const [startTime, setStartTime] = useState('')
  const [duration, setDuration] = useState('')
  const [note, setNote] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [revision, setRevision] = useState(0)
  const canApprove = atLeast(farm.role, 'supervisor')

  const load = useCallback(async () => {
    const [planRows, eventRows, lineRows, histories] = await Promise.all([
      api.irrigationPlans(farm.id), api.irrigationEvents(farm.id), api.irrigationLines(farm.id),
      Promise.all(zones.map((zone) => api.zoneSnapshots(farm.id, zone.id, 30))),
    ])
    setPlans(planRows); setEvents(eventRows); setLines(lineRows)
    setAdvice(Object.fromEntries(zones.map((zone, i) => [
      zone.id, recommendation(histories[i].find((snapshot) => snapshot.latestAccepted) ?? histories[i][0]),
    ])))
  }, [farm.id, zones])
  useEffect(() => {
    let current = true
    setError('')
    load().catch((e: unknown) => { if (current) setError(message(e)) })
    return () => { current = false }
  }, [load, revision])

  const visiblePlans = plans.filter((plan) => plan.planDate.startsWith(selectedMonth) && (!zoneId || plan.zoneId === zoneId))
  const visibleEvents = events.filter((event) => event.eventDate.startsWith(selectedMonth) && (!zoneId || event.zoneId === zoneId))
  const zoneName = (id: string) => zones.find((zone) => zone.id === id)?.code ?? id
  const savePlan = async (e: FormEvent) => {
    e.preventDefault()
    if (!zoneId || depth === '') return
    setBusy(true); setError('')
    try {
      await api.createIrrigationPlan(farm.id, {
        zoneId, irrigationLineId: lineId || null, planDate: date, plannedDepthMm: Number(depth),
        note: note.trim() || null, startTime: startTime || null, durationMin: duration ? Number(duration) : null,
      }, uid())
      setDepth(''); setNote(''); setRevision((n) => n + 1)
      onChanged()
    } catch (e2) { setError(message(e2)) } finally { setBusy(false) }
  }
  const approve = async (plan: IrrigationPlan) => {
    setBusy(true); setError('')
    try { await api.approveIrrigationPlan(farm.id, plan.id); setRevision((n) => n + 1); onChanged() }
    catch (e) { setError(message(e)) } finally { setBusy(false) }
  }
  const cancel = async (plan: IrrigationPlan) => {
    if (!window.confirm(t(locale, 'irrigation.confirmCancel'))) return
    setBusy(true); setError('')
    try { await api.cancelIrrigationPlan(farm.id, plan.id); setRevision((n) => n + 1); onChanged() }
    catch (e) { setError(message(e)) } finally { setBusy(false) }
  }
  const lineChoices = lines.filter((line) => !zoneId || line.zoneId === zoneId)

  return (
    <section className="page">
      <PageHeader title={t(locale, 'irrigation.heading')} description={t(locale, 'irrigation.help')} />
      {error && <Notice tone="error">{error}</Notice>}
      <div className="filter-row mb-4">
        <label>{t(locale, 'ui.month')}
          <input type="month" value={selectedMonth} onChange={(e) => setSelectedMonth(e.target.value)} />
        </label>
        <label>{t(locale, 'irrigation.zone')}
          <select value={zoneId} onChange={(e) => { setZoneId(e.target.value); setLineId('') }}>
            <option value="">{t(locale, 'ui.all')}</option>
            {zones.map((zone) => <option value={zone.id} key={zone.id}>{zone.code} · {zone.name}</option>)}
          </select>
        </label>
      </div>
      <div className="kpi-grid">
        <Card><strong>{t(locale, 'irrigation.pending')}</strong><div className="kpi-value">{plans.filter((p) => p.status === 'pending_approval').length}</div></Card>
        <Card><strong>{t(locale, 'irrigation.planned')}</strong><div className="kpi-value">{visiblePlans.filter((p) => p.status === 'planned').length}</div></Card>
        <Card><strong>{t(locale, 'irrigation.done')}</strong><div className="kpi-value">{visibleEvents.length}</div></Card>
      </div>
      <Card>
        <SectionHeader title={t(locale, 'irrigation.plan')} />
        <form className="form-grid" onSubmit={(e) => void savePlan(e)}>
          <label>{t(locale, 'irrigation.zone')}<select required value={zoneId} onChange={(e) => { setZoneId(e.target.value); setLineId('') }}>
            <option value="">{t(locale, 'common.select')}</option>
            {zones.map((zone) => <option value={zone.id} key={zone.id}>{zone.code} · {zone.name}</option>)}
          </select></label>
          <label>{t(locale, 'irrigation.date')}<input type="date" required value={date} onChange={(e) => setDate(e.target.value)} /></label>
          <label>{t(locale, 'irrigation.depth')}<input type="number" min="0" step="0.1" required value={depth} onChange={(e) => setDepth(e.target.value)} /></label>
          <label>{t(locale, 'irrigation.line')}<select value={lineId} onChange={(e) => setLineId(e.target.value)}>
            <option value="">{t(locale, 'common.none')}</option>
            {lineChoices.map((line) => <option key={line.lineId} value={line.lineId}>{line.code} · {line.name}</option>)}
          </select></label>
          <label>{t(locale, 'irrigation.start')}<input type="time" value={startTime} onChange={(e) => setStartTime(e.target.value)} /></label>
          <label>{t(locale, 'irrigation.duration')}<input type="number" min="0.1" max="1440" step="0.1" value={duration} onChange={(e) => setDuration(e.target.value)} /></label>
          <label className="form-span">{t(locale, 'irrigation.note')}<textarea maxLength={2000} value={note} onChange={(e) => setNote(e.target.value)} /></label>
          <Button type="submit" variant="primary" disabled={busy || !zoneId}>{t(locale, 'ui.save')}</Button>
        </form>
      </Card>
      <SectionHeader title={t(locale, 'irrigation.planned')} />
      {visiblePlans.length === 0 ? <EmptyState>{t(locale, 'irrigation.noPlans')}</EmptyState> : (
        <TableCard><thead><tr><th>{t(locale, 'irrigation.date')}</th><th>{t(locale, 'irrigation.zone')}</th><th>{t(locale, 'irrigation.depth')}</th><th>{t(locale, 'alerts.colStatus')}</th><th /></tr></thead>
          <tbody>{visiblePlans.map((plan) => <tr key={plan.id}>
            <td>{fmtDate(plan.planDate, locale)}{plan.startTime ? ` · ${plan.startTime}` : ''}</td><td>{zoneName(plan.zoneId)}</td>
            <td>{fmtNum(plan.plannedDepthMm, locale)} mm</td>
            <td><Badge tone={plan.status}>{t(locale, plan.status === 'pending_approval' ? 'irrigation.pending' : 'irrigation.planned')}</Badge></td>
            <td className="table-actions">
              {canApprove && plan.status === 'pending_approval' &&
                <Button disabled={busy} onClick={() => void approve(plan)}>{t(locale, 'irrigation.approve')}</Button>}
              {canApprove && ['planned', 'pending_approval'].includes(plan.status) &&
                <Button disabled={busy} onClick={() => void cancel(plan)}>{t(locale, 'irrigation.cancel')}</Button>}
            </td>
          </tr>)}</tbody>
        </TableCard>
      )}
      <SectionHeader title={t(locale, 'irrigation.done')} />
      {visibleEvents.length === 0 ? <EmptyState>{t(locale, 'irrigation.noEvents')}</EmptyState> : (
        <TableCard><thead><tr><th>{t(locale, 'irrigation.date')}</th><th>{t(locale, 'irrigation.zone')}</th><th>{t(locale, 'irrigation.depth')}</th><th>{t(locale, 'ui.status')}</th></tr></thead>
          <tbody>{visibleEvents.map((event) => <tr key={event.id}>
            <td>{fmtDate(event.eventDate, locale)}</td><td>{zoneName(event.zoneId)}</td>
            <td>{event.volumeL == null ? '—' : `${fmtNum(event.volumeL, locale)} L`} · {fmtNum(event.durationMin, locale)} {t(locale, 'common.minutesShort')}</td>
            <td>{formatEnumLabel(event.quality, locale)}</td>
          </tr>)}</tbody>
        </TableCard>
      )}
      <SectionHeader title={t(locale, 'irrigation.advised')} />
      <TableCard><thead><tr><th>{t(locale, 'irrigation.zone')}</th><th>{t(locale, 'irrigation.advised')}</th></tr></thead>
        <tbody>{zones.filter((zone) => !zoneId || zone.id === zoneId).map((zone) => <tr key={zone.id}>
          <td>{zone.code} · {zone.name}</td><td>{advice[zone.id] == null ? '—' : `${fmtNum(advice[zone.id], locale)} mm`}</td>
        </tr>)}</tbody>
      </TableCard>
    </section>
  )
}

export function CropsPage({ farm, zones, locale, healthBiosecurityEnabled = true, onChanged }: {
  farm: Farm; zones: ZoneSummary[]; locale: Locale; healthBiosecurityEnabled?: boolean; onChanged: () => void
}) {
  const [observations, setObservations] = useState<CropObservation[]>([])
  const [harvests, setHarvests] = useState<HarvestReport[]>([])
  const [timeline, setTimeline] = useState<CropStageTimeline[]>([])
  const [zoneId, setZoneId] = useState(zones[0]?.id ?? '')
  const [tab, setTab] = useState<'observations' | 'harvests' | 'stages' | 'scouting' | 'garden' | 'soil'>('observations')
  const [form, setForm] = useState(false)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [revision, setRevision] = useState(0)
  const [values, setValues] = useState<Record<string, string>>({})
  const [durationValues, setDurationValues] = useState<Record<string, string>>({})
  const canConfigureStages = atLeast(farm.role, 'manager')

  useEffect(() => {
    let current = true
    setError('')
    Promise.all([api.cropObservations(farm.id), api.harvestReports(farm.id), api.cropStageTimeline(farm.id)])
      .then(([obs, cropHarvests, stages]) => {
        if (!current) return
        setObservations(obs); setHarvests(cropHarvests); setTimeline(stages)
        setDurationValues(Object.fromEntries(stages.flatMap((item) => Object.entries(item.durationsDays)
          .map(([stage, days]) => [`${item.cropProfileVersionId}:${stage}`, String(days)]))))
      }).catch((e: unknown) => { if (current) setError(message(e)) })
    return () => { current = false }
  }, [farm.id, revision])

  const saveRecord = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true); setError('')
    const common = { id: uid(), zoneId, observedAt: new Date().toISOString() }
    try {
      if (tab === 'observations') {
        await api.createCropObservation(farm.id, {
          ...common, ecMsCm: values.ec ? Number(values.ec) : null, ph: values.ph ? Number(values.ph) : null,
          doMgL: values.doMgL ? Number(values.doMgL) : null, waterTempC: values.waterTempC ? Number(values.waterTempC) : null,
          problem: values.problem.trim() || null, severity: values.severity || null, note: values.note.trim() || null,
        })
      } else {
        await api.createHarvestReport(farm.id, {
          ...common, quantity: Number(values.quantity), uom: values.uom || 'kg',
          grade: values.grade.trim() || null, note: values.note.trim() || null,
        })
      }
      setValues({}); setForm(false); setRevision((n) => n + 1); onChanged()
    } catch (e2) { setError(message(e2)) } finally { setBusy(false) }
  }

  const setDuration = async (item: CropStageTimeline, stage: string) => {
    const days = Number(durationValues[`${item.cropProfileVersionId}:${stage}`])
    if (!Number.isInteger(days) || days < 1 || days > 730) {
      setError(t(locale, 'crop.durationValidation'))
      return
    }
    setBusy(true); setError('')
    try {
      await api.setCropStageDuration(farm.id, { cropProfileVersionId: item.cropProfileVersionId, stage, durationDays: days })
      setRevision((n) => n + 1)
    } catch (e) { setError(message(e)) } finally { setBusy(false) }
  }

  const zoneName = (id: string) => zones.find((zone) => zone.id === id)?.code ?? id
  const yieldByZone = useMemo(() => {
    const totals = new Map<string, number>()
    for (const report of harvests) {
      const kg = report.uom === 'kg' ? report.quantity : report.uom === 't' ? report.quantity * 1000 : null
      if (kg != null) totals.set(report.zoneId, (totals.get(report.zoneId) ?? 0) + kg)
    }
    return totals
  }, [harvests])

  return (
    <section className="page">
      <PageHeader title={t(locale, 'crop.heading')} actions={tab === 'soil' ? undefined :
        <Button variant="primary" onClick={() => { setValues({}); setForm(true) }}>
          {t(locale, tab === 'harvests' ? 'crop.recordHarvest' : 'crop.recordObservation')}
        </Button>
      } />
      <SprayAdvisory farmId={farm.id} timeZone={farm.timezone} locale={locale} />
      {error && <Notice tone="error">{error}</Notice>}
      <div className="filter-row mb-3">
        <label>{t(locale, 'crop.zone')}<select value={zoneId} onChange={(e) => setZoneId(e.target.value)}>
          {zones.map((zone) => <option key={zone.id} value={zone.id}>{zone.code} · {zone.name}</option>)}
        </select></label>
        <div className="segmented" role="group" aria-label={t(locale, 'crop.heading')}>
          {(['observations', 'harvests', 'stages', ...(healthBiosecurityEnabled ? (['scouting'] as const) : []), 'garden', ...(canAddSoilTest(farm.role) ? (['soil'] as const) : [])] as const).map((id) => (
            <button key={id} type="button" className={tab === id ? 'on' : ''} aria-pressed={tab === id} onClick={() => setTab(id)}>
              {t(locale, id === 'scouting' ? 'crop.scouting' : `crop.${id}`)}
            </button>
          ))}
        </div>
      </div>
      {tab === 'garden' && <HorticultureSection farm={farm} zones={zones} locale={locale} />}
      {tab === 'soil' && <SoilTestSection key={farm.id} farm={farm} zones={zones} locale={locale} initialZoneId={zoneId} onSaved={onChanged} />}
      {tab === 'observations' && (observations.length === 0 ? <EmptyState>{t(locale, 'crop.noObservations')}</EmptyState> : (
        <TableCard><thead><tr><th>{t(locale, 'ui.date')}</th><th>{t(locale, 'crop.zone')}</th><th>{t(locale, 'crop.ec')}</th><th>{t(locale, 'crop.ph')}</th><th>{t(locale, 'crop.problem')}</th><th>{t(locale, 'crop.note')}</th></tr></thead>
          <tbody>{observations.filter((row) => !zoneId || row.zoneId === zoneId).map((row) => <tr key={row.id}>
            <td>{new Date(row.observedAt).toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB')}</td><td>{zoneName(row.zoneId)}</td>
            <td>{row.ecMsCm ?? '—'}</td><td>{row.ph ?? '—'}</td><td>{row.problem ?? '—'}</td><td>{row.note ?? '—'}</td>
          </tr>)}</tbody>
        </TableCard>
      ))}
      {tab === 'harvests' && (harvests.length === 0 ? <EmptyState>{t(locale, 'crop.noHarvests')}</EmptyState> : (
        <TableCard><thead><tr><th>{t(locale, 'ui.date')}</th><th>{t(locale, 'crop.zone')}</th><th>{t(locale, 'crop.quantity')}</th><th>{t(locale, 'crop.grade')}</th><th>{t(locale, 'crop.note')}</th></tr></thead>
          <tbody>{harvests.filter((row) => !zoneId || row.zoneId === zoneId).map((row) => <tr key={row.id}>
            <td>{new Date(row.observedAt).toLocaleDateString(locale === 'id' ? 'id-ID' : 'en-GB')}</td><td>{zoneName(row.zoneId)}</td>
            <td>{fmtNum(row.quantity, locale)} {row.uom}</td><td>{row.grade ?? '—'}</td><td>{row.note ?? '—'}</td>
          </tr>)}</tbody>
        </TableCard>
      ))}
      {tab === 'scouting' && healthBiosecurityEnabled && <HealthScoutingSection farm={farm} zones={zones} locale={locale} />}
      {tab === 'stages' && (
        timeline.length === 0 ? <EmptyState>{t(locale, 'zones.noActiveBatch')}</EmptyState> : (
          <TableCard><thead><tr><th>{t(locale, 'crop.zone')}</th><th>{t(locale, 'dash.crop')}</th><th>{t(locale, 'crop.currentStage')}</th>
            <th>{t(locale, 'crop.nextStage')}</th><th>{t(locale, 'crop.stageDuration')}</th><th>{t(locale, 'dash.yield')}</th></tr></thead>
            <tbody>{timeline.map((item) => <tr key={item.zoneId}>
              <td>{item.zoneCode} · {item.zoneName}</td><td>{formatEnumLabel(item.cropCode, locale)}</td><td>{formatEnumLabel(item.currentStage, locale)}</td>
              <td>{item.upcoming[0] ? `${formatEnumLabel(item.upcoming[0].stage, locale)} · ${fmtDate(item.upcoming[0].expectedOn, locale)}`
                : item.lifecycle.length === 0 ? t(locale, 'crop.noLifecycle') : t(locale, 'crop.noForecast')}</td>
              <td>{canConfigureStages && item.lifecycle.includes(item.currentStage) ? (
                <div className="stage-duration-list">{item.lifecycle.map((stage) => {
                  const key = `${item.cropProfileVersionId}:${stage}`
                  const days = Number(durationValues[key])
                  return <div className="stage-duration-row" key={stage}>
                    <label>{formatEnumLabel(stage, locale)}<input aria-label={`${item.zoneCode} ${stage}`} type="number" min="1" max="730"
                      value={durationValues[key] ?? ''} onChange={(e) => setDurationValues((v) => ({ ...v, [key]: e.target.value }))} /></label>
                    <Button disabled={busy || !Number.isInteger(days) || days < 1 || days > 730}
                      onClick={() => void setDuration(item, stage)}>{t(locale, 'crop.saveDuration')}</Button>
                  </div>
                })}</div>
              ) : item.durationsDays[item.currentStage] ?? '—'}</td>
              <td>{yieldByZone.has(item.zoneId) ? `${fmtNum(yieldByZone.get(item.zoneId)!, locale)} kg` : '—'}</td>
            </tr>)}</tbody>
          </TableCard>
        )
      )}
      {form && tab !== 'soil' && (
        <Card className="mt-4">
          <SectionHeader title={t(locale, tab === 'harvests' ? 'crop.recordHarvest' : 'crop.recordObservation')} />
          <form className="form-grid" onSubmit={(e) => void saveRecord(e)}>
            <label>{t(locale, 'crop.zone')}<select required value={zoneId} onChange={(e) => setZoneId(e.target.value)}>
              {zones.map((zone) => <option key={zone.id} value={zone.id}>{zone.code} · {zone.name}</option>)}
            </select></label>
            {tab === 'observations' ? <>
              {(['ec', 'ph', 'doMgL', 'waterTempC'] as const).map((key) => <label key={key}>{t(locale, `crop.${key}`)}
                <input type="number" step="any" value={values[key] ?? ''} onChange={(e) => setValues((v) => ({ ...v, [key]: e.target.value }))} />
              </label>)}
              <label>{t(locale, 'crop.problem')}<input maxLength={200} value={values.problem ?? ''} onChange={(e) => setValues((v) => ({ ...v, problem: e.target.value }))} /></label>
              <label>{t(locale, 'crop.severity')}<select value={values.severity ?? ''} onChange={(e) => setValues((v) => ({ ...v, severity: e.target.value }))}>
                <option value="">{t(locale, 'common.none')}</option><option value="low">{t(locale, 'severity.low')}</option>
                <option value="medium">{t(locale, 'severity.medium')}</option><option value="high">{t(locale, 'severity.high')}</option>
              </select></label>
            </> : <>
              <label>{t(locale, 'crop.quantity')}<input type="number" min="0" step="any" required value={values.quantity ?? ''} onChange={(e) => setValues((v) => ({ ...v, quantity: e.target.value }))} /></label>
              <label>{t(locale, 'crop.unit')}<select value={values.uom ?? 'kg'} onChange={(e) => setValues((v) => ({ ...v, uom: e.target.value }))}>
                {['kg', 't', 'bunch', 'crate', 'piece'].map((unit) => <option key={unit}>{unit}</option>)}
              </select></label>
              <label>{t(locale, 'crop.grade')}<input maxLength={40} value={values.grade ?? ''} onChange={(e) => setValues((v) => ({ ...v, grade: e.target.value }))} /></label>
            </>}
            <label className="form-span">{t(locale, 'crop.note')}<textarea maxLength={2000} value={values.note ?? ''} onChange={(e) => setValues((v) => ({ ...v, note: e.target.value }))} /></label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
            <Button onClick={() => setForm(false)}>{t(locale, 'ui.cancel')}</Button>
          </form>
        </Card>
      )}
    </section>
  )
}
