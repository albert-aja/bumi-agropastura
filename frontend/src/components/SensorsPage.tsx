import { fmtNum } from '../lib/locale'
import { useEffect, useRef, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import type { Farm, SensorPlace, SensorReading } from '../types/api'
import PlaceForm, { AddPlaceButtons, canManage, type PlaceKind } from './PlaceForm'
import SensorDrawer from './SensorDrawer'
import UnconfirmedNotice from './UnconfirmedNotice'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, SkeletonLoader } from './ui'

export interface PlaceEntry { farmId: string; farmName?: string; place: SensorPlace }

const REFRESH_MS = 60_000
/** Values that could not be refreshed for this long are no longer presented as current. */
const TRUST_MS = 3 * 60_000
const GROUPS = ['tank', 'cold_room', 'herd_pen', 'warehouse', 'pump', 'zone', 'irrigation_line']
const RANK = { critical: 0, warning: 1, ok: 2, none: 3 }
const TONE = { ok: 'OK', warning: 'WARNING', critical: 'CRITICAL', none: 'nodata' }

export function sortPlaces(entries: PlaceEntry[]): PlaceEntry[] {
  return [...entries].sort((a, b) => GROUPS.indexOf(a.place.targetType) - GROUPS.indexOf(b.place.targetType)
    || RANK[a.place.level] - RANK[b.place.level] || a.place.name.localeCompare(b.place.name))
}

/** A farm that fails keeps what it showed before: a blank page would hide the last known trouble. */
export async function loadSensors(farmIds: string[], fetch: (farmId: string) => Promise<SensorPlace[]>,
  previous: Record<string, SensorPlace[]>, previousAt: Record<string, Date> = {}) {
  const byFarm: Record<string, SensorPlace[]> = {}
  const loadedAt: Record<string, Date> = {}
  let failed = false
  await Promise.all(farmIds.map(async (id) => {
    try {
      byFarm[id] = await fetch(id)
      loadedAt[id] = new Date()
    } catch {
      failed = true
      if (previous[id]) { byFarm[id] = previous[id]; loadedAt[id] = previousAt[id] }
    }
  }))
  return { byFarm, loadedAt, failed }
}

/** The server judged these values when they were fetched; long after that, "OK" would be a guess. */
export function expire(places: SensorPlace[], loadedAt: Date, now: Date): SensorPlace[] {
  if (now.getTime() - loadedAt.getTime() <= TRUST_MS) return places
  return places.map((p) => ({
    ...p, level: 'none', missing: true,
    readings: p.readings.map((r) => ({ ...r, stale: true, level: 'none' })),
  }))
}

function age(ts: string, now: Date, locale: Locale): string {
  const minutes = Math.max(0, Math.floor((now.getTime() - new Date(ts).getTime()) / 60_000))
  if (minutes < 60) return t(locale, 'devices.minAgo', { n: minutes })
  if (minutes < 48 * 60) return t(locale, 'devices.hoursAgo', { n: Math.floor(minutes / 60) })
  return t(locale, 'devices.daysAgo', { n: Math.floor(minutes / 1440) })
}

export const unitText = (unit: string, locale: Locale) =>
  unit === 'eggs' ? t(locale, 'sensors.unit.eggs') : unit === 'deg' ? '°' : unit

export function readingText(r: SensorReading, locale: Locale): string {
  if (r.kind === 'flag') {
    const [on, off] = r.channel === 'door_open' ? ['sensors.open', 'sensors.closed'] : ['sensors.on', 'sensors.off']
    return t(locale, r.value >= 0.5 ? on : off)
  }
  const value = `${fmtNum(r.value, locale)} ${unitText(r.unit, locale)}`
  // an old total may be yesterday's: its age is shown beside it instead
  return r.kind === 'total' && !r.stale ? `${value} ${t(locale, 'sensors.today')}` : value
}

/** The words for a whole place: its level, or why it has none. */
function status(p: SensorPlace): { tone: string; key: string } | null {
  if (p.level !== 'none') return { tone: TONE[p.level], key: `sensors.level.${p.level}` }
  if (p.sensors === 0) return { tone: TONE.none, key: 'sensors.noSensor' }
  if (p.missing || p.readings.every((r) => r.stale)) return { tone: TONE.none, key: 'sensors.noData' }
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
  const lastAt = useRef<Record<string, Date>>({})
  const [open, setOpen] = useState<PlaceEntry | null>(null)
  const [form, setForm] = useState<{ kind: PlaceKind; farmId?: string; placeId?: string } | null>(null)
  const [reload, setReload] = useState(0)
  const ids = farms.map((f) => f.id).join(',')

  useEffect(() => {
    let live = true
    const load = async () => {
      const result = await loadSensors(ids.split(',').filter(Boolean), api.sensors, last.current, lastAt.current)
      if (!live) return
      last.current = result.byFarm
      lastAt.current = result.loadedAt
      setByFarm(result.byFarm)
      setFailed(result.failed)
    }
    void load()
    const timer = setInterval(() => void load(), REFRESH_MS)
    return () => { live = false; clearInterval(timer) }
  }, [ids, reload])

  const now = new Date()
  const entries = farms.flatMap((f) => expire(byFarm?.[f.id] ?? [], lastAt.current[f.id] ?? now, now).map((place) => (
    { farmId: f.id, farmName: farms.length > 1 ? f.name : undefined, place })))
  const oldest = Object.values(lastAt.current).sort((a, b) => a.getTime() - b.getTime())[0]

  return (
    <section className="page">
      <UnconfirmedNotice farmIds={farms.map((f) => f.id)} prefixes={['telemetry.']} locale={locale} />
      <AddPlaceButtons farms={farms} locale={locale} onAdd={(kind) => setForm({ kind })} />
      {failed && (
        <Notice tone="error">
          {oldest ? t(locale, 'sensors.loadFailed', { time: oldest.toLocaleTimeString(locale === 'id' ? 'id-ID' : 'en-GB') })
            : t(locale, 'sensors.loadNone')}{' '}
          <button type="button" className="link-btn" onClick={() => setReload((n) => n + 1)}>{t(locale, 'sensors.retry')}</button>
        </Notice>
      )}
      {byFarm === null ? <SkeletonLoader rows={5} label={t(locale, 'ui.loading')} />
        : (failed && entries.length === 0) ? null
        : <SensorCards entries={entries} locale={locale} now={now} onOpen={setOpen} actions={(entry) => {
          const kind = entry.place.targetType
          if (kind !== 'tank' && kind !== 'cold_room') return null
          const farm = farms.find((f) => f.id === entry.farmId)
          return farm && canManage(farm) && (
            <Button onClick={() => setForm({ kind, farmId: entry.farmId, placeId: entry.place.targetId })}>{t(locale, 'sensors.edit')}</Button>
          )
        }} />}
      {open && <SensorDrawer farmId={open.farmId} place={open.place} timeZone={farms.find((f) => f.id === open.farmId)?.timezone} locale={locale} onClose={() => setOpen(null)} />}
      {form && <PlaceForm farms={farms} {...form} locale={locale} onClose={() => setForm(null)}
        onSaved={() => { setForm(null); setReload((n) => n + 1) }} />}
    </section>
  )
}
