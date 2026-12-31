import { useEffect, useMemo, useState } from 'react'
import { AlertTriangle, CalendarClock, Link2Off, TrendingDown, Wallet } from 'lucide-react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { downloadCsv, type CsvRow } from '../lib/csv'
import { fmtDate, fmtNum } from '../lib/locale'
import type { MilestoneEstimate, MrpDemandLine, MrpForecast } from '../types/api'
import { Badge, Button, EmptyState, KpiCard, MilestoneList, Notice, TableCard } from './ui'

type Horizon = 30 | 90 | 180
type CategoryFilter = 'all' | MrpDemandLine['category']
type MilestoneDomainFilter = 'all' | MilestoneEstimate['domain']

const HORIZONS: Horizon[] = [30, 90, 180]
const CATEGORIES: CategoryFilter[] = ['all', 'fertilizer', 'feed', 'vaccine', 'seedling_stock']
const MILESTONE_DOMAINS: MilestoneDomainFilter[] = ['all', 'crop', 'oil_palm', 'poultry', 'aquaculture']

function statusTone(status: MrpDemandLine['status']): 'ok' | 'warn' | 'bad' | 'info' {
  switch (status) {
    case 'shortfall': return 'bad'
    case 'insufficient_data': return 'warn'
    case 'unlinked': return 'info'
    default: return 'ok'
  }
}

function fmtQty(value: number | null, unit: string, locale: Locale): string {
  if (value === null || value === undefined) return '—'
  return `${fmtNum(value, locale)} ${unit}`
}

function fmtCost(value: number | null, locale: Locale): string {
  if (value === null || value === undefined) return '—'
  return `Rp ${fmtNum(value, locale)}`
}

export function buildMrpCsvRows(lines: MrpDemandLine[], locale: Locale, showCost: boolean): CsvRow[] {
  return lines.map((l) => {
    const base: CsvRow = {
      [t(locale, 'mrp.colItem')]: l.itemName,
      category: t(locale, `mrp.cat.${l.category}`),
      [t(locale, 'mrp.colDemand')]: l.projectedDemandQty,
      unit: l.unit,
      [t(locale, 'mrp.colAvailable')]: l.availableStockQty,
      held: l.heldStockQty,
      [t(locale, 'mrp.colShortfall')]: l.shortfallQty,
      [t(locale, 'mrp.colDos')]: l.daysOfSupply,
      [t(locale, 'mrp.colNeedDate')]: l.earliestNeedDate,
      [t(locale, 'mrp.colStatus')]: t(locale, `mrp.status.${l.status}`),
      placeholder: l.isPlaceholder ? t(locale, 'mrp.placeholderTag') : '',
      [t(locale, 'mrp.colSources')]: l.sources.join('; '),
    }
    if (showCost) {
      base[t(locale, 'mrp.colCost')] = l.estimatedShortfallCost
    }
    return base
  })
}

