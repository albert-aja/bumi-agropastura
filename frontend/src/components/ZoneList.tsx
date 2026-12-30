import { useEffect, useMemo, useState } from 'react'
import { fmtDate, fmtNum } from '../lib/locale'
import { t, type Locale } from '../i18n'
import { formatEnumLabel } from '../lib/format'
import { isStale } from '../lib/staleness'
import { availableShare, waterTone } from '../lib/water'
import { filterZones, pageOf, type ZoneFilter } from '../lib/zoneFilter'
import type { WaterStatus, ZoneSummary } from '../types/api'
import { Badge, Pagination, Progress } from './ui'
import { PassportButton } from './AssetPassportDrawer'

const PAGE_SIZE = 12

export default function ZoneList({ zones, selectedId, onSelect, locale = 'en', staleByZone = {} }: {
  zones: ZoneSummary[]
  selectedId: string | null
  onSelect: (id: string) => void
  locale?: Locale
  staleByZone?: Record<string, string>
}) {
  const [query, setQuery] = useState('')
  const [status, setStatus] = useState<ZoneFilter['status']>('')
  const [alertsOnly, setAlertsOnly] = useState(false)
  const [page, setPage] = useState(1)
  const filtered = useMemo(() => filterZones(zones, { query, status, alertsOnly }), [zones, query, status, alertsOnly])
  const pages = Math.max(1, Math.ceil(filtered.length / PAGE_SIZE))
  const visible = filtered.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE)
  useEffect(() => setPage(1), [query, status, alertsOnly])
  useEffect(() => {
    if (selectedId) setPage(pageOf(filtered, selectedId, PAGE_SIZE))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [selectedId])
  useEffect(() => { setPage((cur) => Math.min(cur, pages)) }, [pages])
  return (
    <div>
      <h3 className="pane-title">{t(locale, 'zones.title')}</h3>
      <div className="filter-row mb-2">
        <input type="search" aria-label={t(locale, 'ui.search')} value={query}
          onChange={(event) => setQuery(event.target.value)} />
        <label>{t(locale, 'zones.filterStatus')}
          <select value={status} onChange={(event) => setStatus(event.target.value as ZoneFilter['status'])}>
            <option value="">{t(locale, 'alerts.allStatuses')}</option>
            {(['OK', 'STRESS', 'CRITICAL'] as WaterStatus[]).map((s) => (
              <option key={s} value={s}>{formatEnumLabel(s, locale)}</option>
            ))}
            <option value="none">{t(locale, 'zones.statusNone')}</option>
          </select>
        </label>
        <label className="flex-row items-center gap-2">
          <input type="checkbox" checked={alertsOnly} onChange={(event) => setAlertsOnly(event.target.checked)} />
          {t(locale, 'zones.alertsOnly')}
        </label>
      </div>
      {zones.length === 0 && <p className="muted p-4">{t(locale, 'zones.empty')}</p>}
      {zones.length > 0 && filtered.length === 0 && <p className="muted p-4">{t(locale, 'quickSearch.empty')}</p>}
      {visible.map((z) => (
        <button type="button" key={z.id} className={`zone ${z.id === selectedId ? 'sel' : ''}`} onClick={() => onSelect(z.id)}>
          <span className="flex items-center justify-between gap-2">
            <span><strong>{z.code}</strong> · {z.name}</span>
            <span className="flex flex-wrap items-center gap-1">
              {z.latestWaterStatus && <Badge tone={z.latestWaterStatus}>{formatEnumLabel(z.latestWaterStatus, locale)}</Badge>}
              {isStale(z.latestSnapshotDate, staleByZone[z.id] ?? null) && <Badge tone="WARNING">{t(locale, 'workspace.staleDay')}</Badge>}
              <PassportButton farmId={z.farmId} assetType="zone" assetId={z.id} locale={locale} />
            </span>
          </span>
          {z.activePhiUntilDate && <Badge tone="WARNING">{t(locale, 'phi.badge', { date: z.activePhiUntilDate })}</Badge>}
          <span className="meta">
            {z.farmName} · {z.cropCode ? formatEnumLabel(z.cropCode, locale) : t(locale, 'zones.noActiveBatch')} · {z.soilCode ? formatEnumLabel(z.soilCode, locale) : t(locale, 'zones.soilless')} · {z.areaM2} m²
          </span>
          <Progress label={t(locale, 'zone.moisture')} tone={waterTone(z.latestWaterStatus)}
            value={availableShare(z.latestClosingMm, z.wiltingPointMm, z.fieldCapacityMm)} />
          <span className="meta">
            {z.latestClosingMm == null
              ? t(locale, 'zones.noSnapshotYet')
              : z.fieldCapacityMm == null || z.wiltingPointMm == null
              ? t(locale, 'zones.soilless')
              : t(locale, 'zones.lastReading', { mm: fmtNum(z.latestClosingMm, locale), date: z.latestSnapshotDate ? fmtDate(z.latestSnapshotDate, locale) : '', fc: fmtNum(z.fieldCapacityMm, locale), wp: fmtNum(z.wiltingPointMm, locale) })}
            {z.openAlertCount > 0 && <> · {t(locale, z.openAlertCount > 1 ? 'zones.alertMany' : 'zones.alertOne', { count: z.openAlertCount })}</>}
          </span>
        </button>
      ))}
      <Pagination page={page} pages={pages} onChange={setPage} locale={locale} />
    </div>
  )
}
