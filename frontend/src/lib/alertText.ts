import { t, type Locale } from '../i18n'
import type { Json } from '../types/api'
import { formatEnumLabel } from './format'
import { fmtDate, fmtNum } from './locale'
import { phrase } from './traceNotes'

/** Alert wording comes from the code and the values in `details`. The server's English sentence is the fallback. */
export interface AlertLike { code: string; message: string; details?: Json; lastSeenDate?: string | null }

const percent = (ratio: unknown, locale: Locale) => (typeof ratio === 'number' ? `${fmtNum(ratio * 100, locale, 0)}%` : null)

export function alertText(alert: AlertLike, locale: Locale): string {
  const d: Record<string, unknown> = { ...(alert.details as Record<string, unknown> | null) }
  let key = alert.code
  if (Array.isArray(d.windows)) {
    const worst = (d.windows as Record<string, unknown>[]).find((w) => w.code === alert.code)
    if (worst) {
      key = 'LINE_FAULT'
      d.flow = percent(worst.qRatio, locale)
      d.pressure = percent(worst.pRatio, locale) ?? '—'
    }
  } else if (key === 'SUSPECT_CLOG_OR_LEAK' && typeof d.qRatio === 'number') {
    key = d.qRatio < 1 ? 'ZONE_CLOG' : 'ZONE_LEAK'
    d.flow = percent(d.qRatio, locale)
  }
  if (Array.isArray(d.exceeded) && d.exceeded.length) {
    Object.assign(d, [...(d.exceeded as Record<string, number>[])].sort((a, b) => b.ratio - a.ratio)[0])
  }
  if (key === 'LOW_MOISTURE_WARN' || key === 'WATER_STRESS') key = 'LOW_MOISTURE'
  if (key === 'FERTILIZER_EXPIRY') key = String(d.expiresOn) <= (alert.lastSeenDate ?? '') ? 'FERTILIZER_PAST' : 'FERTILIZER_SOON'
  if (key === 'NUTRIENT_PLAN_SHORT' && ['shortN', 'shortP', 'shortK'].every((k) => typeof d[k] === 'number')) {
    d.amounts = (['N', 'P', 'K'] as const).filter((x) => (d[`short${x}`] as number) > 0)
      .map((x) => `${x} ${fmtNum(d[`short${x}`] as number, locale)} kg`).join(', ')
  }
  if (key === 'NUTRIENT_DEFICIT') {
    const list = new Set([
      ...(Array.isArray(d.belowMinimum) ? d.belowMinimum.map(String) : []),
      ...(Array.isArray(d.unmetDemand) ? d.unmetDemand.map(String) : []),
    ])
    if (list.size) d.nutrients = [...list].join(', ')
  }
  if (key === 'TELEMETRY_STALE' && d.minutesSinceLastSeen == null) key = 'TELEMETRY_NEVER'

  if (key === 'PARASITE_CONTROL_DUE' && typeof d.cueType === 'string') {
    const type = d.cueType === 'PADDOCK_MOVE' || d.cueType === 'SEASONAL' ? d.cueType : 'INTERVAL'
    d.review = t(locale, `alertMsg.parasiteReview.${type}`)
    key = d.state === 'OVERDUE' ? 'PARASITE_OVERDUE' : d.nextDueDate ? 'PARASITE_DUE_SOON' : 'PARASITE_NEVER_TREATED'
  }

  if (key === 'FIRE_PATROL_SMOKE' && d.note) key = 'FIRE_PATROL_SMOKE_NOTE'

  if (key === 'VET_FOLLOW_UP_DUE' && !d.target) key = 'VET_FOLLOW_UP_DUE_NO_TARGET'

  const template = t(locale, `alertMsg.${key}`)
  if (template === `alertMsg.${key}`) return alert.message
  let complete = true
  const text = template.replace(/\{(\w+)\}/g, (_, name: string) => {
    const value = d[name]
    if (value === null || value === undefined) { complete = false; return '' }
    if (typeof value === 'number') return fmtNum(value, locale)
    if (Array.isArray(value)) return value.map((v) => phrase(String(v), locale)).join(', ')
    const s = String(value)
    if (/^\d{4}-\d{2}-\d{2}$/.test(s)) return fmtDate(s, locale)
    if (name === 'stage') return formatEnumLabel(s, locale)
    if (name === 'bearing') return t(locale, `fire.dir.${s}`)
    return name === 'reason' ? phrase(s, locale) : s
  })
  if (!complete) return alert.message
  return typeof d.deviceName === 'string' ? `${d.deviceName}: ${text}` : text
}
