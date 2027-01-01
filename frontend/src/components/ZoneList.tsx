import { useEffect, useMemo, useState } from 'react'
import { fmtDate, fmtNum } from '../lib/locale'
import { t, type Locale } from '../i18n'
import { formatEnumLabel } from '../lib/format'
import { isStale } from '../lib/staleness'
import { BookmarkPlus, Link2, Trash2 } from 'lucide-react'
import { availableShare, waterTone } from '../lib/water'
import { filterZones, pageOf, type ZoneFilter } from '../lib/zoneFilter'
import {
  buildZoneFilterShareUrl,
  loadSavedZoneFilters,
  persistSavedZoneFilters,
  readZoneFilterFromUrl,
  type SavedZoneFilter,
} from '../lib/savedFilters'
import type { WaterStatus, ZoneSummary } from '../types/api'
import { Badge, Button, Pagination, Progress } from './ui'
import { PassportButton } from './AssetPassportDrawer'

const PAGE_SIZE = 12

export default function ZoneList({ zones, selectedId, onSelect, locale = 'en', staleByZone = {} }: {
  zones: ZoneSummary[]
  selectedId: string | null
  onSelect: (id: string) => void
  locale?: Locale
  staleByZone?: Record<string, string>
}) {
  const initialFromUrl = useMemo(() => (typeof window === 'undefined' ? null : readZoneFilterFromUrl()), [])
  const [query, setQuery] = useState(initialFromUrl?.query ?? '')
  const [status, setStatus] = useState<ZoneFilter['status']>(initialFromUrl?.status ?? '')
  const [alertsOnly, setAlertsOnly] = useState(initialFromUrl?.alertsOnly ?? false)
  const [savedFilters, setSavedFilters] = useState<SavedZoneFilter[]>(() => (typeof window === 'undefined' ? [] : loadSavedZoneFilters()))
  const [copiedShare, setCopiedShare] = useState(false)
  const [page, setPage] = useState(1)
  const currentFilter: ZoneFilter = { query, status, alertsOnly }
  const hasActiveFilter = Boolean(query.trim() || status || alertsOnly)
  const filtered = useMemo(() => filterZones(zones, { query, status, alertsOnly }), [zones, query, status, alertsOnly])
  const pages = Math.max(1, Math.ceil(filtered.length / PAGE_SIZE))
  const visible = filtered.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE)
  const saveCurrentFilter = () => {
    const suggested = [query.trim(), status ? formatEnumLabel(status, locale) : '', alertsOnly ? t(locale, 'zones.alertsOnly') : '']
      .filter(Boolean)
      .join(' · ')
    const name = typeof window !== 'undefined' ? window.prompt(t(locale, 'savedFilters.namePrompt'), suggested)?.trim() : ''
    if (!name) return
    const next: SavedZoneFilter[] = [
      { id: `${Date.now()}`, name: name.slice(0, 48), filter: { query, status, alertsOnly } },
      ...savedFilters.filter((f) => f.name.toLowerCase() !== name.toLowerCase()),
    ].slice(0, 20)
    setSavedFilters(next)
    persistSavedZoneFilters(next)
  }
  const applyPreset = (preset: SavedZoneFilter) => {
    setQuery(preset.filter.query)
    setStatus(preset.filter.status)
    setAlertsOnly(preset.filter.alertsOnly)
  }
  const removePreset = (id: string) => {
    const next = savedFilters.filter((f) => f.id !== id)
    setSavedFilters(next)
    persistSavedZoneFilters(next)
  }
  const copyShareLink = async () => {
    if (typeof window === 'undefined') return
    const url = buildZoneFilterShareUrl(currentFilter)
    try {
      await navigator.clipboard.writeText(url)
      setCopiedShare(true)
      window.setTimeout(() => setCopiedShare(false), 2000)
    } catch {
      window.prompt(t(locale, 'savedFilters.copyFallback'), url)
    }
  }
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
        {hasActiveFilter && (
          <>
            <Button type="button" variant="secondary" icon={BookmarkPlus} onClick={saveCurrentFilter}>
              {t(locale, 'savedFilters.save')}
            </Button>
            <Button type="button" variant="secondary" icon={Link2} onClick={() => void copyShareLink()}>
              {copiedShare ? t(locale, 'savedFilters.copied') : t(locale, 'savedFilters.share')}
            </Button>
          </>
        )}
      </div>
      {savedFilters.length > 0 && (
        <div className="mb-2 flex flex-wrap items-center gap-1.5" aria-label={t(locale, 'savedFilters.heading')}>
          {savedFilters.map((preset) => (
            <span key={preset.id} className="inline-flex items-center gap-1">
              <Button type="button" variant="secondary" onClick={() => applyPreset(preset)}>
                {preset.name}
              </Button>
              <button
                type="button"
                className="icon-btn"
                aria-label={t(locale, 'savedFilters.delete', { name: preset.name })}
                onClick={() => removePreset(preset.id)}
              >
                <Trash2 size={14} aria-hidden="true" />
              </button>
            </span>
          ))}
        </div>
      )}
      {zones.length === 0 && <p className="muted p-4">{t(locale, 'zones.empty')}</p>}
      {zones.length > 0 && filtered.length === 0 && <p className="muted p-4">{t(locale, 'quickSearch.empty')}</p>}
      {visible.map((z) => (
        <div key={z.id} className={`zone ${z.id === selectedId ? 'sel' : ''}`}>
          <span className="flex items-center justify-between gap-2">
            <button type="button" className="zone-select" aria-pressed={z.id === selectedId} onClick={() => onSelect(z.id)}><strong>{z.code}</strong> · {z.name}</button>
            <span className="flex flex-wrap items-center gap-1">
              {z.latestWaterStatus && <Badge tone={z.latestWaterStatus}>{formatEnumLabel(z.latestWaterStatus, locale)}</Badge>}
              {isStale(z.latestSnapshotDate, staleByZone[z.id] ?? null) && <Badge tone="WARNING">{t(locale, 'workspace.staleDay')}</Badge>}
              <span className="zone-action"><PassportButton farmId={z.farmId} assetType="zone" assetId={z.id} locale={locale} /></span>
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
        </div>
      ))}
      <Pagination page={page} pages={pages} onChange={setPage} locale={locale} />
    </div>
  )
}
