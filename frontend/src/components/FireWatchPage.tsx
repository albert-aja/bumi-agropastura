import { useEffect, useMemo, useRef, useState } from 'react'
import { CalendarOff, Flame, Footprints, Gauge } from 'lucide-react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import type { FirePatrol, FirePatrolDetail, FireSummary } from '../types/api'
import FireMap, { type FirePoint } from './FireMap'
import FireSettingsCard from './FireSettingsCard'
import { Badge, Button, Card, EmptyState, KpiCard, Notice, PageHeader, SectionHeader, SkeletonLoader, TableCard } from './ui'

const TONE = { normal: 'ok', watch: 'warn', high: 'bad', unknown: undefined } as const

/** Only the call made last may land, whatever order the answers arrive in. */
export function latestOnly() {
  let last = 0
  return <T,>(work: Promise<T>, done: (value: T) => void, failed: (e: unknown) => void) => {
    const mine = ++last
    work.then((v) => { if (mine === last) done(v) }, (e) => { if (mine === last) failed(e) })
  }
}

/** The dry-day and hot spot figures with the notices that explain missing data. */
export function FireSummaryView({ summary, locale, when }: { summary: FireSummary; locale: Locale; when: (iso: string) => string }) {
  const tr = (key: string, params?: Record<string, string | number>) => t(locale, `fire.${key}`, params)
  return (
    <>
      <div className="kpi-grid">
        <KpiCard icon={CalendarOff} label={tr('dryDays')}
          value={summary.level === 'unknown' ? '–' : summary.atLeast ? tr('atLeast', { n: summary.dryDays }) : summary.dryDays}
          hint={tr('upTo', { date: summary.asOf })} />
        <KpiCard icon={Gauge} label={tr('level')} tone={TONE[summary.level]} value={tr(`level.${summary.level}`)} />
        <KpiCard icon={Flame} label={tr('hotspots')} value={summary.hotspotsConfigured && summary.hasCoordinates && summary.lastFetchedAt ? summary.hotspots.length : '–'}
          hint={summary.lastFetchedAt ? tr('fetched', { time: when(summary.lastFetchedAt) }) : tr('never')} />
      </div>
      <p className="muted">{tr('disclaimer', { km: summary.radiusKm ?? 10, watch: summary.watchDays ?? 7, high: summary.highDays ?? 14 })}</p>
      {!summary.hasCoordinates && <Notice tone="warn">{tr('noCoords')}</Notice>}
      {!summary.hotspotsConfigured && <Notice tone="warn">{tr('noKey')}</Notice>}
      {summary.lastStatus === 'failed' && <Notice tone="warn">{tr('failed')}</Notice>}
    </>
  )
}

export default function FireWatchPage({ farmId, locale }: { farmId: string; locale: Locale }) {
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
              <table>
                <thead><tr><th>{tr('seen')}</th><th>{tr('distance')}</th><th>{tr('direction')}</th><th>{tr('confidence')}</th></tr></thead>
                <tbody>
                  {summary.hotspots.map((h) => (
                    <tr key={h.id}><td>{when(h.acquiredAt)}</td><td>{h.distanceKm.toFixed(1)} km</td><td>{tr(`dir.${h.bearing}`)}</td><td>{tr(`confidence.${h.confidence}`)}</td></tr>
                  ))}
                </tbody>
              </table>
            </TableCard>
          )}

          <SectionHeader title={tr('patrols')} />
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
                  <strong>{when(s.at)}</strong>
                  <p className="muted">{s.lat == null ? tr('noLocation') : `${s.lat.toFixed(5)}, ${s.lon!.toFixed(5)}`}</p>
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
