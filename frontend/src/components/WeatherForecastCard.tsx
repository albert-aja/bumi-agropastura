import { useEffect, useState } from 'react'
import { Cloud, CloudFog, CloudLightning, CloudOff, CloudRain, CloudSnow, CloudSun, MapPin, RefreshCw, Sun, type LucideIcon } from 'lucide-react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { hoursSince, isStale, lookAhead, weatherKind, type WeatherKind } from '../lib/weather'
import { farmLocalDate } from '../lib/dates'
import { sprayAdvisoryDetail, type SprayFlag } from '../lib/sprayAdvisory'
import rainClouds from '../assets/rain-clouds.jpg'
import type { WeatherForecastResponseDto } from '../types/api'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, SkeletonLoader } from './ui'

const ICONS: Record<WeatherKind, LucideIcon> = {
  clear: Sun, cloudy: CloudSun, fog: CloudFog, rain: CloudRain, snow: CloudSnow, storm: CloudLightning, unknown: Cloud,
}

const show = (v: number | null, unit = '') => (v == null ? '—' : `${v}${unit}`)

const dayName = (date: string, locale: Locale) =>
  new Date(`${date}T00:00:00Z`).toLocaleDateString(locale === 'id' ? 'id-ID' : 'en-GB',
    { weekday: 'short', day: 'numeric', month: 'short', timeZone: 'UTC' })

export function ForecastView({ farmName, timeZone, data, now, locale, canRefresh, busy, onRefresh, onSetLocation }: {
  farmName: string
  timeZone: string
  data: WeatherForecastResponseDto
  now: Date
  locale: Locale
  canRefresh: boolean
  busy: boolean
  onRefresh: () => void
  onSetLocation: () => void
}) {
  const title = t(locale, 'weather.heading', { farm: farmName })
  if (!data.hasCoordinates) {
    return (
      <div className="mb-4">
        <SectionHeader title={title} />
        <EmptyState icon={MapPin}>{t(locale, 'weather.noLocation')}</EmptyState>
        <div className="mt-2 text-center">
          <Button onClick={onSetLocation}>{t(locale, 'weather.setLocation')}</Button>
        </div>
      </div>
    )
  }
  return (
    <Card className="mb-4">
      <img className="page-photo" src={rainClouds} alt="" />
      <SectionHeader title={title}
        description={data.fetchedAt ? t(locale, 'weather.updated', { hours: hoursSince(data.fetchedAt, now) }) : undefined}
        actions={
          <div className="flex flex-wrap items-center gap-2">
            {data.fetchedAt && isStale(data.fetchedAt, now) && <Badge tone="WARNING">{t(locale, 'weather.stale')}</Badge>}
            <Badge>{t(locale, 'weather.badge')}</Badge>
            {canRefresh && <Button icon={RefreshCw} disabled={busy} onClick={onRefresh}>{t(locale, 'weather.refresh')}</Button>}
          </div>
        } />
      {data.lastStatus === 'failed' && (
        <Notice tone="warn">{t(locale, 'weather.failed', { reason: data.lastError ?? '' })}</Notice>
      )}
      <SprayAdvisoryView data={data} locale={locale} today={farmLocalDate(timeZone, now)} now={now} />
      {data.days.length === 0 ? <EmptyState icon={CloudOff}>{t(locale, 'weather.none')}</EmptyState> : (
        <div className="grid grid-flow-col auto-cols-[minmax(104px,1fr)] gap-2 overflow-x-auto">
          {data.days.map((d) => {
            const kind = weatherKind(d.weatherCode)
            const Icon = ICONS[kind]
            return (
              <div key={d.date} className="grid justify-items-center gap-1 rounded-[10px] border border-dashed border-line bg-subtle px-2 py-3 text-center">
                <strong>{dayName(d.date, locale)}</strong>
                <Icon size={22} role="img" aria-label={t(locale, `weather.kind.${kind}`)} />
                <div>{show(d.rainMm, ' mm')}</div>
                <div className="muted">{t(locale, 'weather.chance', { value: show(d.rainProbPct, '%') })}</div>
                <div>{show(d.tempMaxC, '°')} / {show(d.tempMinC, '°')}</div>
                <div className="muted">{show(d.windMaxKmh, ' km/h')}</div>
                <div className="muted">ET0 {show(d.et0FaoMm, ' mm')}</div>
              </div>
            )
          })}
        </div>
      )}
    </Card>
  )
}

