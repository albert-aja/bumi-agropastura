import { useEffect, useMemo, useState } from 'react'
import { farmLocalDate } from '../lib/dates'
import { fmtFixed, fmtNum } from '../lib/locale'
import { t, type Locale } from '../i18n'
import type { DeviceHealth } from '../types/api'
import { CloudSun, Cpu, Droplets, Gauge, type LucideIcon } from 'lucide-react'
import { formatEnumLabel } from '../lib/format'
import DeviceDetailDrawer from './DeviceDetailDrawer'
import { Badge, Button, EmptyState, Notice, Pagination, TableCard } from './ui'

export function seenBetween(lastSeenAt: string | null, from: string, to: string, timeZone: string): boolean {
  if (!from && !to) return true
  if (!lastSeenAt) return false
  const date = new Date(lastSeenAt)
  if (Number.isNaN(date.getTime())) return false
  const day = farmLocalDate(timeZone, date)
  return (!from || day >= from) && (!to || day <= to)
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
/** Smallest volt span the sparkline's height stands for, so sensor noise does not look like a collapse. */
const MIN_VOLT_RANGE = 0.2

export function daysLeft(days: number | null): string {
  if (days == null || !Number.isFinite(days)) return '—'
  return days < 1 ? '<1' : String(Math.floor(days))
}

/** Needs battery service first, then stale, then the rest; within each, fewest days left, unknown last, then serial. */
export function sortDevices(devices: DeviceHealth[]): DeviceHealth[] {
  const rank = (d: DeviceHealth) => (d.batteryServiceDue ? 0 : d.stale ? 1 : 2)
  const days = (d: DeviceHealth) => d.batteryRunwayDays ?? Number.MAX_VALUE
  return [...devices].sort((a, b) => rank(a) - rank(b) || days(a) - days(b) || a.serial.localeCompare(b.serial))
}

/** Points in a 100 x 24 box: x is the time within the last 7 days, y is centred on the series' own volt range. */
export function sparkline(series: DeviceHealth['batterySeries'], now: Date): { x: number; y: number }[] {
  const volts = series.map((p) => p.volts)
  const min = Math.min(...volts)
  const max = Math.max(...volts)
  const range = Math.max(max - min, MIN_VOLT_RANGE)
  const mid = (max + min) / 2
  const start = now.getTime() - WINDOW_MS
  return series.map((p) => ({
    x: 2 + 96 * Math.min(1, Math.max(0, (new Date(p.at).getTime() - start) / WINDOW_MS)),
    y: 12 - (20 * (p.volts - mid)) / range,
  }))
}

function dateTime(at: string, locale: Locale): string {
  return new Date(at).toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB', { dateStyle: 'medium', timeStyle: 'short' })
}

function Sparkline({ series, now, locale }: { series: DeviceHealth['batterySeries']; now: Date; locale: Locale }) {
  if (series.length === 0) return <>—</>
  const pts = sparkline(series, now)
  const label = t(locale, 'devices.sparkLabel', {
    from: fmtFixed(series[0].volts, locale, 2), to: fmtFixed(series[series.length - 1].volts, locale, 2),
  })
  return (
    <svg width="100" height="24" viewBox="0 0 100 24" role="img" aria-label={label}>
      <title>{label}</title>
      {pts.length === 1
        ? <circle cx={pts[0].x.toFixed(1)} cy={pts[0].y.toFixed(1)} r="2" fill="var(--c-brand)" />
        : <path d={'M' + pts.map((p) => `${p.x.toFixed(1)} ${p.y.toFixed(1)}`).join(' L')}
                fill="none" stroke="var(--c-brand)" strokeWidth="1.5" />}
    </svg>
  )
}

const TYPE_ICON: [RegExp, LucideIcon][] = [[/WEATHER/, CloudSun], [/FLOW|METER/, Gauge], [/SOIL/, Droplets]]

function TypeCell({ code, locale }: { code: string; locale: Locale }) {
  const Icon = TYPE_ICON.find(([re]) => re.test(code))?.[1] ?? Cpu
  return <span className="inline-flex items-center gap-2"><Icon size={15} aria-hidden />{formatEnumLabel(code, locale)}</span>
}

export default function DevicesPanel({ farmId, devices, error, now, locale = 'en', focusDeviceId, timeZone = 'UTC', onAttachDevice }: {
  farmId?: string
  devices?: DeviceHealth[]
  error?: string
  now: Date
  locale?: Locale
  focusDeviceId?: string
  timeZone?: string
  onAttachDevice?: (deviceId: string) => void
}) {
  const [query, setQuery] = useState('')
  const [page, setPage] = useState(1)
  const [status, setStatus] = useState('')
  const [fromDate, setFromDate] = useState('')
  const [toDate, setToDate] = useState('')
  const [selectedDevice, setSelectedDevice] = useState<DeviceHealth | null>(null)
  const filtered = useMemo(() => sortDevices(devices ?? []).filter((device) => {
    return `${device.serial} ${device.typeCode} ${device.attachment?.targetName ?? ''}`.toLocaleLowerCase().includes(query.trim().toLocaleLowerCase())
      && (!status || (status === 'stale' ? device.stale : status === 'fresh' ? !device.stale : device.simulated))
      && seenBetween(device.lastSeenAt, fromDate, toDate, timeZone)
  }), [devices, fromDate, query, status, toDate, timeZone])
  const pages = Math.max(1, Math.ceil(filtered.length / 20))
  const visible = filtered.slice((page - 1) * 20, page * 20)
  useEffect(() => {
    if (!focusDeviceId) return
    const index = filtered.findIndex((device) => device.id === focusDeviceId)
    if (index >= 0) setPage(Math.floor(index / 20) + 1)
  }, [filtered, focusDeviceId])
  useEffect(() => {
    if (!focusDeviceId || !visible.some((device) => device.id === focusDeviceId)) return
    document.getElementById(`device-${focusDeviceId}`)?.scrollIntoView({ block: 'center' })
  }, [visible, focusDeviceId])
  useEffect(() => { setPage(1) }, [query, status, fromDate, toDate])
  const failure = error
    ? <Notice tone="error">{t(locale, 'devices.loadFailed', { detail: error })}</Notice>
    : null
  if (!devices) return failure ?? <p className="muted">{t(locale, 'common.loading')}</p>
  if (devices.length === 0) return <>{failure}<EmptyState icon={Cpu}>{t(locale, 'devices.empty')}</EmptyState></>
  return (
    <>
    {failure}
    {devices.length > 1 && <div className="filter-row mb-2">
      <input type="search" aria-label={t(locale, 'ui.search')} value={query} onChange={(event) => setQuery(event.target.value)} />
      <label>{t(locale, 'devices.filterStatus')}<select value={status} onChange={(event) => setStatus(event.target.value)}>
        <option value="">{t(locale, 'devices.allStatuses')}</option>
        <option value="fresh">{t(locale, 'devices.freshStatus')}</option>
        <option value="stale">{t(locale, 'devices.staleStatus')}</option>
        <option value="simulated">{t(locale, 'devices.simulatedStatus')}</option>
      </select></label>
      <label>{t(locale, 'devices.filterFrom')}<input type="date" value={fromDate} onChange={(event) => setFromDate(event.target.value)} /></label>
      <label>{t(locale, 'devices.filterTo')}<input type="date" value={toDate} onChange={(event) => setToDate(event.target.value)} /></label>
    </div>}
    {filtered.length === 0 && devices.length > 0
      ? <EmptyState icon={Cpu}>{t(locale, 'quickSearch.empty')}</EmptyState>
      : <>
    <TableCard>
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
          <th />
        </tr>
      </thead>
      <tbody>
        {visible.map((d) => (
          <tr key={d.id} id={`device-${d.id}`} className={d.id === focusDeviceId ? 'search-focus-row' : undefined}>
            <td>{d.serial}</td>
            <td><TypeCell code={d.typeCode} locale={locale} /></td>
            <td>{d.attachment
              ? d.attachment.meterRole ? `${d.attachment.targetName} (${d.attachment.meterRole.replace(/_/g, ' ')})` : d.attachment.targetName
              : '—'}</td>
            <td className="tabular-nums">{relativeTime(d.lastSeenAt, now, locale)}</td>
            <td className="tabular-nums">{d.lastBatteryV != null && Number.isFinite(d.lastBatteryV) ? `${fmtNum(d.lastBatteryV, locale)} V` : '—'}</td>
            <td className="tabular-nums">
              {daysLeft(d.batteryRunwayDays)}
              {!d.batteryCurrent && d.evaluatedAt && (
                <div className="muted">{t(locale, 'devices.notChecked', { time: dateTime(d.evaluatedAt, locale) })}</div>
              )}
            </td>
            <td><Sparkline series={d.batterySeries} now={now} locale={locale} /></td>
            <td>
              {d.batteryServiceDue && <Badge tone="CRITICAL">{t(locale, 'devices.serviceDue')}</Badge>}
              {d.stale && <Badge tone="WARNING">{t(locale, 'devices.stale')}</Badge>}
              {d.simulated && <Badge>{t(locale, 'devices.simulated')}</Badge>}
            </td>
            <td>
              <div className="table-actions">
                {farmId && (
                  <Button onClick={() => setSelectedDevice(d)}>{t(locale, 'devices.details')}</Button>
                )}
                {onAttachDevice && (
                  <Button onClick={() => onAttachDevice(d.id)}>
                    {t(locale, d.attachment ? 'devAdmin.move' : 'devAdmin.action.attach')}
                  </Button>
                )}
              </div>
            </td>
          </tr>
        ))}
      </tbody>
    </TableCard>
    <Pagination page={page} pages={pages} onChange={setPage} locale={locale} />
    {farmId && selectedDevice && (
      <DeviceDetailDrawer
        farmId={farmId}
        device={selectedDevice}
        locale={locale}
        onClose={() => setSelectedDevice(null)}
      />
    )}
    </>}
    </>
  )
}
