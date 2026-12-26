import { useEffect, useMemo, useState } from 'react'
import { fmtDate, fmtNum } from '../lib/locale'
import { t, type Locale } from '../i18n'
import { formatEnumLabel } from '../lib/format'
import { availableShare, waterTone } from '../lib/water'
import type { ZoneSummary } from '../types/api'
import { Badge, Pagination, Progress } from './ui'

export default function ZoneList({ zones, selectedId, onSelect, locale = 'en' }: {
  zones: ZoneSummary[]
  selectedId: string | null
  onSelect: (id: string) => void
  locale?: Locale
}) {
  const [query, setQuery] = useState('')
  const [page, setPage] = useState(1)
  const filtered = useMemo(() => zones.filter((zone) =>
    `${zone.code} ${zone.name} ${zone.farmName} ${zone.cropCode ?? ''}`.toLocaleLowerCase().includes(query.trim().toLocaleLowerCase()),
  ), [zones, query])
  const pages = Math.max(1, Math.ceil(filtered.length / 12))
  const visible = filtered.slice((page - 1) * 12, page * 12)
  useEffect(() => setPage(1), [query, zones])
  return (
    <div>
      <h3 className="pane-title">{t(locale, 'zones.title')}</h3>
      {zones.length > 8 && <input type="search" aria-label={t(locale, 'ui.search')} value={query}
        onChange={(event) => setQuery(event.target.value)} />}
      {zones.length === 0 && <p className="muted p-4">{t(locale, 'zones.empty')}</p>}
      {zones.length > 0 && filtered.length === 0 && <p className="muted p-4">{t(locale, 'quickSearch.empty')}</p>}
      {visible.map((z) => (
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
      <Pagination page={page} pages={pages} onChange={setPage} locale={locale} />
    </div>
  )
}