const SPRAY_TONE: Record<SprayFlag, string> = { good: 'OK', wind: 'WARNING', rain: 'WARNING' }

/** Spray and fertilizer timing badges from the hourly 6h window (or daily fallback). Nothing is shown when no badge applies. */
export function SprayAdvisoryView({ data, locale, today, now = new Date() }: {
  data: WeatherForecastResponseDto; locale: Locale; today: string; now?: Date
}) {
  if (!data.hasCoordinates) return null
  const { flags, basis } = sprayAdvisoryDetail(data.days, today, data.hours, now)
  if (flags.length === 0) return null
  return (
    <div className="mb-3 flex flex-wrap items-center gap-2" role="group" aria-label={t(locale, 'spray.heading')}>
      {flags.map((f) => <Badge key={f} tone={SPRAY_TONE[f]}>{t(locale, `spray.${f}`)}</Badge>)}
      <span className="muted">{t(locale, basis === 'hourly_6h' ? 'spray.noteHourly' : 'spray.note')}</span>
    </div>
  )
}

export function SprayAdvisory({ farmId, timeZone, locale }: { farmId: string; timeZone: string; locale: Locale }) {
  const [data, setData] = useState<WeatherForecastResponseDto | null>(null)
  useEffect(() => {
    let current = true
    setData(null)
    // advisory only: when the forecast cannot be loaded the page simply has no badges
    api.getWeatherForecast(farmId).then((d) => { if (current) setData(d) }).catch(() => {})
    return () => { current = false }
  }, [farmId])
  return data && <SprayAdvisoryView data={data} locale={locale} today={farmLocalDate(timeZone)} />
}

export function LookAheadView({ data, locale }: { data: WeatherForecastResponseDto; locale: Locale }) {
  if (!data.hasCoordinates || data.days.length === 0) return null
  const sum = lookAhead(data.days)
  return (
    <div className="mb-4 flex flex-wrap items-center gap-2 rounded-[10px] border border-dashed border-line bg-subtle px-3 py-2">
      <Badge>{t(locale, 'weather.badge')}</Badge>
      <span className="muted">{t(locale, 'weather.lookAhead', { rain: show(sum.rainMm), et0: show(sum.et0Mm) })}</span>
    </div>
  )
}

export function LookAhead({ farmId, locale }: { farmId: string; locale: Locale }) {
  const [data, setData] = useState<WeatherForecastResponseDto | null>(null)
  useEffect(() => {
    let current = true
    setData(null)
    // advisory only: when it cannot be loaded the zone page simply has no strip
    api.getWeatherForecast(farmId).then((d) => { if (current) setData(d) }).catch(() => {})
    return () => { current = false }
  }, [farmId])
  return data && <LookAheadView data={data} locale={locale} />
}

export default function WeatherForecastCard({ farmId, farmName, timeZone, locale, canRefresh, onSetLocation }: {
  farmId: string
  farmName: string
  timeZone: string
  locale: Locale
  canRefresh: boolean
  onSetLocation: () => void
}) {
  const [data, setData] = useState<WeatherForecastResponseDto | null>(null)
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState('')

  useEffect(() => {
    let current = true
    setData(null); setErr('')
    api.getWeatherForecast(farmId).then((d) => { if (current) setData(d) })
      .catch((e: unknown) => { if (current) setErr(e instanceof Error ? e.message : String(e)) })
    return () => { current = false }
  }, [farmId])

  const refresh = async () => {
    setBusy(true); setErr('')
    try { setData(await api.syncWeather(farmId)) } catch (e) { setErr(e instanceof Error ? e.message : String(e)) } finally { setBusy(false) }
  }

  return (
    <>
      {err && <Notice tone="error">{err}</Notice>}
      {data
        ? <ForecastView farmName={farmName} timeZone={timeZone} data={data} now={new Date()} locale={locale} canRefresh={canRefresh}
            busy={busy} onRefresh={() => void refresh()} onSetLocation={onSetLocation} />
        : !err && <SkeletonLoader rows={2} label={t(locale, 'ui.loading')} />}
    </>
  )
}
