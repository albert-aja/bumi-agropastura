import { X } from 'lucide-react'
import { t, type Locale } from '../../i18n'
import { fmtNum } from '../../lib/locale'
import type { Tracker } from '../../types/api'

export default function TrackerCard({ tracker, locale, onClose }: { tracker: Tracker; locale: Locale; onClose: () => void }) {
  const seen = tracker.latest && new Date(tracker.latest.ts).toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB',
    { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' })
  return (
    <aside className="tracker-card">
      <div className="flex items-start justify-between gap-2">
        <div>
          <strong>{tracker.label}</strong>
          <div className="muted">{t(locale, `map.tracker.${tracker.kind}`)}</div>
        </div>
        <button type="button" className="tracker-close" aria-label={t(locale, 'ui.cancel')} onClick={onClose}><X size={16} aria-hidden /></button>
      </div>
      <p>{seen ? t(locale, 'map.tracker.lastSeen', { time: seen }) : t(locale, 'map.tracker.never')}</p>
      {tracker.batteryV !== null && <p>{t(locale, 'map.tracker.battery', { v: fmtNum(tracker.batteryV, locale) })}</p>}
      {tracker.outside && <p className="text-warn">{t(locale, 'map.tracker.outside')}</p>}
      {tracker.stale && tracker.latest && <p className="muted">{t(locale, 'map.tracker.stale')}</p>}
    </aside>
  )
}
