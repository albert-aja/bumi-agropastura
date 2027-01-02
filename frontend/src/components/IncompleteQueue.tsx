import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { farmLocalDate } from '../lib/dates'
import './today.css'
import { fmtDate } from '../lib/locale'
import { t, type Locale } from '../i18n'
import type { CropStageTimeline, Farm, IrrigationPlan, WorkOrder, ZoneSummary } from '../types/api'
import { Card, Notice } from './ui'
import { loadErrorText, loadPerFarm } from '../lib/loads'

export default function IncompleteQueue({ farms, zones, locale, onOpenZone, onNavigate }: {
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
        api.currentReadings(farm.id, today.get(farm.id)!).then((byZone) => own.map((zone) => [zone.id, byZone[zone.id]] as const)),
        api.irrigationPlans(farm.id).then((items) =>
          items.filter((item) => item.status === 'pending_approval').map((plan) => ({ farmId: farm.id, plan }))),
        api.workOrders(farm.id).then((items) =>
          items.filter((item) => item.dueDate != null && item.dueDate < today.get(farm.id)! && ['assigned', 'in_progress'].includes(item.status))
            .map((order) => ({ farmId: farm.id, order }))),
        api.farmSnapshots(farm.id, 30).then((byZone) => own.map((zone) => [zone.id, byZone[zone.id] ?? []] as const)),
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
