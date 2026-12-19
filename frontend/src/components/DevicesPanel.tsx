import type { Device } from '../types/api'

export const STALE_MS = 30 * 60 * 1000

export function isStale(lastSeenAt: string | null, now: Date): boolean {
  if (!lastSeenAt) return true
  const t = new Date(lastSeenAt).getTime()
  if (Number.isNaN(t)) return true
  return now.getTime() - t > STALE_MS
}

export function relativeTime(lastSeenAt: string | null, now: Date): string {
  if (!lastSeenAt) return 'never'
  const t = new Date(lastSeenAt).getTime()
  if (Number.isNaN(t)) return 'never'
  const min = Math.floor((now.getTime() - t) / 60000)
  if (min < 1) return 'just now'
  if (min < 60) return `${min} min ago`
  const h = Math.floor(min / 60)
  if (h < 48) return `${h} h ago`
  return `${Math.floor(h / 24)} d ago`
}

export default function DevicesPanel({ devices, now }: { devices: Device[]; now: Date }) {
  if (devices.length === 0) return <p className="muted">No devices registered.</p>
  return (
    <table>
      <thead>
        <tr><th>Serial</th><th>Type</th><th>Attached to</th><th>Last seen</th><th>Battery</th><th></th></tr>
      </thead>
      <tbody>
        {devices.map((d) => (
          <tr key={d.id}>
            <td>{d.serial}</td>
            <td>{d.typeCode}</td>
            <td>{d.attachment
              ? d.attachment.meterRole ? `${d.attachment.targetName} (${d.attachment.meterRole})` : d.attachment.targetName
              : '—'}</td>
            <td>{relativeTime(d.lastSeenAt, now)}</td>
            <td>{d.lastBatteryV != null && Number.isFinite(d.lastBatteryV) ? `${d.lastBatteryV} V` : '—'}</td>
            <td>
              {d.simulated && <span className="badge flag">simulated</span>}
              {isStale(d.lastSeenAt, now) && <span className="badge WARNING">stale</span>}
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}
