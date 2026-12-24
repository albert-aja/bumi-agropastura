import { t, type Locale } from '../i18n'
import type { DeviceHealth } from '../types/api'

export const STALE_MS = 30 * 60 * 1000

export function isStale(lastSeenAt: string | null, now: Date): boolean {
  if (!lastSeenAt) return true
  const ts = new Date(lastSeenAt).getTime()
  if (Number.isNaN(ts)) return true
  return now.getTime() - ts > STALE_MS
}

export function relativeTime(lastSeenAt: string | null, now: Date, locale: Locale = 'en'): string {
  if (!lastSeenAt) return t(locale, 'devices.never')
  const ts = new Date(lastSeenAt).getTime()
  if (Number.isNaN(ts)) return t(locale, 'devices.never')
  const min = Math.floor((now.getTime() - ts) / 60000)
  if (min < 1) return t(locale, 'devices.justNow')
  if (min < 60) return t(locale, 'devices.minAgo', { n: min })
  const h = Math.floor(min / 60)
  if (h < 48) return t(locale, 'devices.hoursAgo', { n: h })
  return t(locale, 'devices.daysAgo', { n: Math.floor(h / 24) })
}

const DAY_MS = 24 * 60 * 60 * 1000
const WINDOW_MS = 7 * DAY_MS

/** The health job's verdict when there is one, else the last-seen rule. */
function deviceIsStale(d: DeviceHealth, now: Date): boolean {
  return d.stale ?? isStale(d.lastSeenAt, now)
}

export function daysLeft(days: number | null): string {
  if (days == null || !Number.isFinite(days)) return '—'
  return days < 1 ? '<1' : String(Math.floor(days))
}

/** Needs battery service first, then stale, then the rest; within each, fewest days left, unknown last, then serial. */
export function sortDevices(devices: DeviceHealth[], now: Date): DeviceHealth[] {
  const rank = (d: DeviceHealth) => (d.batteryServiceDue ? 0 : deviceIsStale(d, now) ? 1 : 2)
  const days = (d: DeviceHealth) => d.batteryRunwayDays ?? Number.MAX_VALUE
  return [...devices].sort((a, b) => rank(a) - rank(b) || days(a) - days(b) || a.serial.localeCompare(b.serial))
}

/** Points in a 100 x 24 box: x is the time within the last 7 days, y spans the series' own volt range. */
export function sparkline(series: DeviceHealth['batterySeries'], now: Date): { x: number; y: number }[] {
  const volts = series.map((p) => p.volts)
  const min = Math.min(...volts)
  const range = Math.max(...volts) - min
  const start = now.getTime() - WINDOW_MS
  return series.map((p) => ({
    x: 2 + 96 * Math.min(1, Math.max(0, (new Date(p.at).getTime() - start) / WINDOW_MS)),
    y: range > 0 ? 22 - (20 * (p.volts - min)) / range : 12,
  }))
}

function Sparkline({ series, now, locale }: { series: DeviceHealth['batterySeries']; now: Date; locale: Locale }) {
  if (series.length === 0) return <>—</>
  const pts = sparkline(series, now)
  const label = t(locale, 'devices.sparkLabel', {
    from: series[0].volts.toFixed(2), to: series[series.length - 1].volts.toFixed(2),
  })
  return (
    <svg width="100" height="24" viewBox="0 0 100 24" role="img" aria-label={label}>
      <title>{label}</title>
      {pts.length === 1
        ? <circle cx={pts[0].x.toFixed(1)} cy={pts[0].y.toFixed(1)} r="2" fill="#2f5d34" />
        : <path d={'M' + pts.map((p) => `${p.x.toFixed(1)} ${p.y.toFixed(1)}`).join(' L')}
                fill="none" stroke="#2f5d34" strokeWidth="1.5" />}
    </svg>
  )
}

export default function DevicesPanel({ devices, error, now, locale = 'en' }: {
  devices?: DeviceHealth[]
  error?: string
  now: Date
  locale?: Locale
}) {
  if (error) return <div className="error">{t(locale, 'devices.loadFailed', { detail: error })}</div>
  if (!devices) return <p className="muted">{t(locale, 'common.loading')}</p>
  if (devices.length === 0) return <p className="muted">{t(locale, 'devices.empty')}</p>
  return (
    <table>
      <thead>
        <tr>
          <th>{t(locale, 'devices.colSerial')}</th>
          <th>{t(locale, 'devices.colType')}</th>
          <th>{t(locale, 'devices.colAttachedTo')}</th>
          <th>{t(locale, 'devices.colLastSeen')}</th>
          <th>{t(locale, 'devices.colBattery')}</th>
          <th>{t(locale, 'devices.colDaysLeft')}</th>
          <th>{t(locale, 'devices.colTrend')}</th>
          <th>{t(locale, 'devices.colStatus')}</th>
        </tr>
      </thead>
      <tbody>
        {sortDevices(devices, now).map((d) => (
          <tr key={d.id}>
            <td>{d.serial}</td>
            <td>{d.typeCode}</td>
            <td>{d.attachment
              ? d.attachment.meterRole ? `${d.attachment.targetName} (${d.attachment.meterRole})` : d.attachment.targetName
              : '—'}</td>
            <td>{relativeTime(d.lastSeenAt, now, locale)}</td>
            <td>{d.lastBatteryV != null && Number.isFinite(d.lastBatteryV) ? `${d.lastBatteryV} V` : '—'}</td>
            <td>{daysLeft(d.batteryRunwayDays)}</td>
            <td><Sparkline series={d.batterySeries} now={now} locale={locale} /></td>
            <td>
              {d.batteryServiceDue && <span className="badge CRITICAL">{t(locale, 'devices.serviceDue')}</span>}
              {deviceIsStale(d, now) && <span className="badge WARNING">{t(locale, 'devices.stale')}</span>}
              {d.simulated && <span className="badge flag">{t(locale, 'devices.simulated')}</span>}
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}
