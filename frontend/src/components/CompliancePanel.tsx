import { useCallback, useEffect, useMemo, useState } from 'react'
import { createLatest } from '../lib/loads'
import { Download, RefreshCw, ShieldAlert, ShieldCheck } from 'lucide-react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { downloadCsv, type CsvRow } from '../lib/csv'
import { fmtDate } from '../lib/locale'
import type { ComplianceConflictItem, Farm } from '../types/api'
import { Badge, Button, Card, EmptyState, KpiCard, Notice, PageHeader, TableCard } from './ui'

export const COMPLIANCE_TYPES = [
  '',
  'PHI_CONFLICT_ON_HARVEST',
  'RETROACTIVE_PHI_CONFLICT',
  'WITHDRAWAL_HOLD_ACTIVE',
  'RETRO_WITHDRAWAL_HOLD',
  'PHI_HOLD',
  'RETRO_PHI_HOLD',
  'QUARANTINE_HOLD',
  'QA_HOLD',
  'MANUAL_HOLD',
] as const

export const COMPLIANCE_STATUSES = ['', 'active', 'resolved'] as const

const msgOf = (e: unknown) => (e instanceof Error ? e.message : String(e))

function conflictTone(item: ComplianceConflictItem): 'warn' | 'err' | 'ok' | 'info' {
  if (item.status === 'resolved') return 'ok'
  if (item.conflictType === 'RETROACTIVE_PHI_CONFLICT' || item.conflictType === 'PHI_CONFLICT_ON_HARVEST') return 'err'
  if (item.conflictType === 'WITHDRAWAL_HOLD_ACTIVE' || item.conflictType === 'RETRO_WITHDRAWAL_HOLD') return 'warn'
  return 'info'
}

export function complianceTypeLabel(locale: Locale, code: string): string {
  const key = `compliance.type.${code}`
  const label = t(locale, key)
  return label === key ? code : label
}

export function complianceRowsToCsv(items: ComplianceConflictItem[]): CsvRow[] {
  return items.map((item) => ({
    conflict_type: item.conflictType,
    domain: item.domain,
    status: item.status,
    target_type: item.targetType,
    target_code: item.targetCode,
    reason_code: item.reasonCode,
    reason_detail: item.reasonDetail ?? '',
    detected_on: item.detectedOn ?? '',
    hold_until_date: item.holdUntilDate ?? '',
    resolved_at: item.resolvedAt ?? '',
    linked_trace_lot_code: item.linkedTraceLotCode ?? '',
    linked_inv_lot_code: item.linkedInvLotCode ?? '',
    source_table: item.sourceTable,
    recorded_at: item.recordedAt,
  }))
}

