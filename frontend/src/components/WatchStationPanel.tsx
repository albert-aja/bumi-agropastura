import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  AlertTriangle,
  BatteryWarning,
  CheckCircle2,
  ClipboardCheck,
  Cpu,
  Droplets,
  FlaskConical,
  Pause,
  Play,
  RefreshCw,
  ShieldAlert,
  Wifi,
  WifiOff,
} from 'lucide-react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { alertText } from '../lib/alertText'
import { formatEnumLabel } from '../lib/format'
import { fmtNum } from '../lib/locale'
import { atLeast } from '../lib/roles'
import type { DeviceHealth, Farm, IrrigationPlan, Tracker, ZoneSummary } from '../types/api'
import type { QueueItem } from './ActionQueue'
import DeviceDetailDrawer from './DeviceDetailDrawer'
import { daysLeft, relativeTime, sortDevices } from './DevicesPanel'
import WatchStationMap from './WatchStationMap'
import {
  Badge,
  Button,
  Card,
  EmptyState,
  KpiCard,
  Notice,
  SectionHeader,
  TableCard,
  useToast,
} from './ui'

const POSITION_POLL_MS = 30_000
const STRESS_ALERT_RE = /STRESS|DRY|TEMP|HEAT|CONDENSATION|PADDOCK_EXIT|WATER_LOW|DO_LOW|HIGH_TEMP/i

interface AdvisorySuggestion {
  id: string
  kind: 'plan' | 'alert' | 'zone'
  zoneId: string | null
  zoneLabel: string
  title: string
  detail: string
  severity: 'CRITICAL' | 'WARNING' | 'INFO'
  plan?: IrrigationPlan
  simulatedSource: boolean
}

