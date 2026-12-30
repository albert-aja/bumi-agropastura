import { t, type Locale } from '../i18n'
import type { QueueItem } from '../components/ActionQueue'
import type { DeviceHealth, Severity, ShiftHandover, WorkOrder, ZoneSummary } from '../types/api'
import { alertText } from './alertText'
import { formatEnumLabel } from './format'
import { fmtDate, fmtNum } from './locale'

export interface MorningBriefingInput {
  farmName: string
  /** YYYY-MM-DD farm-local calendar date */
  date: string
  locale: Locale
  zones: ZoneSummary[]
  queue: QueueItem[]
  /** null or undefined until every shown farm's device list has loaded */
  devices?: DeviceHealth[] | null
  /** true when a shown farm did not send alerts (no field_ops scope) */
  alertsUnknown?: boolean
  // Each section below: left out when not passed or empty, "Unavailable" when null.
  /** latest handover of each farm */
  shiftHandovers?: Array<ShiftHandover & { farmName?: string }> | null
  unsettledFeedShortfalls?: BriefingShortfall[] | null
  overdueWorkOrders?: BriefingWorkOrder[] | null
  pendingIrrigationPlans?: BriefingPlan[] | null
}

export interface BriefingShortfall {
  name: string
  code: string
  requestedKg: number | null
  issuedKg: number | null
}

export interface BriefingWorkOrder {
  title: string
  zoneCode: string | null
  dueDate: string
  priority: WorkOrder['priority']
}

export interface BriefingPlan {
  zoneCode: string
  planDate: string
  plannedDepthMm: number | null
  status: string
}

export interface BriefingSection {
  id: 'zones' | 'plans' | 'overdue' | 'feed' | 'handover' | 'missing'
  heading: string
  /** empty means nothing to report */
  lines: string[]
}

export interface BriefingModel {
  farmLabel: string
  date: string
  summary: string[]
  allClear: boolean
  alerts: { heading: string; note: string | null; groups: Array<{ severity: Severity; label: string; count: string; lines: string[] }> }
  sections: BriefingSection[]
}

const SEVERITY_ORDER: Severity[] = ['CRITICAL', 'WARNING', 'INFO']
const SEVERITY_RANK: Record<Severity, number> = { CRITICAL: 3, WARNING: 2, INFO: 1 }

function sortOpenAlerts(items: QueueItem[]): QueueItem[] {
  return [...items]
    .filter((i) => i.alert.status !== 'RESOLVED')
    .sort((a, b) =>
      SEVERITY_RANK[b.alert.severity] - SEVERITY_RANK[a.alert.severity] ||
      (a.alert.status === 'OPEN' ? 0 : 1) - (b.alert.status === 'OPEN' ? 0 : 1) ||
      b.alert.lastSeenDate.localeCompare(a.alert.lastSeenDate) ||
      a.zoneCode.localeCompare(b.zoneCode),
    )
}

const PRIORITY_RANK: Record<WorkOrder['priority'], number> = { high: 3, normal: 2, low: 1 }

/**
 * The briefing as localized text parts, shared by the WhatsApp text and the A4 sheet.
 * Human-readable labels (zero raw enum codes); `—` for missing values, never `0`.
 */
