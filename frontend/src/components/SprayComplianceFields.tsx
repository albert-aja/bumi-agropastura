import { ShieldCheck, Clock } from 'lucide-react'
import { t, type Locale } from '../i18n'
import { fmtNum } from '../lib/locale'
import type { Treatment } from '../types/api'
import { Badge } from './ui'

export const PPE_KEYS = ['mask', 'gloves', 'boots', 'goggles', 'apron'] as const
export type PpeKey = (typeof PPE_KEYS)[number]

/** Checkboxes + REI hours numeric input for ISPO/RSPO spray log form. */
export function SprayComplianceFields({
  locale,
  ppe,
  reiHours,
  onPpeChange,
  onReiChange,
}: {
  locale: Locale
  ppe: Record<PpeKey, boolean>
  reiHours: string
  onPpeChange: (key: PpeKey, checked: boolean) => void
  onReiChange: (value: string) => void
}) {
  return (
    <div className="stack">
      <div>
        <div className="flex items-center gap-2 mb-1">
          <ShieldCheck size={14} aria-hidden="true" />
          <strong>{t(locale, 'spray.ppe')}</strong>
        </div>
        <div className="flex flex-wrap gap-3">
          {PPE_KEYS.map((key) => (
            <label key={key} className="inline-flex items-center gap-1">
              <input
                type="checkbox"
                checked={!!ppe[key]}
                onChange={(e) => onPpeChange(key, e.target.checked)}
              />
              {t(locale, `spray.ppe.${key}`)}
            </label>
          ))}
        </div>
      </div>
      <label>
        {t(locale, 'spray.reiHours')}
        <input
          type="number"
          min="0"
          max="8760"
          step="any"
          value={reiHours}
          onChange={(e) => onReiChange(e.target.value)}
          placeholder="—"
        />
      </label>
    </div>
  )
}

/** Compact PPE summary + active REI countdown/re-entry badge for spray history table. */
export function SprayComplianceSummary({
  locale,
  treatment,
  timeZone,
}: {
  locale: Locale
  treatment: Treatment
  timeZone?: string
}) {
  const checked = treatment.ppeChecklist
    ? PPE_KEYS.filter((k) => treatment.ppeChecklist?.[k]).map((k) => t(locale, `spray.ppe.${k}`))
    : []
  const formatReentry = (iso: string) => {
    const dt = new Date(iso)
    if (Number.isNaN(dt.getTime())) return iso.replace('T', ' ').slice(0, 16)
    const tz = timeZone || 'Asia/Jakarta'
    try {
      const text = new Intl.DateTimeFormat(locale === 'id' ? 'id-ID' : 'en-GB', {
        timeZone: tz,
        year: 'numeric',
        month: '2-digit',
        day: '2-digit',
        hour: '2-digit',
        minute: '2-digit',
        hour12: false,
      }).format(dt)
      return `${text} (${tz})`
    } catch {
      return `${iso.replace('T', ' ').slice(0, 16)} UTC`
    }
  }

  return (
    <div className="flex flex-wrap items-center gap-2 text-xs">
      {checked.length > 0 ? <span>{checked.join(', ')}</span> : <span className="muted">—</span>}
      {treatment.reentryAllowedAt ? (
        <Badge tone={treatment.reiActive ? 'warn' : 'ok'}>
          <Clock size={12} aria-hidden="true" />{' '}
          {treatment.reiActive ? t(locale, 'spray.reiActive') : t(locale, 'spray.reentryAllowedAt')}
          {': '}
          {formatReentry(treatment.reentryAllowedAt)}
        </Badge>
      ) : treatment.reiHours != null ? (
        <span className="muted">{fmtNum(treatment.reiHours, locale, 1)} h</span>
      ) : (
        <span className="muted">{t(locale, 'spray.reiNone')}</span>
      )}
    </div>
  )
}
