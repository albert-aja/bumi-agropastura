import { t, type Locale } from '../i18n'
import type { QueueItem } from '../components/ActionQueue'
import type { DeviceHealth, Severity, ZoneSummary } from '../types/api'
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

/**
 * Pure formatter that produces a WhatsApp-ready plain-text morning briefing.
 * Uses `*bold*` and concise `- ` bullets, human-readable labels (zero raw enum codes),
 * and `—` for missing values (never coercing unknown data to `0`).
 */
export function formatMorningBriefing(input: MorningBriefingInput): string {
  const { farmName, date, locale, zones, queue, devices = null, alertsUnknown = false } = input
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

  const lines: string[] = []
  const farmLabel = farmName.trim() || '—'
  lines.push(`*${t(locale, 'briefing.title')}* — ${farmLabel}`)
  lines.push(fmtDate(date, locale))
  lines.push('')

  // Summary bullets (missing stays "—", never coerced to 0)
  lines.push(`- ${t(locale, 'briefing.summaryZones', { count: fmtNum(zones.length, locale, 0) })}`)
  lines.push(`- ${t(locale, 'briefing.summaryStress', {
    count: zones.length === 0 ? '—' : hasWaterStatus ? fmtNum(attentionZones.length, locale, 0) : '—',
  })}`)
  lines.push(`- ${t(locale, 'briefing.summaryAlerts', {
    count: alertsUnknown ? '—' : fmtNum(openAlerts.length, locale, 0),
  })}`)
  if (devices == null) {
    lines.push(`- ${t(locale, 'briefing.summaryDevicesMissing')}`)
  } else {
    const online = devices.filter((d) => !d.stale).length
    lines.push(`- ${t(locale, 'briefing.summaryDevices', {
      online: fmtNum(online, locale, 0),
      total: fmtNum(devices.length, locale, 0),
    })}`)
  }

  // All-clear shortcut when nothing needs action and no missing-data flags apply
  const hasMissing = alertsUnknown || devices == null || missingMoistureZones.length > 0 || staleDevices.length > 0
  if (!alertsUnknown && openAlerts.length === 0 && attentionZones.length === 0 && !hasMissing) {
    lines.push('')
    lines.push(t(locale, 'briefing.allClear'))
    lines.push('')
    lines.push(`_${t(locale, 'briefing.footer')}_`)
    return lines.join('\n')
  }

  // Open alerts grouped by severity (CRITICAL -> WARNING -> INFO)
  lines.push('')
  lines.push(`*${t(locale, 'briefing.alertsHeading')}*`)
  if (alertsUnknown) {
    lines.push(`- ${t(locale, 'briefing.alertsUnavailable')}`)
  } else if (openAlerts.length === 0) {
    lines.push(`- ${t(locale, 'briefing.allClearAlerts')}`)
  } else {
    for (const sev of SEVERITY_ORDER) {
      const group = openAlerts.filter((i) => i.alert.severity === sev)
      if (group.length === 0) continue
      lines.push(`*${formatEnumLabel(sev, locale)}* (${fmtNum(group.length, locale, 0)})`)
      for (const item of group) {
        const title = formatEnumLabel(item.alert.code, locale)
        const detail = alertText(item.alert, locale)
        const body = detail && detail !== title ? `${title}: ${detail}` : title
        lines.push(`- ${item.zoneCode} — ${body}`)
      }
    }
  }

  // Zones needing attention / irrigation
  if (attentionZones.length > 0) {
    lines.push('')
    lines.push(`*${t(locale, 'briefing.zonesHeading')}*`)
    for (const z of attentionZones) {
      const statusLabel = formatEnumLabel(z.latestWaterStatus, locale)
      const waterLabel = z.latestClosingMm == null ? '—' : `${fmtNum(z.latestClosingMm, locale)} mm`
      const cropPart = z.cropCode ? ` (${formatEnumLabel(z.cropCode, locale)})` : ''
      lines.push(`- ${z.code}${cropPart}: ${statusLabel}, ${waterLabel}`)
    }
  }

  // Missing-data flags
  if (hasMissing) {
    lines.push('')
    lines.push(`*${t(locale, 'briefing.missingHeading')}*`)
    if (alertsUnknown) {
      lines.push(`- ${t(locale, 'briefing.missingAlerts')}`)
    }
    if (devices == null) {
      lines.push(`- ${t(locale, 'briefing.missingDevices')}`)
    }
    if (missingMoistureZones.length > 0) {
      lines.push(`- ${t(locale, 'briefing.missingZonesMoisture', {
        count: fmtNum(missingMoistureZones.length, locale, 0),
        zones: missingMoistureZones.map((z) => z.code).join(', '),
      })}`)
    }
    if (staleDevices.length > 0) {
      lines.push(`- ${t(locale, 'briefing.missingStaleDevices', {
        count: fmtNum(staleDevices.length, locale, 0),
        devices: staleDevices.map((d) => d.serial).join(', '),
      })}`)
    }
  }

  lines.push('')
  lines.push(`_${t(locale, 'briefing.footer')}_`)
  return lines.join('\n')
}
