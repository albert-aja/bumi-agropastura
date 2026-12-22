import { t, type Locale } from '../i18n'
import type { ZoneSummary } from '../types/api'

export default function ZoneList({ zones, selectedId, onSelect, locale = 'en' }: {
  zones: ZoneSummary[]
  selectedId: string | null
  onSelect: (id: string) => void
  locale?: Locale
}) {
  return (
    <div>
      <h3 className="pane-title">{t(locale, 'zones.title')}</h3>
      {zones.length === 0 && <p className="muted" style={{ padding: 14 }}>{t(locale, 'zones.empty')}</p>}
      {zones.map((z) => (
        <div key={z.id} className={`zone ${z.id === selectedId ? 'sel' : ''}`} onClick={() => onSelect(z.id)}>
          <strong>{z.code}</strong> — {z.name}{' '}
          {z.latestWaterStatus && <span className={`badge ${z.latestWaterStatus}`}>{z.latestWaterStatus}</span>}
          {z.openAlertCount > 0 && (
            <span className="badge CRITICAL">
              {t(locale, z.openAlertCount > 1 ? 'zones.alertMany' : 'zones.alertOne', { count: z.openAlertCount })}
            </span>
          )}
          <div className="meta">
            {z.farmName} · {z.cropCode ?? t(locale, 'zones.noActiveBatch')}{z.stage ? ` (${z.stage})` : ''} · {z.soilCode} · {z.areaM2} m²
          </div>
          <div className="meta">
            {z.latestClosingMm == null
              ? t(locale, 'zones.noSnapshotYet')
              : t(locale, 'zones.lastReading', {
                mm: z.latestClosingMm,
                date: z.latestSnapshotDate ?? '',
                fc: z.fieldCapacityMm ?? '—',
                wp: z.wiltingPointMm ?? '—',
              })}
          </div>
        </div>
      ))}
    </div>
  )
}
