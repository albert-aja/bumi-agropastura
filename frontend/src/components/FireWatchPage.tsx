import { useEffect, useMemo, useRef, useState } from 'react'
import { CalendarOff, Flame, Footprints, Gauge, Thermometer } from 'lucide-react'
import { CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import type { FirePatrol, FirePatrolDetail, FireSummary, FireWeather } from '../types/api'
import FireMap, { type FirePoint } from './FireMap'
import FireSettingsCard from './FireSettingsCard'
import PatrolPointsCard from './PatrolPointsCard'
import { Badge, Button, Card, EmptyState, KpiCard, Notice, PageHeader, SectionHeader, SkeletonLoader, TableCard, CardTable } from './ui'

const TONE = { normal: 'ok', watch: 'warn', high: 'bad', unknown: undefined } as const
const DAY_MS = 86_400_000

/** True when the weather date is more than two days behind the summary reference date. */
function isWeatherStale(weatherDate: string, asOf: string): boolean {
  const w = Date.parse(weatherDate), a = Date.parse(asOf)
  return Number.isFinite(w) && Number.isFinite(a) && (a - w) / DAY_MS > 2
}

/** Only the call made last may land, whatever order the answers arrive in. */
export function latestOnly() {
  let last = 0
  return <T,>(work: Promise<T>, done: (value: T) => void, failed: (e: unknown) => void) => {
    const mine = ++last
    work.then((v) => { if (mine === last) done(v) }, (e) => { if (mine === last) failed(e) })
  }
}

/** Canadian FWI breakdown and 14-day trend. Shows numbers without a danger class until limits are confirmed. */
export function FireWeatherCard({ weather, asOf, locale }: { weather: FireWeather; asOf: string; locale: Locale }) {
  const tr = (key: string, params?: Record<string, string | number>) => t(locale, `fire.weather.${key}`, params)
  const stale = isWeatherStale(weather.date, asOf)
  return (
    <Card>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3>{tr('title')}</h3>
        <div className="flex flex-wrap items-center gap-2">
          <span className="muted">{tr('date', { date: weather.date })}</span>
          {weather.settling && <Badge tone="warn">{tr('settling')}</Badge>}
          {stale && <Badge tone="warn">{tr('stale', { date: weather.date })}</Badge>}
        </div>
      </div>
      <p className="muted">{tr('drivers')}</p>
      {weather.settling && <Notice tone="warn">{tr('settlingNote')}</Notice>}
      <div className="grid gap-2 md:grid-cols-6" style={{ marginTop: 8 }}>
        <div><span className="muted">FWI</span><div><strong>{weather.fwi.toFixed(1)}</strong></div></div>
        <div><span className="muted">FFMC</span><div><strong>{weather.ffmc.toFixed(1)}</strong></div></div>
        <div><span className="muted">DMC</span><div><strong>{weather.dmc.toFixed(1)}</strong></div></div>
        <div><span className="muted">DC</span><div><strong>{weather.dc.toFixed(1)}</strong></div></div>
        <div><span className="muted">ISI</span><div><strong>{weather.isi.toFixed(1)}</strong></div></div>
        <div><span className="muted">BUI</span><div><strong>{weather.bui.toFixed(1)}</strong></div></div>
      </div>
      <div className="flex flex-wrap gap-4 muted" style={{ marginTop: 8 }}>
        <span>{tr('temp')}: {weather.tempC.toFixed(1)} °C</span>
        <span>{tr('rh')}: {weather.rhPct.toFixed(0)} %</span>
        <span>{tr('wind')}: {weather.windKmh.toFixed(1)} km/h</span>
        <span>{tr('rain')}: {weather.rain24Mm.toFixed(1)} mm</span>
      </div>
      {weather.history.length > 1 && (
        <div style={{ marginTop: 12 }}>
          <div className="muted" style={{ marginBottom: 4 }}>{tr('chartTitle')}</div>
          <div style={{ width: '100%', height: 180 }}>
            <ResponsiveContainer width="100%" height="100%">
              <LineChart data={weather.history}>
                <CartesianGrid stroke="var(--c-line)" strokeDasharray="3 3" />
                <XAxis dataKey="date" tick={{ fill: 'var(--c-muted)', fontSize: '0.75rem' }} />
                <YAxis tick={{ fill: 'var(--c-muted)', fontSize: '0.75rem' }} />
                <Tooltip />
                <Line type="monotone" dataKey="fwi" stroke="var(--c-warn)" strokeWidth={2} dot={false} />
              </LineChart>
            </ResponsiveContainer>
          </div>
        </div>
      )}
    </Card>
  )
}

/** The dry-day, fire weather and hot spot figures with the notices that explain missing data. */
export function FireSummaryView({ summary, locale, when }: { summary: FireSummary; locale: Locale; when: (iso: string) => string }) {
  const tr = (key: string, params?: Record<string, string | number>) => t(locale, `fire.${key}`, params)
  const fw = summary.fireWeather ?? null
  return (
    <>
      <div className="kpi-grid">
        <KpiCard icon={CalendarOff} label={tr('dryDays')}
          value={summary.level === 'unknown' ? '–' : summary.atLeast ? tr('atLeast', { n: summary.dryDays }) : summary.dryDays}
          hint={tr('upTo', { date: summary.asOf })} />
        <KpiCard icon={Gauge} label={tr('level')} tone={TONE[summary.level]} value={tr(`level.${summary.level}`)} />
        <KpiCard icon={Flame} label={tr('hotspots')} value={summary.hotspotsConfigured && summary.hasCoordinates && summary.lastFetchedAt ? summary.hotspots.length : '–'}
          hint={summary.lastFetchedAt ? tr('fetched', { time: when(summary.lastFetchedAt) }) : tr('never')} />
        <KpiCard icon={Thermometer} label={tr('weather.label')}
          value={fw ? fw.fwi.toFixed(1) : '–'}
          hint={fw ? tr('weather.date', { date: fw.date }) : tr('weather.noData')} />
      </div>
      <p className="muted">{tr('disclaimer', { km: summary.radiusKm ?? 10, watch: summary.watchDays ?? 7, high: summary.highDays ?? 14 })}</p>
      {!summary.hasCoordinates && <Notice tone="warn">{tr('noCoords')}</Notice>}
      {!summary.hotspotsConfigured && <Notice tone="warn">{tr('noKey')}</Notice>}
      {summary.lastStatus === 'failed' && <Notice tone="warn">{tr('failed')}</Notice>}
      {fw && <FireWeatherCard weather={fw} asOf={summary.asOf} locale={locale} />}
    </>
  )
}

export default function FireWatchPage({ farmId, locale, timeZone, canManage = false }: { farmId: string; locale: Locale; timeZone?: string; canManage?: boolean }) {
  const [summary, setSummary] = useState<FireSummary>()
  const [patrols, setPatrols] = useState<FirePatrol[]>([])
  const [detail, setDetail] = useState<FirePatrolDetail>()
  const [error, setError] = useState('')
  const [reload, setReload] = useState(0)
  const latest = useRef(latestOnly()).current
  const tr = (key: string, params?: Record<string, string | number>) => t(locale, `fire.${key}`, params)
  const when = (iso: string) => new Date(iso).toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB', { dateStyle: 'medium', timeStyle: 'short' })
  const fail = (e: unknown) => setError(e instanceof Error ? e.message : String(e))

  const open = (id: string) => {
    setError('')
    latest(api.firePatrol(farmId, id), setDetail, fail)
  }

  useEffect(() => {
    let cancelled = false
    Promise.all([api.fireSummary(farmId), api.firePatrols(farmId)])
      .then(([s, p]) => { if (!cancelled) { setSummary(s); setPatrols(p) } })
      .catch((e) => { if (!cancelled) fail(e) })
    return () => { cancelled = true }
  }, [farmId, reload])

  const hotspotPoints = useMemo<FirePoint[]>(() => {
    if (!summary || summary.lat == null || summary.lon == null) return []
    return [
      { lat: summary.lat, lon: summary.lon, label: tr('title'), kind: 'farm' },
      ...summary.hotspots.map((h): FirePoint => ({ lat: h.lat, lon: h.lon, label: `${h.distanceKm.toFixed(1)} km`, kind: 'hotspot' })),
    ]
  }, [summary, locale])

  const stopPoints = useMemo<FirePoint[]>(() => (detail?.stops ?? []).flatMap((s): FirePoint[] =>
    s.lat == null || s.lon == null ? [] : [{ lat: s.lat, lon: s.lon, label: when(s.at), kind: s.answers.smoke_or_fire ? 'smoke' : 'stop' }]),
  [detail, locale])

  return (
    <section className="page">
      <PageHeader title={tr('title')} description={tr('help')} />
      {error && <Notice tone="error">{error}</Notice>}
      {!summary ? !error && <SkeletonLoader label={t(locale, 'ui.loading')} /> : (
        <>
          <FireSummaryView summary={summary} locale={locale} when={when} />
          <FireSettingsCard farmId={farmId} locale={locale} when={when} onSaved={() => setReload((n) => n + 1)} />

          <SectionHeader title={tr('hotspots')} />
          {hotspotPoints.length > 0 && <FireMap points={hotspotPoints} label={tr('hotspots')} />}
          {summary.hotspots.length === 0 ? summary.hotspotsConfigured && summary.lastFetchedAt && <EmptyState icon={Flame}>{tr('noHotspots')}</EmptyState> : (
            <TableCard>
              <CardTable>
                <thead><tr><th>{tr('seen')}</th><th>{tr('distance')}</th><th>{tr('direction')}</th><th>{tr('confidence')}</th></tr></thead>
                <tbody>
                  {summary.hotspots.map((h) => (
                    <tr key={h.id}><td>{when(h.acquiredAt)}</td><td>{h.distanceKm.toFixed(1)} km</td><td>{tr(`dir.${h.bearing}`)}</td><td>{tr(`confidence.${h.confidence}`)}</td></tr>
                  ))}
                </tbody>
              </CardTable>
            </TableCard>
          )}

          <SectionHeader title={tr('patrols')} />
          <PatrolPointsCard farmId={farmId} farmLat={summary.lat} farmLon={summary.lon} locale={locale} when={when} timeZone={timeZone} canManage={canManage} />
          {patrols.length === 0 ? <EmptyState icon={Footprints}>{tr('noPatrols')}</EmptyState> : (
            <Card>
              {patrols.map((p) => (
                <Button key={p.id} variant="secondary" aria-pressed={detail?.patrol.id === p.id}
                  onClick={() => open(p.id)}>
                  {when(p.startedAt)} · {p.startedByName ?? tr('unknownUser')} · {tr('stops', { n: p.stopCount })}
                  {p.smokeSeen && <Badge tone="bad">{tr('smoke')}</Badge>}
                  {!p.finishedAt && <Badge>{tr('open')}</Badge>}
                </Button>
              ))}
            </Card>
          )}

          {detail && (
            <>
              {stopPoints.length > 0 && <FireMap points={stopPoints} label={tr('patrols')} />}
              {detail.stops.map((s) => (
                <Card key={s.id}>
                  <div className="flex flex-wrap items-center gap-2">
                    <strong>{when(s.at)}</strong>
                    {s.pointName && <Badge>{tr('points.stopPoint', { name: s.pointName })}</Badge>}
                    {s.pointId && s.pointProven === false && <Badge tone="warn">{tr('points.notProven')}</Badge>}
                    {s.pointId && s.pointProven === true && <Badge tone="ok">{tr('points.proven')}</Badge>}
                  </div>
                  <p className="muted">
                    {s.lat == null ? tr('noLocation') : `${s.lat.toFixed(5)}, ${s.lon!.toFixed(5)}`}
                    {s.pointDistanceM != null && ` · ${tr('points.distanceM', { m: Math.round(s.pointDistanceM) })}`}
                  </p>
                  <ul>
                    {Object.entries(s.answers).map(([key, yes]) => <li key={key}>{tr(`q.${key}`)}: <strong>{tr(yes ? 'yes' : 'no')}</strong></li>)}
                  </ul>
                  {s.note && <p>{s.note}</p>}
                  {s.photos.map((photo) => <Photo key={photo.id} farmId={farmId} id={photo.id} alt={tr('photo')} />)}
                </Card>
              ))}
            </>
          )}
        </>
      )}
    </section>
  )
}

/** Photos need the sign-in token, so they are fetched and shown from memory. */
function Photo({ farmId, id, alt }: { farmId: string; id: string; alt: string }) {
  const [url, setUrl] = useState('')
  useEffect(() => {
    let made = ''
    let cancelled = false
    api.attachmentContent(farmId, id).then((blob) => {
      if (cancelled) return
      made = URL.createObjectURL(blob)
      setUrl(made)
    }).catch(() => { /* a missing photo must not hide the stop */ })
    return () => { cancelled = true; if (made) URL.revokeObjectURL(made) }
  }, [farmId, id])
  return url ? <img src={url} alt={alt} style={{ maxWidth: 240, borderRadius: 8 }} /> : null
}
