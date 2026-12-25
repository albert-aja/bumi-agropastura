import { fmtDate, fmtNum } from '../lib/locale'
import { t, type Locale } from '../i18n'
import { formatEnumLabel } from '../lib/format'
import { availableShare, waterTone } from '../lib/water'
import type { ZoneSummary } from '../types/api'
import { Badge, Progress } from './ui'

export default function ZoneList({ zones, selectedId, onSelect, locale = 'en' }: {
  zones: ZoneSummary[]
  selectedId: string | null
  onSelect: (id: string) => void
  locale?: Locale
}) {
  return (
    <div>
      <h3 className="pane-title">{t(locale, 'zones.title')}</h3>
      {zones.length === 0 && <p className="muted p-4">{t(locale, 'zones.empty')}</p>}
      {zones.map((z) => (
        <button type="button" key={z.id} className={`zone ${z.id === selectedId ? 'sel' : ''}`} onClick={() => onSelect(z.id)}>
          <span className="flex items-center justify-between gap-2">
            <span><strong>{z.code}</strong> · {z.name}</span>
            {z.latestWaterStatus && <Badge tone={z.latestWaterStatus}>{formatEnumLabel(z.latestWaterStatus, locale)}</Badge>}
          </span>
          {z.activePhiUntilDate && <Badge tone="WARNING">{t(locale, 'phi.badge', { date: z.activePhiUntilDate })}</Badge>}
          <span className="meta">
            {z.farmName} · {z.cropCode ? formatEnumLabel(z.cropCode, locale) : t(locale, 'zones.noActiveBatch')} · {formatEnumLabel(z.soilCode, locale)} · {z.areaM2} m²
          </span>
          <Progress label={t(locale, 'zone.moisture')} tone={waterTone(z.latestWaterStatus)}
            value={availableShare(z.latestClosingMm, z.wiltingPointMm, z.fieldCapacityMm)} />
          <span className="meta">
            {z.latestClosingMm == null
              ? t(locale, 'zones.noSnapshotYet')
              : t(locale, 'zones.lastReading', { mm: fmtNum(z.latestClosingMm, locale), date: z.latestSnapshotDate ? fmtDate(z.latestSnapshotDate, locale) : '', fc: fmtNum(z.fieldCapacityMm, locale), wp: fmtNum(z.wiltingPointMm, locale) })}
            {z.openAlertCount > 0 && <> · {t(locale, z.openAlertCount > 1 ? 'zones.alertMany' : 'zones.alertOne', { count: z.openAlertCount })}</>}
          </span>
        </button>
      ))}
    </div>
  )
}
