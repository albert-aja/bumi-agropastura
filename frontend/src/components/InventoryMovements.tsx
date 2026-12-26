import { useEffect, useRef, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { downloadCsv } from '../lib/csv'
import { MOVEMENT_TYPES, movementCsvRows, type MovementQuery } from '../lib/inventory'
import { fmtDate, fmtNum } from '../lib/locale'
import { fetchAll, mergePage, PAGE_LIMIT } from '../lib/paging'
import type { InvMovement } from '../types/api'
import { Button, EmptyState, Notice, TableCard } from './ui'

const message = (e: unknown) => (e instanceof Error ? e.message : String(e))

export function MovementTable({ rows, locale }: { rows: InvMovement[]; locale: Locale }) {
  if (rows.length === 0) return <EmptyState>{t(locale, 'inv.noMovements')}</EmptyState>
  return (
    <TableCard>
      <thead>
        <tr>{['date', 'item', 'type', 'quantity', 'unitCostIdr', 'totalCostIdr', 'warehouse', 'bin', 'lot', 'reason'].map((key) => <th key={key}>{t(locale, `inv.${key}`)}</th>)}</tr>
      </thead>
      <tbody>
        {rows.map((row) => (
          <tr key={row.id}>
            <td>{fmtDate(row.createdAt, locale)}</td>
            <td>{row.itemCode} · {row.itemName}</td>
            <td>{t(locale, `inv.movementType.${row.movementType}`)}</td>
            <td>{fmtNum(row.quantity, locale)} {row.uomCode}</td>
            <td>{row.unitCostIdr === null ? '—' : fmtNum(row.unitCostIdr, locale)}</td>
            <td>{row.totalCostIdr === null ? '—' : fmtNum(row.totalCostIdr, locale)}</td>
            <td>{row.warehouseName}</td>
            <td>{row.binCode}</td>
            <td>{row.lotCode}</td>
            <td>{row.reason ?? '—'}</td>
          </tr>
        ))}
      </tbody>
    </TableCard>
  )
}

export default function InventoryMovements({ farmId, query, category, refreshKey, locale }: {
  farmId: string
  query: string
  category: string
  refreshKey: number
  locale: Locale
}) {
  const [debouncedQuery, setDebouncedQuery] = useState(query)
  const [type, setType] = useState('')
  const [fromDate, setFromDate] = useState('')
  const [toDate, setToDate] = useState('')
  const [rows, setRows] = useState<InvMovement[]>([])
  const [offset, setOffset] = useState(0)
  const [hasMore, setHasMore] = useState(false)
  const [loadingMore, setLoadingMore] = useState(false)
  const [exporting, setExporting] = useState(false)
  const [cutCount, setCutCount] = useState<number | null>(null)
  const [err, setErr] = useState('')
  const reqRef = useRef(0)

  useEffect(() => {
    const timer = window.setTimeout(() => setDebouncedQuery(query), 300)
    return () => window.clearTimeout(timer)
  }, [query])

  const filter: MovementQuery = {
    ...(debouncedQuery.trim() ? { q: debouncedQuery.trim() } : {}),
    ...(category ? { category } : {}),
    ...(type ? { type } : {}),
    ...(fromDate ? { from: fromDate } : {}),
    ...(toDate ? { to: toDate } : {}),
  }

  useEffect(() => {
    if (!farmId) return
    let current = true
    reqRef.current += 1
    setErr('')
    setCutCount(null)
    api.invMovements(farmId, filter, 0, PAGE_LIMIT)
      .then((batch) => {
        if (!current) return
        setRows(batch)
        setOffset(batch.length)
        setHasMore(batch.length === PAGE_LIMIT)
      })
      .catch((e) => { if (current) setErr(message(e)) })
    return () => { current = false }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [farmId, debouncedQuery, category, type, fromDate, toDate, refreshKey])

  const loadMore = async () => {
    const seq = reqRef.current
    setLoadingMore(true)
    setErr('')
    try {
      const batch = await api.invMovements(farmId, filter, offset, PAGE_LIMIT)
      if (reqRef.current !== seq) return
      setRows((cur) => mergePage(cur, batch))
      setOffset((cur) => cur + batch.length)
      setHasMore(batch.length === PAGE_LIMIT)
    } catch (e) {
      if (reqRef.current === seq) setErr(message(e))
    } finally {
      if (reqRef.current === seq) setLoadingMore(false)
    }
  }

  const exportCsv = async () => {
    setExporting(true)
    setErr('')
    setCutCount(null)
    try {
      const { rows: all, complete } = await fetchAll((off) => api.invMovements(farmId, filter, off, PAGE_LIMIT), PAGE_LIMIT)
      if (!complete) setCutCount(all.length)
      downloadCsv('inventory-movements.csv', movementCsvRows(all, locale))
    } catch (e) {
      setErr(message(e))
    } finally {
      setExporting(false)
    }
  }

  return (
    <div>
      {err && <Notice tone="error">{err}</Notice>}
      {cutCount !== null && <Notice tone="warn">{t(locale, 'inv.exportCut', { count: cutCount })}</Notice>}
      <div className="filter-row mb-3">
        <label>{t(locale, 'inv.type')}
          <select value={type} onChange={(e) => setType(e.target.value)}>
            <option value="">{t(locale, 'ui.all')}</option>
            {MOVEMENT_TYPES.map((mt) => <option key={mt} value={mt}>{t(locale, `inv.movementType.${mt}`)}</option>)}
          </select>
        </label>
        <label>{t(locale, 'alerts.fromDate')}<input type="date" value={fromDate} onChange={(e) => setFromDate(e.target.value)} /></label>
        <label>{t(locale, 'alerts.toDate')}<input type="date" value={toDate} onChange={(e) => setToDate(e.target.value)} /></label>
        <Button disabled={exporting} onClick={() => void exportCsv()}>{t(locale, 'inv.exportCsv')}</Button>
      </div>
      <MovementTable rows={rows} locale={locale} />
      {hasMore && (
        <div className="mt-3">
          <Button disabled={loadingMore} onClick={() => void loadMore()}>{t(locale, 'ui.loadMore')}</Button>
        </div>
      )}
    </div>
  )
}
