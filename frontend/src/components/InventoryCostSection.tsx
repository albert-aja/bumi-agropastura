import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { downloadCsv } from '../lib/csv'
import { fmtNum } from '../lib/locale'
import type { InvCostSummary } from '../types/api'
import { AlertTriangle, Coins, PackageCheck, TrendingDown } from 'lucide-react'
import { Badge, Button, EmptyState, KpiCard, Notice, SectionHeader, TableCard } from './ui'
import { farmTodayIso } from '../lib/farmDate'

const message = (e: unknown) => (e instanceof Error ? e.message : String(e))
const defaultRange = (timeZone?: string) => {
  const to = farmTodayIso(timeZone)
  const from = `${to.slice(0, 7)}-01`
  return { from, to }
}

export function InventoryCostView({ summary, locale, onExport }: {
  summary: InvCostSummary
  locale: Locale
  onExport?: () => void
}) {
  const money = (v: number | null) => (v === null ? '—' : `${fmtNum(v, locale)} ${summary.currency}`)
  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="muted text-sm">{t(locale, 'inv.cost.help')}</p>
        {onExport && (
          <Button disabled={summary.items.length === 0 && summary.issuedByConsumer.length === 0} onClick={onExport}>
            {t(locale, 'inv.exportCsv')}
          </Button>
        )}
      </div>

      {(summary.stockIncomplete || summary.issuedIncomplete) && (
        <Notice tone="warn">
          {t(locale, 'inv.cost.incompleteWarn', {
            lots: summary.unpricedLotCount,
            issues: summary.unpricedIssueCount,
          })}
        </Notice>
      )}

      <div className="kpi-grid">
        <KpiCard icon={Coins} label={t(locale, 'inv.cost.knownStockValue')} value={money(summary.knownStockValueIdr)} />
        <KpiCard icon={AlertTriangle} tone="warn" label={t(locale, 'inv.cost.unpricedLots')} value={summary.unpricedLotCount} />
        <KpiCard icon={TrendingDown} label={t(locale, 'inv.cost.knownIssuedCost')} value={money(summary.knownIssuedCostIdr)} />
        <KpiCard icon={PackageCheck} tone={summary.unpricedIssueCount > 0 ? 'warn' : 'ok'} label={t(locale, 'inv.cost.unpricedIssues')} value={summary.unpricedIssueCount} />
      </div>

      <SectionHeader title={t(locale, 'inv.cost.valuationTitle')} />
      {summary.items.length === 0 ? <EmptyState>{t(locale, 'inv.cost.noItems')}</EmptyState> : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'inv.item')}</th>
              <th>{t(locale, 'inv.onHand')}</th>
              <th>{t(locale, 'inv.cost.avgUnit')}</th>
              <th>{t(locale, 'inv.cost.knownValue')}</th>
              <th>{t(locale, 'inv.cost.totalValue')}</th>
            </tr>
          </thead>
          <tbody>
            {summary.items.map((row) => (
              <tr key={row.itemId}>
                <td>{row.code} · {row.name}</td>
                <td>{fmtNum(row.onHand, locale)} {row.uomCode}</td>
                <td>{money(row.avgUnitCostIdr)}</td>
                <td>{money(row.knownValueIdr)}</td>
                <td>
                  {row.incomplete
                    ? <Badge tone="warn">{t(locale, 'inv.cost.incomplete')}</Badge>
                    : money(row.totalValueIdr)}
                </td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}

      <SectionHeader title={t(locale, 'inv.cost.issuedTitle')} />
      {summary.issuedByConsumer.length === 0 ? <EmptyState>{t(locale, 'inv.cost.noIssued')}</EmptyState> : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'inv.cost.consumerType')}</th>
              <th>{t(locale, 'inv.cost.consumerId')}</th>
              <th>{t(locale, 'inv.cost.issueCount')}</th>
              <th>{t(locale, 'inv.cost.knownValue')}</th>
              <th>{t(locale, 'inv.cost.totalValue')}</th>
            </tr>
          </thead>
          <tbody>
            {summary.issuedByConsumer.map((row, idx) => (
              <tr key={`${row.referenceType ?? 'none'}-${row.referenceId ?? idx}`}>
                <td>{row.referenceType ? t(locale, `inv.consumer.${row.referenceType}`) : '—'}</td>
                <td>{row.referenceId ?? '—'}</td>
                <td>{row.issueCount}</td>
                <td>{money(row.knownCostIdr)}</td>
                <td>
                  {row.incomplete
                    ? <Badge tone="warn">{t(locale, 'inv.cost.incomplete')}</Badge>
                    : money(row.totalCostIdr)}
                </td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}
    </div>
  )
}

export default function InventoryCostSection({ farmId, refreshKey, locale, timeZone }: {
  farmId: string
  refreshKey: number
  locale: Locale
  timeZone?: string
}) {
  const init = defaultRange(timeZone)
  const [from, setFrom] = useState(init.from)
  const [to, setTo] = useState(init.to)
  const [summary, setSummary] = useState<InvCostSummary | null>(null)
  const [err, setErr] = useState('')

  useEffect(() => {
    if (!farmId || !from || !to) return
    let current = true
    setErr('')
    api.invCostSummary(farmId, from, to)
      .then((res) => { if (current) setSummary(res) })
      .catch((e) => { if (current) setErr(message(e)) })
    return () => { current = false }
  }, [farmId, from, to, refreshKey])

  const exportCsv = () => {
    if (!summary) return
    downloadCsv(`inventory-cost-${from}-${to}.csv`, summary.items.map((r) => ({
      itemCode: r.code,
      itemName: r.name,
      category: r.category,
      onHand: r.onHand,
      pricedOnHand: r.pricedOnHand,
      unpricedOnHand: r.unpricedOnHand,
      avgUnitCostIdr: r.avgUnitCostIdr,
      knownValueIdr: r.knownValueIdr,
      totalValueIdr: r.totalValueIdr,
      incomplete: r.incomplete ? 'yes' : 'no',
    })))
  }

  return (
    <div className="space-y-3">
      <div className="filter-row">
        <label>{t(locale, 'alerts.fromDate')}<input type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></label>
        <label>{t(locale, 'alerts.toDate')}<input type="date" value={to} onChange={(e) => setTo(e.target.value)} /></label>
      </div>
      {err && <Notice tone="error">{err}</Notice>}
      {summary && <InventoryCostView summary={summary} locale={locale} onExport={exportCsv} />}
    </div>
  )
}
