import { useEffect, useMemo, useState } from 'react'
import { CalendarDays, ChevronLeft, ChevronRight } from 'lucide-react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { formatEnumLabel } from '../lib/format'
import type { Farm, IrrigationPlan, VaccinationDueRow, WorkOrder, ZoneSummary } from '../types/api'
import { Badge, Button, Card, EmptyState, Notice, PageHeader } from './ui'

export interface CalendarEvent {
  id: string
  date: string // YYYY-MM-DD
  kind: 'work_order' | 'irrigation' | 'vaccination'
  title: string
  detail: string
  tone: 'INFO' | 'WARNING' | 'CRITICAL' | 'OK'
}

export function monthGrid(year: number, monthIndex: number): (string | null)[] {
  const first = new Date(Date.UTC(year, monthIndex, 1))
  const startOffset = (first.getUTCDay() + 6) % 7 // Monday = 0
  const daysInMonth = new Date(Date.UTC(year, monthIndex + 1, 0)).getUTCDate()
  const cells: (string | null)[] = Array.from({ length: startOffset }, () => null)
  for (let d = 1; d <= daysInMonth; d += 1) {
    const mm = String(monthIndex + 1).padStart(2, '0')
    const dd = String(d).padStart(2, '0')
    cells.push(`${year}-${mm}-${dd}`)
  }
  while (cells.length % 7 !== 0) cells.push(null)
  return cells
}

export function groupEventsByDate(events: CalendarEvent[]): Map<string, CalendarEvent[]> {
  const map = new Map<string, CalendarEvent[]>()
  for (const ev of events) {
    const list = map.get(ev.date) ?? []
    list.push(ev)
    map.set(ev.date, list)
  }
  return map
}

function todayIso(): string {
  return new Date().toISOString().slice(0, 10)
}

function buildWorkOrderEvents(orders: WorkOrder[], locale: Locale): CalendarEvent[] {
  return orders
    .filter((o) => Boolean(o.dueDate) && o.status !== 'cancelled')
    .map((o) => ({
      id: `wo:${o.id}`,
      date: (o.dueDate ?? '').slice(0, 10),
      kind: 'work_order',
      title: o.title,
      detail: o.targetName ? `${o.targetName} · ${formatEnumLabel(o.status, locale)}` : formatEnumLabel(o.status, locale),
      tone: o.status === 'completed' ? 'OK' : o.priority === 'high' ? 'CRITICAL' : 'INFO',
    }))
}

function buildIrrigationEvents(plans: IrrigationPlan[], zoneMap: Map<string, ZoneSummary>, locale: Locale): CalendarEvent[] {
  return plans
    .filter((p) => Boolean(p.planDate) && p.status !== 'cancelled' && p.status !== 'rejected')
    .map((p) => {
      const z = zoneMap.get(p.zoneId)
      const label = z ? `${z.code} · ${z.name}` : p.zoneId
      return {
        id: `irr:${p.id}`,
        date: p.planDate.slice(0, 10),
        kind: 'irrigation',
        title: `${label} (${p.plannedDepthMm} mm)`,
        detail: formatEnumLabel(p.status, locale),
        tone: p.status === 'completed' ? 'OK' : 'INFO',
      }
    })
}

function buildVaccinationEvents(rows: VaccinationDueRow[], locale: Locale): CalendarEvent[] {
  return rows
    .filter((r) => Boolean(r.dueOn))
    .map((r, idx) => ({
      id: `vac:${r.groupId}:${r.disease}:${r.animalId ?? idx}`,
      date: (r.dueOn ?? '').slice(0, 10),
      kind: 'vaccination',
      title: `${r.groupName} · ${formatEnumLabel(r.disease, locale)}`,
      detail: formatEnumLabel(r.state, locale),
      tone: r.state === 'OVERDUE' ? 'CRITICAL' : 'WARNING',
    }))
}

