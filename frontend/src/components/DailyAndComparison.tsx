import { useEffect, useMemo, useState, type FormEvent } from 'react'
import { CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { api } from '../api/client'
import { farmLocalDate } from '../lib/dates'
import './today.css'
import { fmtDate } from '../lib/locale'
import { t, type Locale } from '../i18n'
import type { CropStageTimeline, Farm, IrrigationPlan, MachineRiskItem, ReadingRequest, Snapshot, WorkOrder, ZoneSummary } from '../types/api'
import { MorningPmPrompts } from './MorningPmPrompts'
import BriefingActions, { type BriefingSource } from './BriefingActions'
import { Button, Card, EmptyState, Notice, PageHeader, TableCard, CardTable } from './ui'
import CareEncyclopediaPanel from './CareEncyclopediaPanel'
import { FarmBenchmarkPanel } from './FarmBenchmarkPanel'
import { loadErrorText, loadPerFarm } from '../lib/loads'

type ReadingValues = { rain: string; temp: string; et0: string; soil: string }
const emptyReading = (): ReadingValues => ({ rain: '', temp: '', et0: '', soil: '' })
const valuesFrom = (reading?: ReadingRequest): ReadingValues => reading ? ({
  rain: reading.rainfallMm == null ? '' : String(reading.rainfallMm),
  temp: reading.tempMaxC == null ? '' : String(reading.tempMaxC),
  et0: reading.et0Mm == null ? '' : String(reading.et0Mm),
  soil: reading.soilMoistureMm == null ? '' : String(reading.soilMoistureMm),
}) : emptyReading()
function numberOrNull(value: string, invalidMessage: string) {
  if (value.trim() === '') return null
  const parsed = Number(value)
  if (!Number.isFinite(parsed)) throw new Error(invalidMessage)
  return parsed
}
const colors = ['var(--c-brand)', 'var(--c-water)', 'var(--c-warn)', 'var(--c-info)']
const errorMessage = (e: unknown) => e instanceof Error ? e.message : String(e)

export function MorningRound({ farm, zones, locale, canRun, onChanged, briefing }: {
  farm: Farm; zones: ZoneSummary[]; locale: Locale; canRun: boolean; onChanged: () => void
  briefing?: Omit<BriefingSource, 'farms' | 'zones' | 'locale'>
}) {
  const [date, setDate] = useState(() => farmLocalDate(farm.timezone))
  const [values, setValues] = useState<Record<string, ReadingValues>>({})
  const [sheetZone, setSheetZone] = useState(zones[0]?.id ?? '')
  const [loading, setLoading] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [message, setMessage] = useState('')
  const [attempted, setAttempted] = useState(false)
  const [riskMachines, setRiskMachines] = useState<MachineRiskItem[]>([])

  useEffect(() => {
    let current = true
    api.companyMachineRisk(farm.id, date, 365)
      .then((res) => { if (current) setRiskMachines(res.machines) })
      .catch(() => { if (current) setRiskMachines([]) })
    return () => { current = false }
  }, [farm.id, date])

  useEffect(() => {
    let current = true
    setLoading(true); setError(''); setValues({})
    Promise.all(zones.map((zone) => api.currentReading(farm.id, zone.id, date)))
      .then((readings) => {
        if (current) setValues(Object.fromEntries(zones.map((zone, i) => [zone.id, valuesFrom(readings[i])])))
      }).catch((e: unknown) => { if (current) setError(errorMessage(e)) })
      .finally(() => { if (current) setLoading(false) })
    return () => { current = false }
  }, [farm.id, zones, date])

  const update = (zoneId: string, key: keyof ReadingValues, value: string) =>
    setValues((old) => ({ ...old, [zoneId]: { ...(old[zoneId] ?? emptyReading()), [key]: value } }))
  const saveAndRun = async (e: FormEvent) => {
    e.preventDefault(); setAttempted(true); setBusy(true); setError(''); setMessage('')
    const failures: string[] = []
    let saved = 0
    let completed = 0
    let incomplete = 0
    for (const zone of zones) {
      const row = values[zone.id] ?? emptyReading()
      try {
        await api.saveReading(farm.id, {
          zoneId: zone.id, readingDate: date,
          rainfallMm: numberOrNull(row.rain, t(locale, 'morning.invalidNumber')), rainfallSource: 'manual',
          rainfallQuality: row.rain.trim() ? 'measured' : 'missing',
          tempMaxC: numberOrNull(row.temp, t(locale, 'morning.invalidNumber')), tempMaxSource: 'manual',
          tempMaxQuality: row.temp.trim() ? 'measured' : 'missing',
          et0Mm: numberOrNull(row.et0, t(locale, 'morning.invalidNumber')), et0Source: 'manual',
          et0Quality: row.et0.trim() ? 'measured' : 'missing',
          soilMoistureMm: numberOrNull(row.soil, t(locale, 'morning.invalidNumber')),
          soilMoistureSource: row.soil.trim() ? 'manual' : null,
          soilMoistureQuality: row.soil.trim() ? 'measured' : null,
        })
        saved++
        if (canRun) {
          const result = await api.run(farm.id, zone.id, date, crypto.randomUUID())
          if (result.status === 'completed') completed++
          else if (result.status === 'incomplete') incomplete++
          else failures.push(`${zone.code}: ${result.errorDetail ?? t(locale, 'morning.runFailed')}`)
        }
      } catch (e2) { failures.push(`${zone.code}: ${errorMessage(e2)}`) }
    }
    setBusy(false)
    if (saved > 0) onChanged()
    if (failures.length) {
      setError(t(locale, 'morning.partial', { saved, total: zones.length, failed: failures.join('; '), incomplete }))
    } else {
      setMessage(t(locale, canRun ? 'morning.saved' : 'morning.savedOnly', { count: saved, completed, incomplete }))
      setAttempted(false)
    }
  }

  const briefingFarms = useMemo(() => [farm], [farm])
  const printable = zones.find((zone) => zone.id === sheetZone)
  return (
    <section className="page morning-page">
      <PageHeader title={t(locale, 'morning.heading')} description={t(locale, 'morning.help')}
        actions={<>
          {briefing && <BriefingActions farms={briefingFarms} zones={zones} locale={locale} {...briefing} />}
          <label>{t(locale, 'morning.date')}<input type="date" value={date} onChange={(e) => setDate(e.target.value)} /></label>
          <label>{t(locale, 'morning.print')}<select value={sheetZone} onChange={(e) => setSheetZone(e.target.value)}>
            {zones.map((zone) => <option key={zone.id} value={zone.id}>{zone.code} · {zone.name}</option>)}
          </select></label>
          <Button onClick={() => window.print()}>{t(locale, 'morning.print')}</Button>
        </>} />
      {error && <Notice tone="error">{error}</Notice>}
      {message && <p role="status">{message}</p>}
      {zones.length === 0 ? <EmptyState>{t(locale, 'morning.noZones')}</EmptyState> : (
        <form onSubmit={(e) => void saveAndRun(e)}>
          {loading && <p role="status">{t(locale, 'common.loading')}</p>}
          <TableCard className="morning-table no-print"><thead><tr>
            <th>{t(locale, 'work.zone')}</th><th>{t(locale, 'morning.rain')}</th><th>{t(locale, 'morning.temp')}</th>
            <th>{t(locale, 'morning.et0')}</th><th>{t(locale, 'morning.soil')}</th>
          </tr></thead><tbody>{zones.map((zone) => {
            const row = values[zone.id] ?? emptyReading()
            return <tr key={zone.id}><td><strong>{zone.code}</strong><div className="muted">{zone.name}</div></td>
              {(['rain', 'temp', 'et0', 'soil'] as const).map((key) => <td key={key}>
                <input type="number" step="any" min={key === 'temp' ? undefined : '0'} aria-label={`${zone.code} ${t(locale, `morning.${key}`)}`}
                  value={row[key]} onChange={(e) => update(zone.id, key, e.target.value)} />
              </td>)}
            </tr>
          })}</tbody></TableCard>
          {attempted && !canRun && <p className="muted">{t(locale, 'input.savedOperatorMsg')}</p>}
          <Button type="submit" variant="primary" disabled={busy || loading}>{t(locale, 'morning.saveRun')}</Button>
        </form>
      )}
      <MorningPmPrompts locale={locale} machines={riskMachines} />
      {printable && <div className="print-only daily-sheet">
        <h1>{t(locale, 'morning.heading')} · {farm.name}</h1>
        <h2>{printable.code} · {printable.name} · {date}</h2>
        <CardTable><thead><tr><th>{t(locale, 'morning.rain')}</th><th>{t(locale, 'morning.temp')}</th><th>{t(locale, 'morning.et0')}</th><th>{t(locale, 'morning.soil')}</th></tr></thead>
          <tbody><tr>{(['rain', 'temp', 'et0', 'soil'] as const).map((key) => <td key={key}>{values[printable.id]?.[key] || '________________'}</td>)}</tr></tbody>
        </CardTable>
        <p>{t(locale, 'morning.fieldNotes')}</p><div className="print-lines" />
        <p>{t(locale, 'morning.recordedBy')} ____________________　 {t(locale, 'morning.date')} ____________________</p>
      </div>}
    </section>
  )
}

export function ZoneComparison({ farm, zones, locale }: { farm: Farm; zones: ZoneSummary[]; locale: Locale }) {
  const [selected, setSelected] = useState<string[]>([])
  const [histories, setHistories] = useState<Record<string, Snapshot[]>>({})
  const [error, setError] = useState('')
  useEffect(() => {
    let current = true
    setError('')
    Promise.all(selected.map(async (zoneId) => [zoneId, await api.zoneSnapshots(farm.id, zoneId, 60)] as const))
      .then((result) => { if (current) setHistories(Object.fromEntries(result)) })
      .catch((e: unknown) => { if (current) setError(errorMessage(e)) })
    return () => { current = false }
  }, [farm.id, selected])

  const series = useMemo(() => {
    const allDates = [...new Set(Object.values(histories).flatMap((rows) => rows.map((row) => row.snapshotDate)))].sort()
    return allDates.map((date) => {
      const row: Record<string, string | number | null> = { date }
      selected.forEach((id) => {
        row[id] = histories[id]?.find((snapshot) => snapshot.snapshotDate === date)?.closingMm ?? null
      })
      return row
    })
  }, [histories, selected])
  const toggle = (id: string) => setSelected((old) => old.includes(id)
    ? old.filter((item) => item !== id)
    : old.length < 4 ? [...old, id] : old)
  return (
    <section className="page">
      <PageHeader title={t(locale, 'compare.heading')} description={t(locale, 'compare.help')} />
      {error && <Notice tone="error">{error}</Notice>}
      <Card>
        <div className="compare-zone-list">{zones.map((zone) => <label key={zone.id} className="map-inline-check">
          <input type="checkbox" checked={selected.includes(zone.id)} disabled={!selected.includes(zone.id) && selected.length >= 4}
            onChange={() => toggle(zone.id)} />{zone.code} · {zone.name}
        </label>)}</div>
      </Card>
      {series.length === 0 ? <EmptyState>{t(locale, 'compare.empty')}</EmptyState> : (
        <Card>
          <ResponsiveContainer width="100%" height={360}>
            <LineChart data={series} margin={{ top: 12, right: 18, bottom: 4, left: 0 }}>
              <CartesianGrid stroke="var(--c-line)" vertical={false} />
              <XAxis dataKey="date" tickFormatter={(value) => fmtDate(String(value), locale)} />
              <YAxis unit=" mm" />
              <Tooltip labelFormatter={(value) => fmtDate(String(value), locale)} />
              {selected.map((id, i) => <Line key={id} dataKey={id} name={zones.find((zone) => zone.id === id)?.code ?? id}
                stroke={colors[i]} strokeWidth={2} connectNulls={false} dot={false} isAnimationActive={false} />)}
            </LineChart>
          </ResponsiveContainer>
        </Card>
      )}
      <FarmBenchmarkPanel locale={locale} />
    </section>
  )
}

export function FieldGuide({ locale }: { locale: Locale }) {
  return <section className="page">
    <PageHeader title={t(locale, 'help.heading')} />
    <div className="guide-grid">
      {(['fieldCapacity', 'wiltingPoint', 'etc', 'ndvi'] as const).map((key) => (
        <Card key={key}><h3>{t(locale, `help.${key}`)}</h3><p>{t(locale, `help.${key}Text`)}</p></Card>
      ))}
      <Notice tone="warn">{t(locale, 'help.advisory')}</Notice>
    </div>
    <CareEncyclopediaPanel locale={locale} />
  </section>
}

export function IncompleteQueue({ farms, zones, locale, onOpenZone, onNavigate }: {
  farms: Farm[]; zones: ZoneSummary[]; locale: Locale
  onOpenZone: (zoneId: string) => void
  onNavigate: (view: 'Irrigation' | 'Work' | 'Crops', farmId: string) => void
}) {
  const [missing, setMissing] = useState<string[]>([])
  const [pending, setPending] = useState<Array<{ farmId: string; plan: IrrigationPlan }>>([])
  const [overdue, setOverdue] = useState<Array<{ farmId: string; order: WorkOrder }>>([])
  const [incomplete, setIncomplete] = useState<string[]>([])
  const [stages, setStages] = useState<Array<{ farmId: string; timeline: CropStageTimeline }>>([])
  const [errors, setErrors] = useState<string[]>([])
  useEffect(() => {
    let current = true
    setErrors([])
    const today = new Map(farms.map((farm) => [farm.id, farmLocalDate(farm.timezone)]))
    loadPerFarm(farms, async (farm) => {
      const own = zones.filter((zone) => zone.farmId === farm.id)
      const [readings, plans, tasks, histories, stages] = await Promise.all([
        Promise.all(own.map(async (zone) => [zone.id, await api.currentReading(farm.id, zone.id, today.get(farm.id)!)] as const)),
        api.irrigationPlans(farm.id).then((items) =>
          items.filter((item) => item.status === 'pending_approval').map((plan) => ({ farmId: farm.id, plan }))),
        api.workOrders(farm.id).then((items) =>
          items.filter((item) => item.dueDate != null && item.dueDate < today.get(farm.id)! && ['assigned', 'in_progress'].includes(item.status))
            .map((order) => ({ farmId: farm.id, order }))),
        Promise.all(own.map(async (zone) => [zone.id, await api.zoneSnapshots(farm.id, zone.id, 30)] as const)),
        api.cropStageTimeline(farm.id),
      ])
      return { farmId: farm.id, readings, plans, tasks, histories, stages }
    }).then(({ loaded, failed }) => {
      if (!current) return
      setErrors(failed.map(({ farm, error }) => `${t(locale, 'ui.farmFailed', { farm: farm.name })} ${loadErrorText(error, locale)}`))
      const readings = loaded.flatMap((f) => f.readings)
      const plans = loaded.map((f) => f.plans)
      const tasks = loaded.map((f) => f.tasks)
      const histories = loaded.flatMap((f) => f.histories)
      setMissing(readings.filter(([, reading]) => !reading).map(([id]) => id))
      setPending(plans.flat())
      setOverdue(tasks.flat())
      setIncomplete(histories.filter(([, items]) => items[0]?.acceptanceStatus === 'incomplete').map(([id]) => id))
      setStages(loaded.flatMap(({ farmId, stages }) => stages.filter((row) => row.upcoming.length > 0)
        .map((timeline) => ({ farmId, timeline }))))
    })
    return () => { current = false }
  }, [farms, zones, locale])
  const cards = [
    [t(locale, 'today.missing'), missing.length],
    [t(locale, 'today.pendingPlans'), pending.length],
    [t(locale, 'today.overdue'), overdue.length],
    [t(locale, 'today.incomplete'), incomplete.length],
    [t(locale, 'today.stage'), stages.length],
  ] as const
  return <div className="today-queue">
    {errors.map((error) => <Notice key={error} tone="error">{error}</Notice>)}
    <div className="kpi-grid">{cards.map(([label, value]) => <Card className="today-summary-card" key={label}><strong>{label}</strong><div className="kpi-value">{value}</div></Card>)}</div>
    {missing.length + pending.length + overdue.length + incomplete.length + stages.length === 0 && <p>{t(locale, 'today.noItems')}</p>}
    {missing.length > 0 && <section className="today-section"><strong>{t(locale, 'today.missing')}:</strong><ul>{missing.map((id) => {
      const zone = zones.find((item) => item.id === id)
      return <li key={id}><button type="button" className="link-btn" onClick={() => onOpenZone(id)}>{zone?.code ?? id} · {zone?.name ?? ''}</button></li>
    })}</ul></section>}
    {pending.length > 0 && <section className="today-section"><strong>{t(locale, 'today.pendingPlans')}:</strong><ul>{pending.map(({ farmId, plan }) => (
      <li key={plan.id}><button type="button" className="link-btn" onClick={() => onNavigate('Irrigation', farmId)}>
        {zones.find((zone) => zone.id === plan.zoneId)?.code ?? plan.zoneId} · {fmtDate(plan.planDate, locale)}
      </button></li>
    ))}</ul></section>}
    {overdue.length > 0 && <section className="today-section"><strong>{t(locale, 'today.overdue')}:</strong><ul>{overdue.map(({ farmId, order }) => (
      <li key={order.id}><button type="button" className="link-btn" onClick={() => onNavigate('Work', farmId)}>{order.title}</button></li>
    ))}</ul></section>}
    {incomplete.length > 0 && <section className="today-section"><strong>{t(locale, 'today.incomplete')}:</strong><ul>{incomplete.map((id) => (
      <li key={id}><button type="button" className="link-btn" onClick={() => onOpenZone(id)}>{zones.find((zone) => zone.id === id)?.code ?? id}</button></li>
    ))}</ul></section>}
    {stages.length > 0 && <section className="today-section"><strong>{t(locale, 'today.stage')}:</strong><ul>{stages.map(({ farmId, timeline }) => (
      <li key={timeline.zoneId}><button type="button" className="link-btn" onClick={() => onNavigate('Crops', farmId)}>
        {timeline.zoneCode}: {timeline.upcoming[0].stage} · {fmtDate(timeline.upcoming[0].expectedOn, locale)}
      </button></li>
    ))}</ul></section>}
  </div>
}