export function MrpForecastView({
  data,
  horizon,
  category,
  shortfallsOnly,
  loading,
  err,
  canViewCost,
  locale,
  onHorizon,
  onCategory,
  onShortfallsOnly,
}: {
  data: MrpForecast | null
  horizon: Horizon
  category: CategoryFilter
  shortfallsOnly: boolean
  loading: boolean
  err: string
  canViewCost: boolean
  locale: Locale
  onHorizon: (h: Horizon) => void
  onCategory: (c: CategoryFilter) => void
  onShortfallsOnly: (v: boolean) => void
}) {
  const filtered = useMemo(() => {
    if (!data) return []
    return data.lines.filter((l) => {
      if (category !== 'all' && l.category !== category) return false
      if (shortfallsOnly && l.status !== 'shortfall') return false
      return true
    })
  }, [data, category, shortfallsOnly])

  const earliestShortfall = useMemo(() => {
    if (!data) return null
    const dates = data.lines
      .filter((l) => l.status === 'shortfall' && l.earliestNeedDate)
      .map((l) => l.earliestNeedDate as string)
      .sort()
    return dates[0] ?? null
  }, [data])

  const [milestoneDomain, setMilestoneDomain] = useState<MilestoneDomainFilter>('all')

  const filteredMilestones = useMemo(() => {
    const all = data?.milestones ?? []
    if (milestoneDomain === 'all') return all
    return all.filter((m) => m.domain === milestoneDomain)
  }, [data, milestoneDomain])

  const showCost = canViewCost && data?.estimatedTotalShortfallCost !== undefined

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h3 className="text-base font-semibold">{t(locale, 'mrp.title')}</h3>
          <p className="muted text-sm">{t(locale, 'mrp.subtitle')}</p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          {data && (
            <span className="muted text-xs tabular-nums">
              {t(locale, 'mrp.asOf', { date: fmtDate(data.asOfDate, locale) })}
            </span>
          )}
          <Button
            disabled={filtered.length === 0}
            onClick={() => downloadCsv(`agri-mrp-${horizon}d.csv`, buildMrpCsvRows(filtered, locale, showCost))}
          >
            {t(locale, 'mrp.exportCsv')}
          </Button>
        </div>
      </div>

      <Notice tone="warn">{t(locale, 'mrp.advisoryNotice')}</Notice>
      {err && <Notice tone="error">{err}</Notice>}

      <div className="kpi-grid">
        <KpiCard
          icon={TrendingDown}
          tone={(data?.shortfallCount ?? 0) > 0 ? 'bad' : 'ok'}
          label={t(locale, 'mrp.kpiShortfalls')}
          value={<span className="tabular-nums">{data ? data.shortfallCount : '—'}</span>}
        />
        <KpiCard
          icon={Link2Off}
          tone={(data?.unlinkedCount ?? 0) > 0 ? 'warn' : undefined}
          label={t(locale, 'mrp.kpiUnlinked')}
          value={<span className="tabular-nums">{data ? data.unlinkedCount : '—'}</span>}
        />
        <KpiCard
          icon={CalendarClock}
          tone={earliestShortfall ? 'warn' : undefined}
          label={t(locale, 'mrp.kpiEarliest')}
          value={<span className="tabular-nums">{earliestShortfall ? fmtDate(earliestShortfall, locale) : '—'}</span>}
        />
        {showCost && (
          <KpiCard
            icon={Wallet}
            label={t(locale, 'mrp.kpiCost')}
            value={<span className="tabular-nums">{fmtCost(data?.estimatedTotalShortfallCost ?? null, locale)}</span>}
          />
        )}
      </div>

      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-2" role="group" aria-label={t(locale, 'mrp.horizonLabel')}>
          {HORIZONS.map((h) => (
            <Button
              key={h}
              variant={horizon === h ? 'primary' : 'secondary'}
              onClick={() => onHorizon(h)}
              aria-pressed={horizon === h}
            >
              {t(locale, `mrp.horizon${h}`)}
            </Button>
          ))}
        </div>

        <label className="flex cursor-pointer items-center gap-2 text-sm">
          <input
            type="checkbox"
            checked={shortfallsOnly}
            onChange={(e) => onShortfallsOnly(e.target.checked)}
          />
          <span>{t(locale, 'mrp.shortfallsOnly')}</span>
        </label>
      </div>

      <div className="flex flex-wrap gap-2">
        {CATEGORIES.map((cat) => (
          <Button
            key={cat}
            variant={category === cat ? 'primary' : 'secondary'}
            onClick={() => onCategory(cat)}
            aria-pressed={category === cat}
          >
            {cat === 'all' ? t(locale, 'mrp.catAll') : t(locale, `mrp.cat.${cat}`)}
          </Button>
        ))}
      </div>

      {loading && <p className="muted text-sm">{t(locale, 'mrp.loading')}</p>}

      {!loading && filtered.length === 0 && (
        <EmptyState icon={AlertTriangle}>{t(locale, 'mrp.empty')}</EmptyState>
      )}

      {!loading && filtered.length > 0 && (
        <>
          <div className="hidden sm:block">
            <TableCard className="bench-table">
              <thead>
                <tr>
                  <th>{t(locale, 'mrp.colItem')}</th>
                  <th>{t(locale, 'mrp.colDemand')}</th>
                  <th>{t(locale, 'mrp.colAvailable')}</th>
                  <th>{t(locale, 'mrp.colShortfall')}</th>
                  <th>{t(locale, 'mrp.colDos')}</th>
                  <th>{t(locale, 'mrp.colNeedDate')}</th>
                  {showCost && <th>{t(locale, 'mrp.colCost')}</th>}
                  <th>{t(locale, 'mrp.colStatus')}</th>
                  <th>{t(locale, 'mrp.colSources')}</th>
                </tr>
              </thead>
              <tbody>
                {filtered.map((l, idx) => (
                  <tr key={`${l.category}-${l.itemId ?? l.itemName}-${idx}`}>
                    <td>
                      <div className="font-medium">{l.itemName}</div>
                      <div className="muted flex flex-wrap items-center gap-1.5 text-xs">
                        <span>{t(locale, `mrp.cat.${l.category}`)}</span>
                        {l.isPlaceholder && <Badge tone="warn">{t(locale, 'mrp.placeholderTag')}</Badge>}
                      </div>
                    </td>
                    <td className="tabular-nums">{fmtQty(l.projectedDemandQty, l.unit, locale)}</td>
                    <td className="tabular-nums">
                      <div>{fmtQty(l.availableStockQty, l.unit, locale)}</div>
                      {l.heldStockQty > 0 && (
                        <div className="muted text-xs">
                          {t(locale, 'mrp.heldHint', { qty: `${fmtNum(l.heldStockQty, locale)} ${l.unit}` })}
                        </div>
                      )}
                    </td>
                    <td className={`tabular-nums ${l.shortfallQty && l.shortfallQty > 0 ? 'inv-warn font-semibold' : ''}`}>
                      {fmtQty(l.shortfallQty, l.unit, locale)}
                    </td>
                    <td className="tabular-nums">{l.daysOfSupply === null ? '—' : l.daysOfSupply}</td>
                    <td className="tabular-nums">{l.earliestNeedDate ? fmtDate(l.earliestNeedDate, locale) : '—'}</td>
                    {showCost && <td className="tabular-nums">{fmtCost(l.estimatedShortfallCost, locale)}</td>}
                    <td><Badge tone={statusTone(l.status)}>{t(locale, `mrp.status.${l.status}`)}</Badge></td>
                    <td className="max-w-xs text-xs muted">{l.sources.length > 0 ? l.sources.join(', ') : '—'}</td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          </div>

          <div className="space-y-3 sm:hidden">
            {filtered.map((l, idx) => (
              <div key={`${l.category}-${l.itemId ?? l.itemName}-m-${idx}`} className="card space-y-2 p-3">
                <div className="flex items-start justify-between gap-2">
                  <div>
                    <div className="font-medium">{l.itemName}</div>
                    <div className="muted text-xs">{t(locale, `mrp.cat.${l.category}`)}</div>
                  </div>
                  <Badge tone={statusTone(l.status)}>{t(locale, `mrp.status.${l.status}`)}</Badge>
                </div>
                {l.isPlaceholder && <Badge tone="warn">{t(locale, 'mrp.placeholderTag')}</Badge>}
                <dl className="grid grid-cols-2 gap-x-3 gap-y-1 text-xs">
                  <div>
                    <dt className="muted">{t(locale, 'mrp.colDemand')}</dt>
                    <dd className="tabular-nums font-medium">{fmtQty(l.projectedDemandQty, l.unit, locale)}</dd>
                  </div>
                  <div>
                    <dt className="muted">{t(locale, 'mrp.colAvailable')}</dt>
                    <dd className="tabular-nums">{fmtQty(l.availableStockQty, l.unit, locale)}</dd>
                  </div>
                  <div>
                    <dt className="muted">{t(locale, 'mrp.colShortfall')}</dt>
                    <dd className={`tabular-nums ${l.shortfallQty && l.shortfallQty > 0 ? 'inv-warn font-semibold' : ''}`}>
                      {fmtQty(l.shortfallQty, l.unit, locale)}
                    </dd>
                  </div>
                  <div>
                    <dt className="muted">{t(locale, 'mrp.colDos')}</dt>
                    <dd className="tabular-nums">{l.daysOfSupply === null ? '—' : l.daysOfSupply}</dd>
                  </div>
                  <div>
                    <dt className="muted">{t(locale, 'mrp.colNeedDate')}</dt>
                    <dd className="tabular-nums">{l.earliestNeedDate ? fmtDate(l.earliestNeedDate, locale) : '—'}</dd>
                  </div>
                  {showCost && (
                    <div>
                      <dt className="muted">{t(locale, 'mrp.colCost')}</dt>
                      <dd className="tabular-nums">{fmtCost(l.estimatedShortfallCost, locale)}</dd>
                    </div>
                  )}
                </dl>
                {l.heldStockQty > 0 && (
                  <div className="muted text-xs">
                    {t(locale, 'mrp.heldHint', { qty: `${fmtNum(l.heldStockQty, locale)} ${l.unit}` })}
                  </div>
                )}
                {l.sources.length > 0 && (
                  <div className="muted text-xs">{l.sources.join(', ')}</div>
                )}
              </div>
            ))}
          </div>
        </>
      )}

      {!loading && data && (data.milestones?.length ?? 0) > 0 && (
        <section className="space-y-3 pt-2">
          <div>
            <h3 className="text-base font-semibold">{t(locale, 'mrp.milestonesTitle')}</h3>
            <p className="muted text-sm">{t(locale, 'mrp.milestonesSubtitle')}</p>
          </div>
          <div className="flex flex-wrap gap-2">
            {MILESTONE_DOMAINS.map((dom) => (
              <Button
                key={dom}
                variant={milestoneDomain === dom ? 'primary' : 'secondary'}
                onClick={() => setMilestoneDomain(dom)}
                aria-pressed={milestoneDomain === dom}
              >
                {t(locale, `milestone.domain.${dom}`)}
              </Button>
            ))}
          </div>
          <MilestoneList
            milestones={filteredMilestones}
            locale={locale}
            showSubject
            layout="table"
            emptyMessage={t(locale, 'mrp.milestonesEmpty')}
          />
        </section>
      )}
    </div>
  )
}

export default function MrpForecastPanel({
  farmId,
  canViewCost,
  locale,
  refreshKey = 0,
}: {
  farmId: string
  canViewCost: boolean
  locale: Locale
  refreshKey?: number
}) {
  const [horizon, setHorizon] = useState<Horizon>(90)
  const [category, setCategory] = useState<CategoryFilter>('all')
  const [shortfallsOnly, setShortfallsOnly] = useState(false)
  const [data, setData] = useState<MrpForecast | null>(null)
  const [loading, setLoading] = useState(false)
  const [err, setErr] = useState('')

  useEffect(() => {
    if (!farmId) return
    let active = true
    setLoading(true)
    setErr('')
    api.invMrpForecast(farmId, horizon)
      .then((res) => { if (active) setData(res) })
      .catch((e) => { if (active) setErr(e instanceof Error ? e.message : String(e)) })
      .finally(() => { if (active) setLoading(false) })
    return () => { active = false }
  }, [farmId, horizon, refreshKey])

  return (
    <MrpForecastView
      data={data}
      horizon={horizon}
      category={category}
      shortfallsOnly={shortfallsOnly}
      loading={loading}
      err={err}
      canViewCost={canViewCost}
      locale={locale}
      onHorizon={setHorizon}
      onCategory={setCategory}
      onShortfallsOnly={setShortfallsOnly}
    />
  )
}