export default function OperationsCalendar({
  farm,
  zones,
  modules,
  locale,
}: {
  farm: Farm
  zones: ZoneSummary[]
  modules?: Record<string, boolean>
  locale: Locale
}) {
  const initial = new Date()
  const [cursor, setCursor] = useState({ year: initial.getUTCFullYear(), month: initial.getUTCMonth() })
  const [selectedDate, setSelectedDate] = useState<string>(todayIso())
  const [events, setEvents] = useState<CalendarEvent[]>([])
  const [loading, setLoading] = useState(true)
  const [errors, setErrors] = useState<string[]>([])

  const zoneMap = useMemo(() => new Map(zones.map((z) => [z.id, z])), [zones])

  useEffect(() => {
    let active = true
    setLoading(true)
    setErrors([])
    const tasks: Promise<{ label: string; items: CalendarEvent[] }>[] = []
    if (modules?.field_ops !== false) {
      tasks.push(
        api.workOrders(farm.id).then((rows) => ({
          label: t(locale, 'calendar.kind.work_order'),
          items: buildWorkOrderEvents(rows, locale),
        })),
      )
    }
    if (modules?.water_iot !== false) {
      tasks.push(
        api.irrigationPlans(farm.id, false).then((rows) => ({
          label: t(locale, 'calendar.kind.irrigation'),
          items: buildIrrigationEvents(rows, zoneMap, locale),
        })),
      )
    }
    if (modules?.livestock !== false) {
      tasks.push(
        api.vaccinationDue(farm.id).then((due) => ({
          label: t(locale, 'calendar.kind.vaccination'),
          items: buildVaccinationEvents(due.rows, locale),
        })),
      )
    }
    Promise.allSettled(tasks).then((results) => {
      if (!active) return
      const nextEvents: CalendarEvent[] = []
      const nextErrors: string[] = []
      for (const r of results) {
        if (r.status === 'fulfilled') {
          nextEvents.push(...r.value.items)
        } else {
          nextErrors.push(r.reason instanceof Error ? r.reason.message : String(r.reason))
        }
      }
      setEvents(nextEvents)
      setErrors(nextErrors)
      setLoading(false)
    })
    return () => { active = false }
  }, [farm.id, locale, modules?.field_ops, modules?.livestock, modules?.water_iot, zoneMap])

  const cells = useMemo(() => monthGrid(cursor.year, cursor.month), [cursor.year, cursor.month])
  const byDate = useMemo(() => groupEventsByDate(events), [events])
  const selectedEvents = byDate.get(selectedDate) ?? []
  const monthLabel = new Intl.DateTimeFormat(locale === 'id' ? 'id-ID' : 'en-US', {
    month: 'long',
    year: 'numeric',
    timeZone: 'UTC',
  }).format(new Date(Date.UTC(cursor.year, cursor.month, 1)))
  const weekdayLabels = useMemo(() => {
    const fmt = new Intl.DateTimeFormat(locale === 'id' ? 'id-ID' : 'en-US', { weekday: 'short', timeZone: 'UTC' })
    return Array.from({ length: 7 }, (_, i) => fmt.format(new Date(Date.UTC(2024, 0, 1 + i)))) // Mon..Sun
  }, [locale])
  const today = todayIso()

  const stepMonth = (delta: number) => {
    setCursor((prev) => {
      const next = new Date(Date.UTC(prev.year, prev.month + delta, 1))
      return { year: next.getUTCFullYear(), month: next.getUTCMonth() }
    })
  }
  const jumpToday = () => {
    const now = new Date()
    setCursor({ year: now.getUTCFullYear(), month: now.getUTCMonth() })
    setSelectedDate(todayIso())
  }

  return (
    <section className="page">
      <PageHeader
        title={t(locale, 'calendar.heading')}
        description={t(locale, 'calendar.help')}
        actions={
          <div className="flex flex-wrap items-center gap-2">
            <Button type="button" variant="secondary" icon={ChevronLeft} aria-label={t(locale, 'calendar.prevMonth')} onClick={() => stepMonth(-1)}>
              {t(locale, 'calendar.prevMonth')}
            </Button>
            <Button type="button" variant="secondary" onClick={jumpToday}>
              {t(locale, 'calendar.today')}
            </Button>
            <Button type="button" variant="secondary" icon={ChevronRight} aria-label={t(locale, 'calendar.nextMonth')} onClick={() => stepMonth(1)}>
              {t(locale, 'calendar.nextMonth')}
            </Button>
          </div>
        }
      />
      {errors.length > 0 && <Notice tone="warn">{errors.join(' · ')}</Notice>}
      <Card>
        <div className="mb-3 flex items-center justify-between gap-2">
          <h3 className="m-0 flex items-center gap-2"><CalendarDays size={18} aria-hidden="true" />{monthLabel}</h3>
          <div className="flex flex-wrap gap-2">
            <Badge tone="INFO">{t(locale, 'calendar.kind.work_order')}</Badge>
            <Badge tone="OK">{t(locale, 'calendar.kind.irrigation')}</Badge>
            <Badge tone="WARNING">{t(locale, 'calendar.kind.vaccination')}</Badge>
          </div>
        </div>
        {loading ? (
          <p className="muted">{t(locale, 'common.loading')}</p>
        ) : (
          <div className="ops-calendar-grid" role="grid" aria-label={monthLabel}>
            {weekdayLabels.map((wd) => (
              <div key={wd} className="ops-calendar-weekday" role="columnheader">{wd}</div>
            ))}
            {cells.map((iso, idx) => {
              if (!iso) return <div key={`empty-${idx}`} className="ops-calendar-cell ops-calendar-cell--empty" aria-hidden="true" />
              const dayEvents = byDate.get(iso) ?? []
              const dayNum = Number(iso.slice(8, 10))
              const isSelected = iso === selectedDate
              const isToday = iso === today
              return (
                <button
                  key={iso}
                  type="button"
                  onClick={() => setSelectedDate(iso)}
                  className={`ops-calendar-cell${isSelected ? ' is-selected' : ''}${isToday ? ' is-today' : ''}`}
                  aria-pressed={isSelected}
                  aria-label={`${iso} (${dayEvents.length})`}
                >
                  <span className="ops-calendar-day">{dayNum}</span>
                  {dayEvents.length > 0 && (
                    <span className="ops-calendar-dots">
                      {dayEvents.slice(0, 3).map((ev) => (
                        <Badge key={ev.id} tone={ev.tone}>{ev.title}</Badge>
                      ))}
                      {dayEvents.length > 3 && <small className="muted">+{dayEvents.length - 3}</small>}
                    </span>
                  )}
                </button>
              )
            })}
          </div>
        )}
      </Card>
      <Card>
        <h3 className="mt-0">{t(locale, 'calendar.dayHeading', { date: selectedDate })}</h3>
        {selectedEvents.length === 0 ? (
          <EmptyState icon={CalendarDays}>{t(locale, 'calendar.dayEmpty')}</EmptyState>
        ) : (
          <ul className="m-0 list-none space-y-2 p-0">
            {selectedEvents.map((ev) => (
              <li key={ev.id} className="flex flex-wrap items-center justify-between gap-2 border-b pb-2">
                <div>
                  <strong>{ev.title}</strong>
                  <div className="muted">{ev.detail}</div>
                </div>
                <Badge tone={ev.tone}>{t(locale, `calendar.kind.${ev.kind}`)}</Badge>
              </li>
            ))}
          </ul>
        )}
      </Card>
    </section>
  )
}