export function buildBriefing(input: MorningBriefingInput): BriefingModel {
  const {
    farmName, date, locale, zones, queue, devices = null, alertsUnknown = false,
    shiftHandovers, unsettledFeedShortfalls, overdueWorkOrders, pendingIrrigationPlans,
  } = input
  const num = (v: number, digits?: number) => fmtNum(v, locale, digits)
  const openAlerts = sortOpenAlerts(queue)
  const measuredZones = zones.filter((z) => z.latestWaterStatus != null)
  const hasWaterStatus = measuredZones.length > 0
  const attentionZones = zones
    .filter((z) => z.latestWaterStatus === 'CRITICAL' || z.latestWaterStatus === 'STRESS')
    .sort((a, b) => {
      const rank = (s: ZoneSummary['latestWaterStatus']) => (s === 'CRITICAL' ? 2 : 1)
      return rank(b.latestWaterStatus) - rank(a.latestWaterStatus) || a.code.localeCompare(b.code)
    })

  const missingMoistureZones = zones.filter((z) => z.latestClosingMm == null || z.latestWaterStatus == null)
  const staleDevices = devices ? devices.filter((d) => d.stale) : []

  // Summary bullets (missing stays "—", never coerced to 0)
  const summary = [
    t(locale, 'briefing.summaryZones', { count: num(zones.length, 0) }),
    t(locale, 'briefing.summaryStress', {
      count: hasWaterStatus ? num(attentionZones.length, 0) : '—',
    }),
    t(locale, 'briefing.summaryAlerts', { count: alertsUnknown ? '—' : num(openAlerts.length, 0) }),
    devices == null
      ? t(locale, 'briefing.summaryDevicesMissing')
      : t(locale, 'briefing.summaryDevices', {
          online: num(devices.filter((d) => !d.stale).length, 0),
          total: num(devices.length, 0),
        }),
  ]

  const alerts: BriefingModel['alerts'] = { heading: t(locale, 'briefing.alertsHeading'), note: null, groups: [] }
  if (alertsUnknown) alerts.note = t(locale, 'briefing.alertsUnavailable')
  else if (openAlerts.length === 0) alerts.note = t(locale, 'briefing.allClearAlerts')
  else {
    for (const sev of SEVERITY_ORDER) {
      const group = openAlerts.filter((i) => i.alert.severity === sev)
      if (group.length === 0) continue
      alerts.groups.push({
        severity: sev,
        label: formatEnumLabel(sev, locale), count: num(group.length, 0),
        lines: group.map((item) => {
          const title = formatEnumLabel(item.alert.code, locale)
          const detail = alertText(item.alert, locale)
          const body = detail && detail !== title ? `${title}: ${detail}` : title
          return `${item.zoneCode} — ${body}`
        }),
      })
    }
  }

  const sections: BriefingSection[] = []
  const add = <T,>(id: BriefingSection['id'], headingKey: string, items: T[] | null | undefined, line: (item: T) => string[]) => {
    if (items === undefined) return
    sections.push({
      id,
      heading: t(locale, headingKey),
      lines: items === null ? [t(locale, 'briefing.unavailable')] : items.flatMap(line),
    })
  }

  add('zones', 'briefing.zonesHeading', hasWaterStatus ? attentionZones : null, (z) => {
    const waterLabel = z.latestClosingMm == null ? '—' : `${num(z.latestClosingMm)} mm`
    const cropPart = z.cropCode ? ` (${formatEnumLabel(z.cropCode, locale)})` : ''
    return [`${z.code}${cropPart}: ${formatEnumLabel(z.latestWaterStatus, locale)}, ${waterLabel}`]
  })
  add('plans', 'briefing.plansHeading', pendingIrrigationPlans, (p) => [
    `${p.zoneCode}: ${fmtDate(p.planDate, locale)}, ${p.plannedDepthMm == null ? '—' : `${num(p.plannedDepthMm)} mm`}, ${t(locale, `setup.plans.status.${p.status}`)}`,
  ])
  const byPriority = overdueWorkOrders && [...overdueWorkOrders].sort((a, b) =>
    PRIORITY_RANK[b.priority] - PRIORITY_RANK[a.priority] || a.dueDate.localeCompare(b.dueDate))
  add('overdue', 'briefing.overdueHeading', byPriority, (o) => [
    t(locale, 'briefing.overdueLine', {
      title: o.zoneCode ? `${o.title} (${o.zoneCode})` : o.title,
      date: fmtDate(o.dueDate, locale),
      priority: t(locale, `work.priorityValue.${o.priority}`),
    }),
  ])
  add('feed', 'briefing.feedHeading', unsettledFeedShortfalls, (f) => [
    t(locale, 'briefing.feedLine', {
      name: f.name && f.name !== f.code ? `${f.name} (${f.code})` : f.code,
      requested: f.requestedKg == null ? '—' : `${num(f.requestedKg)} kg`,
      issued: f.issuedKg == null ? '—' : `${num(f.issuedKg)} kg`,
    }),
  ])
  // The handover's own counts are left out: the server stores 0 for areas it could not count.
  add('handover', 'briefing.handoverHeading', shiftHandovers, (h) => [
    [
      (shiftHandovers?.length ?? 0) > 1 ? h.farmName : null,
      t(locale, `handover.shiftName.${h.shiftLabel}`),
      t(locale, `handover.domainName.${h.domain}`),
      h.recordedByName ?? t(locale, 'team.unnamed'),
      fmtDate(h.createdAt.slice(0, 10), locale),
    ].filter(Boolean).join(', '),
    h.note,
  ])

  const missing: string[] = []
  if (alertsUnknown) missing.push(t(locale, 'briefing.missingAlerts'))
  if (devices == null) missing.push(t(locale, 'briefing.missingDevices'))
  if (missingMoistureZones.length > 0) {
    missing.push(t(locale, 'briefing.missingZonesMoisture', {
      count: num(missingMoistureZones.length, 0),
      zones: missingMoistureZones.map((z) => z.code).join(', '),
    }))
  }
  if (staleDevices.length > 0) {
    missing.push(t(locale, 'briefing.missingStaleDevices', {
      count: num(staleDevices.length, 0),
      devices: staleDevices.map((d) => d.serial).join(', '),
    }))
  }
  sections.push({ id: 'missing', heading: t(locale, 'briefing.missingHeading'), lines: missing })

  // All-clear only when nothing needs action and nothing is unknown
  const extras = [shiftHandovers, unsettledFeedShortfalls, overdueWorkOrders, pendingIrrigationPlans]
  const allClear = !alertsUnknown && openAlerts.length === 0 && attentionZones.length === 0 && missing.length === 0
    && extras.every((x) => x === undefined || (x !== null && x.length === 0))

  return { farmLabel: farmName.trim() || '—', date: fmtDate(date, locale), summary, allClear, alerts, sections }
}

/** Pure formatter: a WhatsApp-ready plain-text morning briefing with `*bold*` and `- ` bullets. */
export function formatMorningBriefing(input: MorningBriefingInput): string {
  const { locale } = input
  const model = buildBriefing(input)
  const lines = [`*${t(locale, 'briefing.title')}* — ${model.farmLabel}`, model.date, '']
  lines.push(...model.summary.map((s) => `- ${s}`))

  if (model.allClear) {
    lines.push('', t(locale, 'briefing.allClear'))
  } else {
    lines.push('', `*${model.alerts.heading}*`)
    if (model.alerts.note) lines.push(`- ${model.alerts.note}`)
    for (const group of model.alerts.groups) {
      lines.push(`*${group.label}* (${group.count})`, ...group.lines.map((l) => `- ${l}`))
    }
    for (const section of model.sections) {
      if (section.lines.length === 0) continue
      // a handover note sits under its header line, not as a bullet of its own
      lines.push('', `*${section.heading}*`, ...section.lines.map((l, i) =>
        section.id === 'handover' && i % 2 === 1 ? `  ${l}` : `- ${l}`))
    }
  }

  lines.push('', `_${t(locale, 'briefing.footer')}_`)
  return lines.join('\n')
}
