import { useEffect, useRef, useState } from 'react'
import { fmtNum } from '../lib/locale'
import { BellRing, Check, Cpu, Droplets, MessageSquareShare, Sprout } from 'lucide-react'
import { t, type Locale } from '../i18n'
import { farmLocalDate } from '../lib/dates'
import { formatEnumLabel } from '../lib/format'
import { formatMorningBriefing } from '../lib/morningBriefing'
import { availableShare, waterTone } from '../lib/water'
import { atLeast } from '../lib/roles'
import type { DeviceHealth, Farm, Severity, ZoneSummary } from '../types/api'
import type { QueueItem } from './ActionQueue'
import ForecastRiskSection from './ForecastRiskSection'
import QueueCard, { queueCounts } from './QueueCard'
import RoleDashboardSection from './RoleDashboardSection'
import ShiftHandoverPanel from './ShiftHandoverPanel'
import { Traceable } from './TraceDrawer'
import UnconfirmedNotice from './UnconfirmedNotice'
import { Badge, Button, Card, DataTable, EmptyState, KpiCard, PageHeader, Progress, SectionHeader } from './ui'
import WeatherForecastCard from './WeatherForecastCard'

async function copyToClipboard(text: string): Promise<boolean> {
  if (typeof navigator !== 'undefined' && navigator.clipboard?.writeText) {
    try {
      await navigator.clipboard.writeText(text)
      return true
    } catch {
      // fall through to textarea fallback
    }
  }
  if (typeof document === 'undefined') return false
  const area = document.createElement('textarea')
  area.value = text
  area.setAttribute('readonly', '')
  area.style.position = 'fixed'
  area.style.opacity = '0'
  document.body.appendChild(area)
  area.select()
  let ok = false
  try {
    ok = document.execCommand('copy')
  } finally {
    document.body.removeChild(area)
  }
  return ok
}

