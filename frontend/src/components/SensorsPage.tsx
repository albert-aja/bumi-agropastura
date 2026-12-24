import { useEffect, useRef, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import type { Farm, SensorPlace, SensorReading } from '../types/api'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, SkeletonLoader } from './ui'

export interface PlaceEntry { farmId: string; farmName?: string; place: SensorPlace }

const REFRESH_MS = 60_000
const GROUPS = ['tank', 'cold_room', 'herd_pen', 'warehouse', 'pump', 'zone', 'irrigation_line']
const RANK = { critical: 0, warning: 1, ok: 2, none: 3 }
const TONE = { ok: 'OK', warning: 'WARNING', critical: 'CRITICAL', none: 'incomplete' }

export function sortPlaces(entries: PlaceEntry[]): PlaceEntry[] {
  return [...entries].sort((a, b) => GROUPS.indexOf(a.place.targetType) - GROUPS.indexOf(b.place.targetType)
    || RANK[a.place.level] - RANK[b.place.level] || a.place.name.localeCompare(b.place.name))
}

/** A farm that fails keeps what it showed before: a blank page would hide the last known trouble. */
export async function loadSensors(farmIds: string[], fetch: (farmId: string) => Promise<SensorPlace[]>,
  previous: Record<string, SensorPlace[]>): Promise<{ byFarm: Record<string, SensorPlace[]>; failed: boolean }> {
  const byFarm: Record<string, SensorPlace[]> = {}
  let failed = false
  await Promise.all(farmIds.map(async (id) => {
    try {
      byFarm[id] = await fetch(id)
    } catch {
      failed = true
      if (previous[id]) byFarm[id] = previous[id]
    }
  }))
  return { byFarm, failed }
}

function age(ts: string, now: Date, locale: Locale): string {
  const minutes = Math.max(0, Math.floor((now.getTime() - new Date(ts).getTime()) / 60_000))
  if (minutes < 60) return t(locale, 'devices.minAgo', { n: minutes })
  if (minutes < 48 * 60) return t(locale, 'devices.hoursAgo', { n: Math.floor(minutes / 60) })
  return t(locale, 'devices.daysAgo', { n: Math.floor(minutes / 1440) })
}

export function readingText(r: SensorReading, locale: Locale): string {
  if (r.kind === 'flag') {
    const [on, off] = r.channel === 'door_open' ? ['sensors.open', 'sensors.closed'] : ['sensors.on', 'sensors.off']
    return t(locale, r.value >= 0.5 ? on : off)
  }
  const value = `${Math.round(r.value * 100) / 100} ${r.unit}`
  return r.kind === 'total' ? `${value} ${t(locale, 'sensors.today')}` : value
}

/** The words for a whole place: its level, or why it has none. */
function status(p: SensorPlace): { tone: string; key: string } | null {
  if (p.level !== 'none') return { tone: TONE[p.level], key: `sensors.level.${p.level}` }
  if (p.sensors === 0) return { tone: TONE.none, key: 'sensors.noSensor' }
  if (p.readings.every((r) => r.stale)) return { tone: TONE.none, key: 'sensors.noData' }
  return null
}

export function SensorCards({ entries, locale, now, onOpen, actions }: {
  entries: PlaceEntry[]
  locale: Locale
  now: Date
  onOpen: (entry: PlaceEntry) => void
  actions?: (entry: PlaceEntry) => React.ReactNode
}) {
  if (entries.length === 0) return <EmptyState>{t(locale, 'sensors.empty')}</EmptyState>
  const sorted = sortPlaces(entries)
  return (
    <>
      {GROUPS.map((group) => {
        const inGroup = sorted.filter((e) => e.place.targetType === group)
        if (inGroup.length === 0) return null
        return (
          <section key={group}>
            <SectionHeader title={t(locale, `sensors.place.${group}`)} />
            <div className="grid gap-3 md:grid-cols-2 xl:grid-cols-3">
              {inGroup.map((entry) => {
                const p = entry.place
                const s = status(p)
                return (
                  <Card key={p.targetId}>
                    <div className="flex items-start justify-between gap-2">
                      <div>
                        <strong>{p.name}</strong>
                        {entry.farmName && <div className="muted">{entry.farmName}</div>}
                      </div>
                      {s && <Badge tone={s.tone}>{t(locale, s.key)}</Badge>}
                    </div>
                    <dl className="my-2">
                      {p.readings.map((r) => (
                        <div key={r.channel} className={`flex justify-between gap-2 ${r.stale ? 'muted' : ''}`}>
                          <dt>{t(locale, `sensors.channel.${r.channel}`)}</dt>
                          <dd>
                            {readingText(r, locale)}
                            {r.stale && ` · ${age(r.ts, now, locale)}`}
                            {(r.level === 'warning' || r.level === 'critical') && (
                              <> <Badge tone={TONE[r.level]}>{t(locale, `sensors.level.${r.level}`)}</Badge></>
                            )}
                          </dd>
                        </div>
                      ))}
                    </dl>
                    <div className="flex gap-2">
                      {p.readings.length > 0 && <Button onClick={() => onOpen(entry)}>{t(locale, 'sensors.details')}</Button>}
                      {actions?.(entry)}
                    </div>
                  </Card>
                )
              })}
            </div>
          </section>
        )
      })}
    </>
  )
}

export default function SensorsPage({ farms, locale }: { farms: Farm[]; locale: Locale }) {
  const [byFarm, setByFarm] = useState<Record<string, SensorPlace[]> | null>(null)
  const [failed, setFailed] = useState(false)
  const last = useRef<Record<string, SensorPlace[]>>({})
  const ids = farms.map((f) => f.id).join(',')

  useEffect(() => {
    let live = true
    const load = async () => {
      const result = await loadSensors(ids.split(',').filter(Boolean), api.sensors, last.current)
      if (!live) return
      last.current = result.byFarm
      setByFarm(result.byFarm)
      setFailed(result.failed)
    }
    void load()
    const timer = setInterval(() => void load(), REFRESH_MS)
    return () => { live = false; clearInterval(timer) }
  }, [ids])

  const entries = farms.flatMap((f) => (byFarm?.[f.id] ?? []).map((place) => (
    { farmId: f.id, farmName: farms.length > 1 ? f.name : undefined, place })))

  return (
    <section className="page">
      {failed && <Notice tone="error">{t(locale, 'sensors.loadFailed')}</Notice>}
      {byFarm === null ? <SkeletonLoader rows={5} label={t(locale, 'ui.loading')} />
        : (failed && entries.length === 0) ? null
        : <SensorCards entries={entries} locale={locale} now={new Date()} onOpen={() => {}} />}
    </section>
  )
}
