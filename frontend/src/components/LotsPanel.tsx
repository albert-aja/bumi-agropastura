import { useCallback, useEffect, useMemo, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { createLatest } from '../lib/loads'
import { fetchAll } from '../lib/paging'
import { atLeast } from '../lib/roles'
import { makeIdempotencyKey } from '../lib/wizard'
import type { Farm, LotBackfillResult, LotDetail, ProductionLot } from '../types/api'
import { Button, Card, EmptyState, Notice, TableCard, useConfirm } from './ui'
import ColdSpoilageCard from './ColdSpoilageCard'

const STATUSES = ['', 'active', 'quarantined', 'consumed', 'dispatched', 'voided'] as const
const KINDS = ['', 'crop_harvest', 'livestock_output', 'aquaculture_output', 'bulk_processed', 'input_batch', 'internal_transfer'] as const

function sourceLabel(lot: ProductionLot): string {
  const parts: string[] = []
  if (lot.sourceBlockCode) parts.push(lot.sourceBlockCode)
  if (lot.sourceZoneCode) parts.push(lot.sourceZoneCode)
  if (lot.sourceGroupCode) parts.push(lot.sourceGroupCode)
  return parts.length > 0 ? parts.join(' / ') : '—'
}

function statusBadgeClass(status: string): string {
  if (status === 'quarantined') return 'rounded px-2 py-0.5 text-xs font-medium border border-amber-600/40 bg-amber-500/10 text-amber-800 dark:text-amber-200'
  if (status === 'voided') return 'rounded px-2 py-0.5 text-xs font-medium border border-red-600/30 bg-red-500/10 text-red-700 dark:text-red-300 line-through'
  if (status === 'active') return 'rounded px-2 py-0.5 text-xs font-medium border border-emerald-600/30 bg-emerald-500/10 text-emerald-800 dark:text-emerald-200'
  return 'rounded px-2 py-0.5 text-xs font-medium border'
}

/** Pure presentational view exported for SSR tests. */
export function LotsView({
  locale,
  canManage,
  lots,
  detail,
  statusFilter,
  kindFilter,
  fromDate,
  toDate,
  error,
  backfillResult,
  releaseReason,
  busy,
  onStatusFilter,
  onKindFilter,
  onFromDate,
  onToDate,
  onSelectLot,
  onReleaseReason,
  onRelease,
  onBackfill,
}: {
  locale: Locale
  canManage: boolean
  lots: ProductionLot[]
  detail: LotDetail | null
  statusFilter: string
  kindFilter: string
  fromDate: string
  toDate: string
  error: string
  backfillResult: LotBackfillResult | null
  releaseReason: string
  busy: boolean
  onStatusFilter: (v: string) => void
  onKindFilter: (v: string) => void
  onFromDate: (v: string) => void
  onToDate: (v: string) => void
  onSelectLot: (id: string) => void
  onReleaseReason: (v: string) => void
  onRelease: (e: FormEvent) => void
  onBackfill: (from: string, to: string) => void
}) {
  const [bfFrom, setBfFrom] = useState(fromDate || '')
  const [bfTo, setBfTo] = useState(toDate || '')

  return (
    <section className="page space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <h2 className="m-0">{t(locale, 'lots.heading')}</h2>
          <p className="muted m-0 text-sm">{t(locale, 'lots.help')}</p>
        </div>
      </div>

      {error && <Notice tone="error">{error}</Notice>}

      <Card className="space-y-3">
        <div className="grid gap-3 md:grid-cols-4">
          <label className="block space-y-1">
            <span>{t(locale, 'lots.filter.status')}</span>
            <select value={statusFilter} onChange={(e) => onStatusFilter(e.target.value)}>
              {STATUSES.map((s) => (
                <option key={s || 'all'} value={s}>
                  {s ? t(locale, `lots.status.${s}`) : t(locale, 'lots.filter.all')}
                </option>
              ))}
            </select>
          </label>
          <label className="block space-y-1">
            <span>{t(locale, 'lots.filter.kind')}</span>
            <select value={kindFilter} onChange={(e) => onKindFilter(e.target.value)}>
              {KINDS.map((k) => (
                <option key={k || 'all'} value={k}>
                  {k ? t(locale, `lots.kind.${k}`) : t(locale, 'lots.filter.all')}
                </option>
              ))}
            </select>
          </label>
          <label className="block space-y-1">
            <span>{t(locale, 'lots.filter.from')}</span>
            <input type="date" value={fromDate} onChange={(e) => onFromDate(e.target.value)} />
          </label>
          <label className="block space-y-1">
            <span>{t(locale, 'lots.filter.to')}</span>
            <input type="date" value={toDate} onChange={(e) => onToDate(e.target.value)} />
          </label>
        </div>
      </Card>

      {canManage && (
        <Card className="space-y-3">
          <div className="flex flex-wrap items-end gap-3">
            <div>
              <strong className="block text-sm">{t(locale, 'lots.backfill.title')}</strong>
              <span className="muted text-xs">{t(locale, 'lots.backfill.help')}</span>
            </div>
            <label className="block space-y-1">
              <span className="text-xs">{t(locale, 'lots.filter.from')}</span>
              <input type="date" value={bfFrom} onChange={(e) => setBfFrom(e.target.value)} />
            </label>
            <label className="block space-y-1">
              <span className="text-xs">{t(locale, 'lots.filter.to')}</span>
              <input type="date" value={bfTo} onChange={(e) => setBfTo(e.target.value)} />
            </label>
            <Button
              type="button"
              variant="secondary"
              disabled={busy || !bfFrom || !bfTo}
              onClick={() => onBackfill(bfFrom, bfTo)}
            >
              {t(locale, 'lots.backfill.run')}
            </Button>
          </div>
          {backfillResult && (
            <p className="muted m-0 text-sm">
              {t(locale, 'lots.backfill.done', {
                created: backfillResult.created,
                skipped: backfillResult.skipped,
                quarantined: backfillResult.quarantined,
              })}
            </p>
          )}
        </Card>
      )}

      {lots.length === 0 ? (
        <EmptyState>{t(locale, 'lots.empty')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'lots.col.code')}</th>
              <th>{t(locale, 'lots.col.date')}</th>
              <th>{t(locale, 'lots.col.product')}</th>
              <th>{t(locale, 'lots.col.source')}</th>
              <th>{t(locale, 'lots.col.qty')}</th>
              <th>{t(locale, 'lots.col.weightKg')}</th>
              <th>{t(locale, 'lots.col.grade')}</th>
              <th>{t(locale, 'lots.col.rejected')}</th>
              <th>{t(locale, 'lots.col.status')}</th>
            </tr>
          </thead>
          <tbody>
            {lots.map((lot) => (
              <tr
                key={lot.id}
                className={detail?.lot.id === lot.id ? 'cursor-pointer font-medium' : 'cursor-pointer'}
                onClick={() => onSelectLot(lot.id)}
              >
                <td>
                  <button
                    type="button"
                    className="underline bg-transparent border-0 p-0 text-left cursor-pointer"
                    onClick={(e) => { e.stopPropagation(); onSelectLot(lot.id) }}
                  >
                    {lot.lotCode}
                  </button>
                </td>
                <td>{lot.harvestedOn ?? '—'}</td>
                <td>{lot.productCode ?? lot.originDomain}</td>
                <td>{sourceLabel(lot)}</td>
                <td>{lot.quantity} {lot.uomCode}</td>
                <td>{lot.weightKg === null ? '—' : `${lot.weightKg} kg`}</td>
                <td>{lot.grade ?? '—'}</td>
                <td>{lot.rejectedQuantity}</td>
                <td>
                  <span className={statusBadgeClass(lot.status)}>
                    {t(locale, `lots.status.${lot.status}`)}
                  </span>
                </td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}

      {detail && (
        <Card className="space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <h3 className="m-0">{detail.lot.lotCode}</h3>
              <span className="muted text-xs">
                {detail.lot.originDomain} · {detail.lot.harvestedOn ?? '—'} · {sourceLabel(detail.lot)}
              </span>
            </div>
            <span className={statusBadgeClass(detail.lot.status)}>
              {t(locale, `lots.status.${detail.lot.status}`)}
            </span>
          </div>

          <div className="grid gap-2 text-sm md:grid-cols-4">
            <div><span className="muted">{t(locale, 'lots.col.qty')}:</span> <strong>{detail.lot.quantity} {detail.lot.uomCode}</strong></div>
            <div><span className="muted">{t(locale, 'lots.col.weightKg')}:</span> <strong>{detail.lot.weightKg === null ? '—' : `${detail.lot.weightKg} kg`}</strong></div>
            <div><span className="muted">{t(locale, 'lots.col.grade')}:</span> <strong>{detail.lot.grade ?? '—'}</strong></div>
            <div><span className="muted">{t(locale, 'lots.col.rejected')}:</span> <strong>{detail.lot.rejectedQuantity}</strong></div>
          </div>

          {detail.lot.quarantineReason && (
            <Notice tone="warn">
              {t(locale, 'lots.quarantineReason', {
                reason:
                  detail.lot.quarantineReason === 'RETRO_PHI_HOLD' || detail.lot.quarantineReason === 'PHI_HOLD'
                    ? `${t(locale, `lots.reason.${detail.lot.quarantineReason}`)} (${detail.lot.quarantineReason})`
                    : detail.lot.quarantineReason,
              })}
            </Notice>
          )}
          {detail.lot.quarantineReleaseReason && (
            <p className="muted m-0 text-sm">
              {t(locale, 'lots.releasedNote', {
                reason: detail.lot.quarantineReleaseReason,
                at: detail.lot.quarantineReleasedAt ?? '',
              })}
            </p>
          )}

          {canManage && detail.lot.status === 'quarantined' && (
            <form className="flex flex-wrap items-end gap-2 border-t pt-3" onSubmit={onRelease}>
              <label className="flex-1 min-w-[220px] space-y-1">
                <span className="text-sm">{t(locale, 'lots.release.label')}</span>
                <input
                  value={releaseReason}
                  maxLength={500}
                  onChange={(e) => onReleaseReason(e.target.value)}
                />
              </label>
              <Button type="submit" variant="primary" disabled={busy || !releaseReason.trim()}>
                {t(locale, 'lots.release.button')}
              </Button>
            </form>
          )}

          <div className="grid gap-4 md:grid-cols-2 border-t pt-3">
            <div className="space-y-1">
              <strong className="text-sm">{t(locale, 'lots.trace.upstream')}</strong>
              {detail.upstream.length === 0 ? (
                <p className="muted m-0 text-sm">{t(locale, 'lots.trace.none')}</p>
              ) : (
                <ul className="m-0 list-none space-y-1 p-0 text-sm">
                  {detail.upstream.map((edge) => (
                    <li key={edge.id}>
                      {edge.parentLotId && edge.parentLotCode ? (
                        <button
                          type="button"
                          className="underline bg-transparent border-0 p-0 cursor-pointer"
                          onClick={() => onSelectLot(edge.parentLotId!)}
                        >
                          {edge.parentLotCode}
                        </button>
                      ) : '—'}
                      <span className="muted"> ({edge.relationType})</span>
                    </li>
                  ))}
                </ul>
              )}
            </div>

            <div className="space-y-1">
              <strong className="text-sm">{t(locale, 'lots.trace.downstream')}</strong>
              {detail.downstream.length === 0 ? (
                <p className="muted m-0 text-sm">{t(locale, 'lots.trace.none')}</p>
              ) : (
                <ul className="m-0 list-none space-y-1 p-0 text-sm">
                  {detail.downstream.map((edge) => (
                    <li key={edge.id}>
                      <button
                        type="button"
                        className="underline bg-transparent border-0 p-0 cursor-pointer"
                        onClick={() => onSelectLot(edge.childLotId)}
                      >
                        {edge.childLotCode}
                      </button>
                      <span className="muted"> ({edge.relationType})</span>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          </div>
        </Card>
      )}
    </section>
  )
}

export default function LotsPanel({ farm, locale }: { farm: Farm; locale: Locale }) {
  const [ask, dialog] = useConfirm(locale)
  const latestLots = useMemo(() => createLatest(), [])
  const [lots, setLots] = useState<ProductionLot[]>([])
  const [lotsTruncated, setLotsTruncated] = useState(false)
  const [detail, setDetail] = useState<LotDetail | null>(null)
  const [statusFilter, setStatusFilter] = useState('')
  const [kindFilter, setKindFilter] = useState('')
  const [fromDate, setFromDate] = useState('')
  const [toDate, setToDate] = useState('')
  const [error, setError] = useState('')
  const [backfillResult, setBackfillResult] = useState<LotBackfillResult | null>(null)
  const [releaseReason, setReleaseReason] = useState('')
  const [busy, setBusy] = useState(false)

  const loadLots = useCallback(async () => {
    const isLatest = latestLots.next()
    try {
      const { rows, complete } = await fetchAll((offset) => api.lots(farm.id, {
        status: statusFilter || undefined,
        lotKind: kindFilter || undefined,
        from: fromDate || undefined,
        to: toDate || undefined,
        limit: 200,
        offset,
      }), 200)
      if (!isLatest()) return
      setLots(rows)
      setLotsTruncated(!complete)
      setError('')
    } catch (e) {
      if (!isLatest()) return
      setError(e instanceof Error ? e.message : String(e))
    }
  }, [farm.id, statusFilter, kindFilter, fromDate, toDate, latestLots])

  useEffect(() => { void loadLots() }, [loadLots])

  const selectLot = async (lotId: string) => {
    try {
      setDetail(await api.lotDetail(farm.id, lotId))
      setReleaseReason('')
      setError('')
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    }
  }

  const handleRelease = async (e: FormEvent) => {
    e.preventDefault()
    if (!detail || !releaseReason.trim() || busy) return
    if (!(await ask(t(locale, 'ui.confirmReleaseHold', { name: detail.lot.lotCode })))) return
    setBusy(true)
    try {
      await api.releaseLot(farm.id, detail.lot.id, releaseReason.trim(), makeIdempotencyKey())
      setReleaseReason('')
      await loadLots()
      await selectLot(detail.lot.id)
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err))
    } finally {
      setBusy(false)
    }
  }

  const handleBackfill = async (from: string, to: string) => {
    if (busy) return
    setBusy(true)
    try {
      const res = await api.backfillLots(farm.id, from, to, makeIdempotencyKey())
      setBackfillResult(res)
      setError('')
      await loadLots()
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <>
      <LotsView
        locale={locale}
        canManage={atLeast(farm.role, 'manager')}
        lots={lots}
        detail={detail}
        statusFilter={statusFilter}
        kindFilter={kindFilter}
        fromDate={fromDate}
        toDate={toDate}
        error={error}
        backfillResult={backfillResult}
        releaseReason={releaseReason}
        busy={busy}
        onStatusFilter={setStatusFilter}
        onKindFilter={setKindFilter}
        onFromDate={setFromDate}
        onToDate={setToDate}
        onSelectLot={(id) => void selectLot(id)}
        onReleaseReason={setReleaseReason}
        onRelease={(e) => void handleRelease(e)}
        onBackfill={(from, to) => void handleBackfill(from, to)}
      />
      <ColdSpoilageCard farmId={farm.id} locale={locale} />
      {dialog}
    </>
  )
}
