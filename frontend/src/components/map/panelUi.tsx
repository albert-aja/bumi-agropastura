// Small pieces shared by the floating map panels.
import { X, type LucideIcon } from 'lucide-react'
import { t, type Locale } from '../../i18n'
import { formatEnumLabel } from '../../lib/format'
import { cn } from '../ui'

export function PanelHead({ title, icon: Icon, locale, onClose }: {
  title: React.ReactNode; icon?: LucideIcon; locale: Locale; onClose: () => void
}) {
  return (
    <div className="map-drawer-head">
      <strong className="map-drawer-title">
        {Icon && <Icon size={16} aria-hidden />}
        <span>{title}</span>
      </strong>
      <button type="button" className="map-icon-btn" onClick={onClose} aria-label={t(locale, 'common.close')}>
        <X size={15} aria-hidden />
      </button>
    </div>
  )
}

export function StatTile({ icon: Icon, label, value, tone }: {
  icon: LucideIcon; label: React.ReactNode; value: React.ReactNode; tone?: 'water' | 'warn' | 'ok'
}) {
  return (
    <div className="map-stat">
      <span className={cn('kpi-icon', tone)}><Icon size={16} aria-hidden /></span>
      <div className="min-w-0">
        <strong>{value}</strong>
        <span className="muted">{label}</span>
      </div>
    </div>
  )
}

/** Translated asset category, falling back to a humanised code for categories without a key. */
export function categoryLabel(locale: Locale, code: string): string {
  const key = `gis.category.${code}`
  const text = t(locale, key)
  return text === key ? formatEnumLabel(code, locale) : text
}