export default function Dashboard({ farms, zones, queue, devices, locale, onOpenZone, onSetLocation, onOpenAlerts, alertsUnknown = false }: {
  farms: Farm[]
  zones: ZoneSummary[]
  queue: QueueItem[]
  /** null until every farm's device list has loaded */
  devices: DeviceHealth[] | null
  locale: Locale
  onOpenZone: (zoneId: string) => void
  onSetLocation: (farmId: string) => void
  onOpenAlerts: () => void
  /** a shown farm did not send its alerts, so neither a count of 0 nor "no open alerts" would be true */
  alertsUnknown?: boolean
}) {
  const stressed = zones.filter((z) => z.latestWaterStatus === 'STRESS' || z.latestWaterStatus === 'CRITICAL')
  const measured = zones.some((z) => z.latestWaterStatus)
  const area = zones.reduce((sum, z) => sum + z.areaM2, 0)
  const counts = queueCounts(queue)
  const [toast, setToast] = useState<'copied' | 'failed' | null>(null)
  const timerRef = useRef<ReturnType<typeof setTimeout> | null>(null)

  useEffect(() => () => {
    if (timerRef.current) clearTimeout(timerRef.current)
  }, [])

  const handleCopyBriefing = async () => {
    const farmName = farms.length === 1
      ? farms[0].name
      : farms.map((f) => f.name).filter(Boolean).join(', ')
    const tz = farms[0]?.timezone || Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC'
    const text = formatMorningBriefing({
      farmName,
      date: farmLocalDate(tz),
      locale,
      zones,
      queue,
      devices,
      alertsUnknown,
    })
    const ok = await copyToClipboard(text)
    setToast(ok ? 'copied' : 'failed')
    if (timerRef.current) clearTimeout(timerRef.current)
    timerRef.current = setTimeout(() => setToast(null), 2500)
  }

  return (
    <div className="page">
      <PageHeader
        title={t(locale, 'dash.title')}
        actions={
          <Button
            icon={toast === 'copied' ? Check : MessageSquareShare}
            onClick={() => void handleCopyBriefing()}
          >
            {t(locale, toast === 'copied' ? 'briefing.copied' : 'briefing.copy')}
          </Button>
        }
      />
      {toast && (
        <div
          role="status"
          aria-live="polite"
          className="fixed bottom-5 right-5 z-50 rounded-full border border-line bg-card px-4 py-2 text-sm font-medium text-ink shadow-md"
          style={{
            borderColor: toast === 'copied' ? 'var(--c-ok)' : 'var(--c-bad)',
            backgroundColor: toast === 'copied' ? 'var(--c-okSoft)' : 'var(--c-badSoft)',
            color: toast === 'copied' ? 'var(--c-ok)' : 'var(--c-bad)',
          }}
        >
          {t(locale, toast === 'copied' ? 'briefing.copied' : 'briefing.copyFailed')}
        </div>
      )}
      <UnconfirmedNotice farmIds={farms.map((f) => f.id)} prefixes={['water_balance', 'flora.']} locale={locale} />
      {farms.length > 0 && atLeast(farms[0].role, 'supervisor') && (
        <>
          <RoleDashboardSection farms={farms} locale={locale} />
          <ForecastRiskSection farms={farms} locale={locale} />
        </>
      )}
      <div className="kpi-grid">
        <KpiCard icon={Sprout} label={t(locale, 'dash.zones')} value={zones.length} hint={t(locale, 'dash.area', { area: fmtNum(area, locale) })} />
        <KpiCard icon={Droplets} tone={stressed.length ? 'warn' : 'water'} label={t(locale, 'dash.stress')} value={measured ? stressed.length : '—'}
          hint={stressed.map((z) => z.code).join(', ')} />
        <KpiCard icon={BellRing} tone={queue.length ? 'bad' : 'ok'} label={t(locale, 'dash.alerts')} value={alertsUnknown ? '—' : queue.length} />
        <KpiCard icon={Cpu} label={t(locale, 'dash.reporting')}
          value={devices ? `${devices.filter((d) => !d.stale).length} / ${devices.length}` : '—'} />
      </div>
      {farms.map((f) => (
        <WeatherForecastCard key={f.id} farmId={f.id} farmName={f.name} locale={locale}
          canRefresh={atLeast(f.role, 'manager')} onSetLocation={() => onSetLocation(f.id)} />
      ))}
      <div className="dash-grid">
        <div>
          <SectionHeader title={t(locale, 'dash.moisture')} description={t(locale, 'dash.moistureHelp')} />
          {zones.length === 0 ? <EmptyState>{t(locale, 'zones.empty')}</EmptyState> : (
            <DataTable>
              <thead>
                <tr>{['zone', 'crop', 'water', 'status'].map((k) => <th key={k}>{t(locale, `dash.${k}`)}</th>)}<th /></tr>
              </thead>
              <tbody>
                {zones.map((z) => (
                  <tr key={z.id}>
                    <td><button type="button" className="link-btn" onClick={() => onOpenZone(z.id)}>{z.code}</button><div className="muted">{z.name}</div></td>
                    <td>{z.cropCode ? formatEnumLabel(z.cropCode, locale) : t(locale, 'zones.noActiveBatch')}</td>
                    <td>{z.latestClosingMm == null ? <span className="muted">{t(locale, 'ui.noData')}</span>
                      : <Traceable farmId={z.farmId} runId={z.latestRunId} locale={locale}>{`${fmtNum(z.latestClosingMm, locale)} mm`}</Traceable>}</td>
                    <td>{z.latestWaterStatus && <Badge tone={z.latestWaterStatus}>{formatEnumLabel(z.latestWaterStatus, locale)}</Badge>}</td>
                    <td className="w-48">
                      <Progress label={t(locale, 'zone.moisture')} tone={waterTone(z.latestWaterStatus)}
                        value={availableShare(z.latestClosingMm, z.wiltingPointMm, z.fieldCapacityMm)} />
                    </td>
                  </tr>
                ))}
              </tbody>
            </DataTable>
          )}
        </div>
        <Card>
          <SectionHeader title={t(locale, 'dash.needs')} />
          {queue.length > 0 && (
            <div className="mb-3 flex flex-wrap gap-2">
              {(['CRITICAL', 'WARNING', 'INFO'] as Severity[]).map((sev) => (
                <Badge key={sev} tone={sev}>{formatEnumLabel(sev, locale)}: {counts[sev]}</Badge>
              ))}
            </div>
          )}
          {queue.length === 0 && !alertsUnknown && <p className="muted">{t(locale, 'queue.empty')}</p>}
          {queue.slice(0, 6).map((i) => (
            <QueueCard key={i.alert.id} item={i} locale={locale} onOpen={onOpenZone} />
          ))}
          {queue.length > 6 ? (
            <Button onClick={onOpenAlerts}>{t(locale, 'dash.viewAllAlerts', { count: queue.length })}</Button>
          ) : (
            <Button onClick={() => onOpenZone(queue[0]?.alert.zoneId ?? zones[0]?.id ?? '')}>{t(locale, 'dash.viewZones')}</Button>
          )}
        </Card>
      </div>
      {farms.length > 0 && (
        <div className="mt-6">
          <ShiftHandoverPanel farmId={farms[0].id} locale={locale} />
        </div>
      )}
    </div>
  )
}
