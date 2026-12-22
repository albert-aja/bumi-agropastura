import { t, type Locale } from '../i18n'
import type { Device } from '../types/api'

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

export default function DevicesPanel({ devices, now, locale = 'en' }: {
  devices: Device[]
  now: Date
  locale?: Locale
}) {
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
          <th></th>
        </tr>
      </thead>
      <tbody>
        {devices.map((d) => (
          <tr key={d.id}>
            <td>{d.serial}</td>
            <td>{d.typeCode}</td>
            <td>{d.attachment
              ? d.attachment.meterRole ? `${d.attachment.targetName} (${d.attachment.meterRole})` : d.attachment.targetName
              : '—'}</td>
            <td>{relativeTime(d.lastSeenAt, now, locale)}</td>
            <td>{d.lastBatteryV != null && Number.isFinite(d.lastBatteryV) ? `${d.lastBatteryV} V` : '—'}</td>
            <td>
              {d.simulated && <span className="badge flag">{t(locale, 'devices.simulated')}</span>}
              {isStale(d.lastSeenAt, now) && <span className="badge WARNING">{t(locale, 'devices.stale')}</span>}
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}