function makeKey(): string {
  return typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
    ? crypto.randomUUID()
    : `watch-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}

export default function WatchStationPanel({
  farm,
  devices,
  devicesError,
  zones,
  queue,
  scopes,
  modules,
  now,
  locale,
  onRefreshDevices,
  onOpenMap,
  onDispatched,
}: {
  farm: Farm
  devices: DeviceHealth[] | undefined
  devicesError?: string
  zones: ZoneSummary[]
  queue: QueueItem[]
  scopes: readonly string[]
  modules: Record<string, boolean> | undefined
  now: Date
  locale: Locale
  onRefreshDevices: () => void
  onOpenMap?: () => void
  onDispatched?: () => void
}) {
  const toast = useToast()
  const [paused, setPaused] = useState(false)
  const [lastUpdated, setLastUpdated] = useState<Date>(() => new Date())
  const [trackers, setTrackers] = useState<Tracker[]>([])
  const [trackerError, setTrackerError] = useState('')
  const [plans, setPlans] = useState<IrrigationPlan[] | null>(null)
  const [planError, setPlanError] = useState('')
  const [showAllDevices, setShowAllDevices] = useState(false)
  const [selectedDevice, setSelectedDevice] = useState<DeviceHealth | null>(null)
  const [busyId, setBusyId] = useState<string | null>(null)
  const [doneIds, setDoneIds] = useState<Record<string, boolean>>({})
  const [actionError, setActionError] = useState('')

  const hasScope = (scope: string) => scopes.includes('all') || scopes.includes(scope)
  const canApprovePlans = atLeast(farm.role, 'supervisor') && hasScope('water')
  const canDispatchCrew = atLeast(farm.role, 'supervisor') && hasScope('field_ops') && modules?.field_ops === true

  const loadLive = useCallback(() => {
    api.positions(farm.id)
      .then((rows) => {
        setTrackers(rows)
        setTrackerError('')
        setLastUpdated(new Date())
      })
      .catch((e: unknown) => {
        setTrackerError(e instanceof Error ? e.message : String(e))
      })

    if (hasScope('water')) {
      api.irrigationPlans(farm.id, false)
        .then((rows) => {
          setPlans(rows)
          setPlanError('')
        })
        .catch((e: unknown) => {
          setPlanError(e instanceof Error ? e.message : String(e))
        })
    } else {
      setPlans([])
      setPlanError('')
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [farm.id, scopes.join(',')])

  useEffect(() => {
    loadLive()
  }, [loadLive])

  useEffect(() => {
    if (paused) return
    const timer = window.setInterval(() => {
      loadLive()
      onRefreshDevices()
    }, POSITION_POLL_MS)
    return () => window.clearInterval(timer)
  }, [paused, loadLive, onRefreshDevices])

  const devicesById = useMemo(() => {
    const map = new Map<string, DeviceHealth>()
    for (const d of devices ?? []) map.set(d.id, d)
    return map
  }, [devices])

  const kpis = useMemo(() => {
    if (!devices) return null
    return {
      total: devices.length,
      online: devices.filter((d) => !d.stale).length,
      stale: devices.filter((d) => d.stale).length,
      lowBattery: devices.filter((d) => d.batteryServiceDue).length,
      simulated: devices.filter((d) => d.simulated).length,
    }
  }, [devices])

  const trackersById = useMemo(() => {
    const map = new Map<string, Tracker>()
    for (const tr of trackers) map.set(tr.deviceId, tr)
    return map
  }, [trackers])

  const attentionDevices = useMemo(() => {
    const sorted = sortDevices(devices ?? [])
    if (showAllDevices) return sorted
    return sorted.filter(
      (d) =>
        d.batteryServiceDue ||
        d.stale ||
        (d.alertCodes && d.alertCodes.length > 0) ||
        trackersById.get(d.id)?.immobile === true ||
        trackersById.get(d.id)?.rainingOutsideCue === true,
    )
  }, [devices, showAllDevices, trackersById])

  const zonesById = useMemo(() => {
    const map = new Map<string, ZoneSummary>()
    for (const z of zones) map.set(z.id, z)
    return map
  }, [zones])

  const suggestions = useMemo<AdvisorySuggestion[]>(() => {
    const list: AdvisorySuggestion[] = []
    const coveredZones = new Set<string>()

    // 1. Advisory irrigation plans waiting for approval
    for (const plan of plans ?? []) {
      if (plan.status !== 'suggested' && plan.status !== 'pending_approval') continue
      const z = zonesById.get(plan.zoneId)
      const zoneLabel = z ? `${z.code} · ${z.name}` : '—'
      coveredZones.add(plan.zoneId)
      list.push({
        id: `plan-${plan.id}`,
        kind: 'plan',
        zoneId: plan.zoneId,
        zoneLabel,
        title: t(locale, 'watch.suggestPlanTitle', { mm: fmtNum(plan.plannedDepthMm, locale) }),
        detail: t(locale, 'watch.suggestPlanDetail', { date: plan.planDate, status: formatEnumLabel(plan.status, locale) }),
        severity: plan.status === 'pending_approval' ? 'WARNING' : 'INFO',
        plan,
        simulatedSource: plan.source === 'simulated',
      })
    }

    // 2. Relevant stress / heat / dry-soil / paddock-exit alerts on this farm
    for (const item of queue) {
      if (item.farmId && item.farmId !== farm.id) continue
      if (!STRESS_ALERT_RE.test(item.alert.code)) continue
      const details = item.alert.details as Record<string, unknown> | null | undefined
      const alertDeviceId = typeof details?.deviceId === 'string' ? details.deviceId : undefined
      const srcDevice = alertDeviceId ? devicesById.get(alertDeviceId) : undefined
      const z = item.alert.zoneId ? zonesById.get(item.alert.zoneId) : undefined
      const zoneLabel = z ? `${z.code} · ${z.name}` : item.zoneCode || '—'
      list.push({
        id: `alert-${item.alert.id}`,
        kind: 'alert',
        zoneId: item.alert.zoneId ?? null,
        zoneLabel,
        title: formatEnumLabel(item.alert.code, locale),
        detail: alertText(item.alert, locale),
        severity: item.alert.severity === 'CRITICAL' ? 'CRITICAL' : item.alert.severity === 'WARNING' ? 'WARNING' : 'INFO',
        simulatedSource: srcDevice?.simulated === true,
      })
    }

    // 3. Stressed or critical water-balance zones without a pending plan card
    for (const z of zones) {
      if (z.farmId !== farm.id) continue
      if (z.latestWaterStatus !== 'STRESS' && z.latestWaterStatus !== 'CRITICAL') continue
      if (coveredZones.has(z.id)) continue
      list.push({
        id: `zone-${z.id}`,
        kind: 'zone',
        zoneId: z.id,
        zoneLabel: `${z.code} · ${z.name}`,
        title: t(locale, 'watch.suggestZoneTitle', { status: formatEnumLabel(z.latestWaterStatus, locale) }),
        detail: z.latestClosingMm != null && Number.isFinite(z.latestClosingMm)
          ? t(locale, 'watch.suggestZoneDetail', { mm: fmtNum(z.latestClosingMm, locale) })
          : t(locale, 'watch.suggestZoneNoDepth'),
        severity: z.latestWaterStatus === 'CRITICAL' ? 'CRITICAL' : 'WARNING',
        simulatedSource: false,
      })
    }

    return list
  }, [plans, queue, zones, zonesById, devicesById, farm.id, locale])

  const handleApproveAndDispatch = async (item: AdvisorySuggestion) => {
    if (busyId) return
    const doApprove = Boolean(item.plan && canApprovePlans)
    const doDispatch = canDispatchCrew
    if (!doApprove && !doDispatch) return

    setBusyId(item.id)
    setActionError('')
    try {
      if (doApprove && item.plan) {
        await api.approveIrrigationPlan(farm.id, item.plan.id)
      }
      if (doDispatch) {
        await api.createWorkOrder(
          farm.id,
          {
            zoneId: item.zoneId,
            title: `${item.zoneLabel}: ${item.title}`.slice(0, 200),
            description: `${item.detail} (${t(locale, 'watch.advisoryTag')})`.slice(0, 2000),
            priority: item.severity === 'CRITICAL' ? 'high' : 'normal',
          },
          makeKey(),
        )
      }
      setDoneIds((cur) => ({ ...cur, [item.id]: true }))
      toast.success(
        doApprove && doDispatch
          ? t(locale, 'watch.approvedAndDispatched')
          : doApprove
            ? t(locale, 'watch.planApproved')
            : t(locale, 'watch.crewDispatched'),
      )
      loadLive()
      onDispatched?.()
    } catch (e) {
      const msg = e instanceof Error ? e.message : String(e)
      setActionError(msg)
      toast.error(msg || t(locale, 'toast.error'))
    } finally {
      setBusyId(null)
    }
  }

  const localeTag = locale === 'id' ? 'id-ID' : 'en-US'
  const updatedLabel = lastUpdated.toLocaleTimeString(localeTag, { hour: '2-digit', minute: '2-digit' })

  return (
    <section className="page space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <SectionHeader title={t(locale, 'watch.heading', { farm: farm.name })} />
          <p className="muted m-0 text-xs">
            {t(locale, 'watch.updated', { time: updatedLabel })} · {paused ? t(locale, 'watch.paused') : t(locale, 'watch.autoRefresh')}
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <Button type="button" variant="secondary" icon={paused ? Play : Pause} onClick={() => setPaused((p) => !p)}>
            {paused ? t(locale, 'wallboard.resume') : t(locale, 'wallboard.pause')}
          </Button>
          <Button
            type="button"
            variant="secondary"
            icon={RefreshCw}
            onClick={() => {
              loadLive()
              onRefreshDevices()
              setLastUpdated(new Date())
            }}
          >
            {t(locale, 'wallboard.refresh')}
          </Button>
        </div>
      </div>

      <Notice tone="warn">
        <span className="inline-flex items-center gap-2">
          <ShieldAlert size={16} aria-hidden />
          {t(locale, 'watch.advisoryDisclosure')}
        </span>
      </Notice>

      {devicesError && <Notice tone="error">{t(locale, 'devices.loadFailed', { detail: devicesError })}</Notice>}
      {trackerError && <Notice tone="error">{t(locale, 'watch.positionsFailed', { detail: trackerError })}</Notice>}
      {planError && <Notice tone="error">{t(locale, 'watch.plansFailed', { detail: planError })}</Notice>}
      {actionError && <Notice tone="error">{actionError}</Notice>}

      <div className="kpi-grid">
        <KpiCard icon={Cpu} label={t(locale, 'devices.total')} value={kpis ? kpis.total : '—'} />
        <KpiCard icon={Wifi} tone="ok" label={t(locale, 'devices.online')} value={kpis ? kpis.online : '—'} />
        <KpiCard
          icon={WifiOff}
          tone={kpis && kpis.stale > 0 ? 'warn' : 'ok'}
          label={t(locale, 'devices.staleKpi')}
          value={kpis ? kpis.stale : '—'}
        />
        <KpiCard
          icon={BatteryWarning}
          tone={kpis && kpis.lowBattery > 0 ? 'bad' : 'ok'}
          label={t(locale, 'watch.lowBatteryKpi')}
          value={kpis ? kpis.lowBattery : '—'}
        />
        <KpiCard
          icon={FlaskConical}
          label={t(locale, 'devices.simulatedKpi')}
          value={kpis ? kpis.simulated : '—'}
        />
      </div>

      <div className="grid gap-4 lg:grid-cols-2">
        <WatchStationMap
          trackers={trackers}
          devicesById={devicesById}
          now={now}
          locale={locale}
          onInspectDevice={(d) => setSelectedDevice(d)}
          onOpenFullMap={onOpenMap}
        />

        <Card className="flex flex-col gap-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h3 className="m-0 text-base font-semibold">{t(locale, 'watch.attentionTitle')}</h3>
            <Button type="button" variant="secondary" onClick={() => setShowAllDevices((v) => !v)}>
              {showAllDevices ? t(locale, 'watch.showAttentionOnly') : t(locale, 'watch.showAllDevices')}
            </Button>
          </div>
          {!devices ? (
            <p className="muted m-0">{t(locale, 'common.loading')}</p>
          ) : attentionDevices.length === 0 ? (
            <EmptyState icon={CheckCircle2}>{t(locale, 'watch.attentionEmpty')}</EmptyState>
          ) : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'devices.colSerial')}</th>
                  <th>{t(locale, 'devices.colStatus')}</th>
                  <th>{t(locale, 'devices.colLastSeen')}</th>
                  <th>{t(locale, 'devices.colBattery')}</th>
                  <th>{t(locale, 'devices.colDaysLeft')}</th>
                </tr>
              </thead>
              <tbody>
                {attentionDevices.map((d) => (
                  <tr key={d.id}>
                    <td>
                      <button
                        type="button"
                        className="font-semibold underline-offset-2 hover:underline text-left"
                        onClick={() => setSelectedDevice(d)}
                      >
                        {d.serial}
                      </button>
                      <div className="muted text-xs">{formatEnumLabel(d.typeCode, locale)} · {d.attachment?.targetName ?? '—'}</div>
                    </td>
                    <td>
                      <div className="flex flex-wrap gap-1">
                        {d.batteryServiceDue && <Badge tone="CRITICAL">{t(locale, 'devices.serviceDue')}</Badge>}
                        {trackersById.get(d.id)?.immobile && (
                          <Badge tone="WARNING">
                            {t(locale, 'watch.immobileBadge')}
                            {trackersById.get(d.id)?.stationaryMinutes != null
                              ? ` (${trackersById.get(d.id)?.stationaryMinutes}m)`
                              : ' (—)'}
                          </Badge>
                        )}
                        {trackersById.get(d.id)?.rainingOutsideCue && (
                          <Badge tone="WARNING">
                            {t(locale, 'watch.rainExposureBadge')}
                            {trackersById.get(d.id)?.rainMmWindow != null
                              ? ` (${trackersById.get(d.id)?.rainMmWindow} mm)`
                              : ' (—)'}
                          </Badge>
                        )}
                        {d.stale && <Badge tone="WARNING">{t(locale, 'devices.stale')}</Badge>}
                        {!d.batteryServiceDue && !d.stale && !trackersById.get(d.id)?.immobile && !trackersById.get(d.id)?.rainingOutsideCue && <Badge tone="OK">{t(locale, 'devices.online')}</Badge>}
                        {d.simulated && <Badge>{t(locale, 'devices.simulated')}</Badge>}
                      </div>
                    </td>
                    <td className="tabular-nums text-xs">{relativeTime(d.lastSeenAt, now, locale)}</td>
                    <td className="tabular-nums text-xs">
                      {d.lastBatteryV != null && Number.isFinite(d.lastBatteryV) ? `${fmtNum(d.lastBatteryV, locale)} V` : '—'}
                    </td>
                    <td className="tabular-nums text-xs">{daysLeft(d.batteryRunwayDays)}</td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}
        </Card>
      </div>

      <Card className="space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <Droplets size={18} aria-hidden />
            <h3 className="m-0 text-base font-semibold">{t(locale, 'watch.suggestionsTitle')}</h3>
          </div>
          {!(canApprovePlans || canDispatchCrew) && (
            <span className="muted text-xs">{t(locale, 'watch.readOnlyRoleHint')}</span>
          )}
        </div>

        {suggestions.length === 0 ? (
          <EmptyState icon={CheckCircle2}>{t(locale, 'watch.suggestionsEmpty')}</EmptyState>
        ) : (
          <ul className="m-0 list-none space-y-2 p-0">
            {suggestions.map((item) => {
              const canActOnItem = Boolean((item.plan && canApprovePlans) || canDispatchCrew)
              const buttonLabel = item.plan && canApprovePlans && canDispatchCrew
                ? t(locale, 'watch.approveAndDispatch')
                : item.plan && canApprovePlans
                  ? t(locale, 'watch.approvePlanOnly')
                  : t(locale, 'watch.dispatchCrewOnly')
              const isDone = doneIds[item.id] === true
              return (
                <li
                  key={item.id}
                  className="flex flex-wrap items-center justify-between gap-3 rounded-lg border p-3"
                  style={{ borderColor: 'var(--c-line)', background: 'var(--c-subtle)' }}
                >
                  <div className="min-w-0 flex-1 space-y-1">
                    <div className="flex flex-wrap items-center gap-2">
                      <AlertTriangle size={14} aria-hidden />
                      <strong className="text-sm">{item.zoneLabel}</strong>
                      <span className="text-sm">{item.title}</span>
                      <Badge tone={item.severity === 'CRITICAL' ? 'CRITICAL' : item.severity === 'WARNING' ? 'WARNING' : 'INFO'}>
                        {formatEnumLabel(item.severity, locale)}
                      </Badge>
                      {item.simulatedSource && <Badge>{t(locale, 'devices.simulated')}</Badge>}
                    </div>
                    <p className="muted m-0 text-xs">{item.detail}</p>
                  </div>
                  {canActOnItem && (
                    <Button
                      type="button"
                      variant={isDone ? 'secondary' : 'primary'}
                      icon={isDone ? CheckCircle2 : ClipboardCheck}
                      disabled={busyId === item.id || isDone}
                      onClick={() => void handleApproveAndDispatch(item)}
                    >
                      {isDone ? t(locale, 'watch.actionDone') : buttonLabel}
                    </Button>
                  )}
                </li>
              )
            })}
          </ul>
        )}
      </Card>

      {selectedDevice && (
        <DeviceDetailDrawer
          farmId={farm.id}
          device={selectedDevice}
          locale={locale}
          onClose={() => setSelectedDevice(null)}
        />
      )}
    </section>
  )
}
