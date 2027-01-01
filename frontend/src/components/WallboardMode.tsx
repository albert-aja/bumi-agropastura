import { useEffect, useState } from 'react'
import { BellRing, Cpu, Droplets, Pause, Play, RefreshCw, Sprout, X } from 'lucide-react'
import { t, type Locale } from '../i18n'
import { formatEnumLabel } from '../lib/format'
import type { DeviceHealth, Farm, ZoneSummary } from '../types/api'
import type { QueueItem } from './ActionQueue'
import { queueCounts } from './QueueCard'
import { Badge, Button, Card, KpiCard } from './ui'

const REFRESH_INTERVAL_MS = 60_000

export default function WallboardMode({
  farmName,
  zones,
  queue,
  devices,
  alertsUnknown = false,
  locale,
  onRefresh,
  onClose,
}: {
  farmName: string
  zones: ZoneSummary[]
  queue: QueueItem[]
  devices: DeviceHealth[] | null
  alertsUnknown?: boolean
  locale: Locale
  onRefresh: () => void
  onClose: () => void
}) {
  const [paused, setPaused] = useState(false)
  const [clock, setClock] = useState(() => new Date())
  const [lastUpdated, setLastUpdated] = useState(() => new Date())

  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') onClose()
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onClose])

  useEffect(() => {
    const tick = window.setInterval(() => setClock(new Date()), 15_000)
    return () => window.clearInterval(tick)
  }, [])

  useEffect(() => {
    if (paused) return
    const timer = window.setInterval(() => {
      onRefresh()
      setLastUpdated(new Date())
    }, REFRESH_INTERVAL_MS)
    return () => window.clearInterval(timer)
  }, [onRefresh, paused])

  const stressed = zones.filter((z) => z.latestWaterStatus === 'STRESS' || z.latestWaterStatus === 'CRITICAL')
  const criticalCount = zones.filter((z) => z.latestWaterStatus === 'CRITICAL').length
  const okCount = zones.filter((z) => z.latestWaterStatus === 'OK').length
  const counts = queueCounts(queue)
  const onlineDevices = devices ? devices.filter((d) => !d.stale).length : null
  const totalDevices = devices ? devices.length : null
  const localeTag = locale === 'id' ? 'id-ID' : 'en-US'
  const clockLabel = clock.toLocaleTimeString(localeTag, { hour: '2-digit', minute: '2-digit' })
  const updatedLabel = lastUpdated.toLocaleTimeString(localeTag, { hour: '2-digit', minute: '2-digit' })

  return (
    <div className="wallboard-overlay" role="dialog" aria-modal="true" aria-label={t(locale, 'wallboard.heading')}>
      <header className="wallboard-header">
        <div>
          <h1 className="wallboard-title">{farmName}</h1>
          <p className="muted m-0">
            {t(locale, 'wallboard.updated', { time: updatedLabel })} · {paused ? t(locale, 'wallboard.paused') : t(locale, 'wallboard.autoRefresh')}
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <span className="wallboard-clock" aria-live="polite">{clockLabel}</span>
          <Button type="button" variant="secondary" icon={paused ? Play : Pause} onClick={() => setPaused((p) => !p)}>
            {paused ? t(locale, 'wallboard.resume') : t(locale, 'wallboard.pause')}
          </Button>
          <Button type="button" variant="secondary" icon={RefreshCw} onClick={() => { onRefresh(); setLastUpdated(new Date()) }}>
            {t(locale, 'wallboard.refresh')}
          </Button>
          <Button type="button" variant="primary" icon={X} onClick={onClose}>
            {t(locale, 'wallboard.exit')}
          </Button>
        </div>
      </header>

      <div className="kpi-grid">
        <KpiCard icon={Sprout} label={t(locale, 'dash.zones')} value={zones.length}
          hint={t(locale, 'wallboard.waterBreakdown', { ok: okCount, stress: stressed.length, critical: criticalCount })} />
        <KpiCard icon={Droplets} tone={stressed.length ? 'warn' : 'water'} label={t(locale, 'dash.stress')}
          value={zones.some((z) => z.latestWaterStatus) ? stressed.length : '—'}
          hint={stressed.slice(0, 5).map((z) => z.code).join(', ')} />
        <KpiCard icon={BellRing} tone={queue.length ? 'bad' : 'ok'} label={t(locale, 'dash.alerts')}
          value={alertsUnknown ? '—' : queue.length}
          hint={`${formatEnumLabel('CRITICAL', locale)}: ${counts.CRITICAL} · ${formatEnumLabel('WARNING', locale)}: ${counts.WARNING}`} />
        <KpiCard icon={Cpu} label={t(locale, 'dash.reporting')}
          value={onlineDevices != null && totalDevices != null ? `${onlineDevices} / ${totalDevices}` : '—'} />
      </div>

      <div className="wallboard-grid">
        <Card>
          <h2 className="mt-0">{t(locale, 'wallboard.alertsTitle')}</h2>
          {queue.length === 0 && !alertsUnknown ? (
            <p className="muted">{t(locale, 'queue.empty')}</p>
          ) : (
            <ul className="m-0 list-none space-y-2 p-0">
              {queue.slice(0, 8).map((item) => (
                <li key={item.alert.id} className="wallboard-row">
                  <div>
                    <strong>{item.zoneCode}</strong>
                    <div className="muted">{item.alert.message || formatEnumLabel(item.alert.code, locale)}</div>
                  </div>
                  <Badge tone={item.alert.severity}>{formatEnumLabel(item.alert.severity, locale)}</Badge>
                </li>
              ))}
            </ul>
          )}
        </Card>
        <Card>
          <h2 className="mt-0">{t(locale, 'wallboard.zonesTitle')}</h2>
          {stressed.length === 0 ? (
            <p className="muted">{t(locale, 'wallboard.allZonesOk')}</p>
          ) : (
            <ul className="m-0 list-none space-y-2 p-0">
              {stressed.slice(0, 10).map((z) => (
                <li key={z.id} className="wallboard-row">
                  <div>
                    <strong>{z.code} · {z.name}</strong>
                    <div className="muted">{z.farmName}</div>
                  </div>
                  {z.latestWaterStatus && <Badge tone={z.latestWaterStatus}>{formatEnumLabel(z.latestWaterStatus, locale)}</Badge>}
                </li>
              ))}
            </ul>
          )}
        </Card>
      </div>
    </div>
  )
}

export function wallboardTitle(farms: Farm[], active?: Farm | null): string {
  if (active) return active.name
  return farms.length === 1 ? farms[0].name : ''
}