/** Pure presentational view exported for SSR/Vitest tests. */
export function ComplianceView({
  locale,
  items,
  total,
  typeFilter,
  statusFilter,
  fromDate,
  toDate,
  loading,
  error,
  onTypeFilter,
  onStatusFilter,
  onFromDate,
  onToDate,
  onRefresh,
  onExportCsv,
}: {
  locale: Locale
  items: ComplianceConflictItem[]
  total: number
  typeFilter: string
  statusFilter: string
  fromDate: string
  toDate: string
  loading: boolean
  error?: string
  onTypeFilter: (v: string) => void
  onStatusFilter: (v: string) => void
  onFromDate: (v: string) => void
  onToDate: (v: string) => void
  onRefresh: () => void
  onExportCsv: () => void
}) {
  const activeCount = items.filter((i) => i.status === 'active').length
  const resolvedCount = items.filter((i) => i.status === 'resolved').length

  return (
    <section className="page space-y-4">
      <PageHeader
        title={t(locale, 'compliance.title')}
        description={t(locale, 'compliance.subtitle')}
        actions={
          <div className="flex flex-wrap gap-2">
            <Button type="button" variant="secondary" onClick={onRefresh} disabled={loading}>
              <RefreshCw size={15} className="mr-1.5" aria-hidden="true" />
              {t(locale, 'compliance.refresh')}
            </Button>
            <Button type="button" onClick={onExportCsv} disabled={items.length === 0}>
              <Download size={15} className="mr-1.5" aria-hidden="true" />
              {t(locale, 'compliance.exportCsv')}
            </Button>
          </div>
        }
      />

      <Notice tone="warn">{t(locale, 'compliance.advisoryNotice')}</Notice>
      {error && <Notice tone="error">{t(locale, 'compliance.error', { msg: error })}</Notice>}

      <div className="kpi-grid">
        <KpiCard icon={ShieldAlert} tone={activeCount > 0 ? 'warn' : 'ok'} label={t(locale, 'compliance.kpi.active')} value={activeCount} />
        <KpiCard icon={ShieldCheck} tone="ok" label={t(locale, 'compliance.kpi.resolved')} value={resolvedCount} />
      </div>

      <Card>
        <div className="grid gap-3 md:grid-cols-4">
          <label className="block space-y-1">
            <span className="text-xs font-medium">{t(locale, 'compliance.filter.type')}</span>
            <select value={typeFilter} onChange={(e) => onTypeFilter(e.target.value)}>
              {COMPLIANCE_TYPES.map((code) => (
                <option key={code || 'all'} value={code}>
                  {code ? complianceTypeLabel(locale, code) : t(locale, 'compliance.filter.all')}
                </option>
              ))}
            </select>
          </label>
          <label className="block space-y-1">
            <span className="text-xs font-medium">{t(locale, 'compliance.filter.status')}</span>
            <select value={statusFilter} onChange={(e) => onStatusFilter(e.target.value)}>
              {COMPLIANCE_STATUSES.map((st) => (
                <option key={st || 'all'} value={st}>
                  {st ? t(locale, `compliance.status.${st}`) : t(locale, 'compliance.filter.all')}
                </option>
              ))}
            </select>
          </label>
          <label className="block space-y-1">
            <span className="text-xs font-medium">{t(locale, 'compliance.filter.from')}</span>
            <input type="date" value={fromDate} onChange={(e) => onFromDate(e.target.value)} />
          </label>
          <label className="block space-y-1">
            <span className="text-xs font-medium">{t(locale, 'compliance.filter.to')}</span>
            <input type="date" value={toDate} onChange={(e) => onToDate(e.target.value)} />
          </label>
        </div>
        <p className="muted mt-2 mb-0 text-xs tabular-nums">
          {t(locale, 'compliance.showingCount', { shown: items.length, total })}
        </p>
      </Card>

      {items.length === 0 ? (
        <EmptyState>{t(locale, 'compliance.empty')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'compliance.col.type')}</th>
              <th>{t(locale, 'compliance.col.target')}</th>
              <th>{t(locale, 'compliance.col.reason')}</th>
              <th>{t(locale, 'compliance.col.holdUntil')}</th>
              <th>{t(locale, 'compliance.col.linkedLots')}</th>
              <th>{t(locale, 'compliance.col.status')}</th>
            </tr>
          </thead>
          <tbody>
            {items.map((item) => (
              <tr key={`${item.sourceTable}-${item.id}`}>
                <td>
                  <Badge tone={conflictTone(item)}>{complianceTypeLabel(locale, item.conflictType)}</Badge>
                </td>
                <td className="tabular-nums">
                  <div className="font-medium">{item.targetCode || '—'}</div>
                  <div className="muted text-xs">{item.targetType}</div>
                </td>
                <td>
                  <div className="font-mono text-xs">{item.reasonCode}</div>
                  <div className="muted text-xs">{item.reasonDetail || '—'}</div>
                </td>
                <td className="tabular-nums whitespace-nowrap">
                  {item.holdUntilDate ? fmtDate(item.holdUntilDate, locale) : '—'}
                </td>
                <td className="tabular-nums text-xs">
                  <div>{t(locale, 'compliance.lot.trace')}: {item.linkedTraceLotCode || '—'}</div>
                  <div>{t(locale, 'compliance.lot.inv')}: {item.linkedInvLotCode || '—'}</div>
                </td>
                <td>
                  <Badge tone={item.status === 'active' ? 'warn' : 'ok'}>
                    {t(locale, `compliance.status.${item.status}`)}
                  </Badge>
                </td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}
    </section>
  )
}

export default function CompliancePanel({ farm, locale }: { farm: Farm; locale: Locale }) {
  const latestLoad = useMemo(() => createLatest(), [])
  const [items, setItems] = useState<ComplianceConflictItem[]>([])
  const [total, setTotal] = useState(0)
  const [typeFilter, setTypeFilter] = useState('')
  const [statusFilter, setStatusFilter] = useState('')
  const [fromDate, setFromDate] = useState('')
  const [toDate, setToDate] = useState('')
  const [loading, setLoading] = useState(false)
  const [exporting, setExporting] = useState(false)
  const [error, setError] = useState('')

  const load = useCallback(async () => {
    const isLatest = latestLoad.next()
    setLoading(true)
    try {
      const res = await api.complianceConflicts(farm.id, {
        type: typeFilter || undefined,
        status: statusFilter || undefined,
        from: fromDate || undefined,
        to: toDate || undefined,
        limit: 200,
        offset: 0,
      })
      if (!isLatest()) return
      setItems(res.items)
      setTotal(res.total)
      setError('')
    } catch (e) {
      if (!isLatest()) return
      setError(msgOf(e))
    } finally {
      if (isLatest()) setLoading(false)
    }
  }, [farm.id, typeFilter, statusFilter, fromDate, toDate, latestLoad])

  useEffect(() => {
    void load()
  }, [load])

  const exportCsv = async () => {
    if (exporting || total === 0) return
    setExporting(true)
    try {
      const pageSize = 200
      const all: ComplianceConflictItem[] = []
      const seen = new Set<string>()
      for (let offset = 0; ; offset += pageSize) {
        const res = await api.complianceConflicts(farm.id, {
          type: typeFilter || undefined,
          status: statusFilter || undefined,
          from: fromDate || undefined,
          to: toDate || undefined,
          limit: pageSize,
          offset,
        })
        const before = seen.size
        for (const item of res.items) {
          if (!seen.has(item.id)) {
            seen.add(item.id)
            all.push(item)
          }
        }
        if (all.length >= res.total || res.items.length < pageSize || seen.size === before) break
      }
      if (all.length > 0) {
        downloadCsv(`compliance-conflicts-${farm.code}.csv`, complianceRowsToCsv(all))
      }
    } catch (e) {
      setError(msgOf(e))
    } finally {
      setExporting(false)
    }
  }

  return (
    <ComplianceView
      locale={locale}
      items={items}
      total={total}
      typeFilter={typeFilter}
      statusFilter={statusFilter}
      fromDate={fromDate}
      toDate={toDate}
      loading={loading}
      error={error}
      onTypeFilter={setTypeFilter}
      onStatusFilter={setStatusFilter}
      onFromDate={setFromDate}
      onToDate={setToDate}
      onRefresh={() => void load()}
      onExportCsv={() => void exportCsv()}
    />
  )
}
