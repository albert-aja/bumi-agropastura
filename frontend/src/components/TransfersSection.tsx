import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { downloadCsv } from '../lib/csv'
import { fmtDate, fmtNum } from '../lib/locale'
import { atLeast } from '../lib/roles'
import { makeIdempotencyKey } from '../lib/wizard'
import type { InternalTransfer, InvBin, InvItem, Role, TransferSummary, ZoneSummary } from '../types/api'
import { AlertTriangle, ArrowLeftRight, Coins, Package } from 'lucide-react'
import { Badge, Button, Card, EmptyState, KpiCard, Notice, SectionHeader, TableCard } from './ui'
import { farmTodayIso } from '../lib/farmDate'

const KINDS = ['residue_to_feed', 'manure_to_soil', 'byproduct_to_feed', 'shared_resource', 'other'] as const
const DOMAINS = ['crop', 'horticulture_hydroponics', 'livestock', 'post_production', 'inventory'] as const
const message = (e: unknown) => (e instanceof Error ? e.message : String(e))

const defaultRange = (timeZone?: string) => {
  const to = farmTodayIso(timeZone)
  return { from: `${to.slice(0, 7)}-01`, to }
}

const presetDomains = (kind: string): { origin: string; dest: string } => {
  switch (kind) {
    case 'residue_to_feed': return { origin: 'crop', dest: 'livestock' }
    case 'manure_to_soil': return { origin: 'livestock', dest: 'crop' }
    case 'byproduct_to_feed': return { origin: 'inventory', dest: 'livestock' }
    default: return { origin: 'inventory', dest: 'crop' }
  }
}

export function TransfersView({
  locale,
  rows,
  summary,
  canViewCost,
  onExport,
}: {
  locale: Locale
  rows: InternalTransfer[]
  summary: TransferSummary | null
  canViewCost: boolean
  onExport?: () => void
}) {
  const money = (v: number | null, cur?: string | null) =>
    v === null ? '—' : `${fmtNum(v, locale)} ${cur ?? summary?.currency ?? 'IDR'}`

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="muted text-sm">{t(locale, 'xfer.help')}</p>
        {onExport && (
          <Button disabled={rows.length === 0} onClick={onExport}>
            {t(locale, 'xfer.exportCsv')}
          </Button>
        )}
      </div>

      {summary && summary.incomplete && (
        <Notice tone="warn">
          {t(locale, 'xfer.incompleteWarn', { count: summary.unpricedCount })}
        </Notice>
      )}

      {summary && (
        <div className="kpi-grid">
          <KpiCard icon={ArrowLeftRight} label={t(locale, 'xfer.kpiCount')} value={summary.transferCount} />
          <KpiCard icon={Coins} label={t(locale, 'xfer.kpiKnownCost')} value={money(summary.knownTotalCostIdr)} />
          <KpiCard icon={Package} label={t(locale, 'xfer.kpiTotalCost')}
            value={summary.incomplete ? t(locale, 'xfer.incomplete') : money(summary.totalCostIdr)} />
          <KpiCard icon={AlertTriangle} tone={summary.unpricedCount > 0 ? 'warn' : 'ok'}
            label={t(locale, 'xfer.kpiUnpriced')} value={summary.unpricedCount} />
        </div>
      )}

      {rows.length === 0 ? <EmptyState icon={ArrowLeftRight}>{t(locale, 'xfer.empty')}</EmptyState> : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'xfer.col.date')}</th>
              <th>{t(locale, 'xfer.col.kind')}</th>
              <th>{t(locale, 'xfer.col.item')}</th>
              <th>{t(locale, 'xfer.col.route')}</th>
              <th>{t(locale, 'xfer.col.qty')}</th>
              <th>{t(locale, 'xfer.col.lot')}</th>
              {canViewCost && <th>{t(locale, 'xfer.col.totalCost')}</th>}
            </tr>
          </thead>
          <tbody>
            {rows.map((r) => (
              <tr key={r.id}>
                <td>{fmtDate(r.transferDate, locale)}</td>
                <td>{t(locale, `xfer.kind.${r.transferKind}`)}</td>
                <td>{r.itemLabel}</td>
                <td>{t(locale, `xfer.domain.${r.originDomain}`)} → {t(locale, `xfer.domain.${r.destDomain}`)}</td>
                <td>{fmtNum(r.quantity, locale)} {r.uomCode}</td>
                <td>
                  <span>{r.traceLotCode ?? '—'}</span>
                  {r.sourceTraceLotCode && <div className="muted text-xs">← {r.sourceTraceLotCode}</div>}
                </td>
                {canViewCost && (
                  <td>
                    {r.totalCost === null
                      ? <Badge tone="warn">{t(locale, 'xfer.incomplete')}</Badge>
                      : money(r.totalCost, r.currency)}
                  </td>
                )}
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}
    </div>
  )
}

export default function TransfersSection({
  farmId,
  role,
  items,
  bins,
  zones,
  refreshKey,
  onCreated,
  locale,
  timeZone,
}: {
  farmId: string
  role: Role | undefined
  items: InvItem[]
  bins: InvBin[]
  zones: ZoneSummary[]
  refreshKey: number
  onCreated: () => void
  locale: Locale
  timeZone?: string
}) {
  const init = defaultRange(timeZone)
  const [from, setFrom] = useState(init.from)
  const [to, setTo] = useState(init.to)
  const [kindFilter, setKindFilter] = useState('')
  const [rows, setRows] = useState<InternalTransfer[]>([])
  const [summary, setSummary] = useState<TransferSummary | null>(null)
  const [err, setErr] = useState('')
  const [busy, setBusy] = useState(false)

  const [transferDate, setTransferDate] = useState(init.to)
  const [transferKind, setTransferKind] = useState<string>('residue_to_feed')
  const [originDomain, setOriginDomain] = useState<string>('crop')
  const [destDomain, setDestDomain] = useState<string>('livestock')
  const [itemLabel, setItemLabel] = useState('')
  const [quantity, setQuantity] = useState('')
  const [uomCode, setUomCode] = useState('kg')
  const [unitCost, setUnitCost] = useState('')
  const [stockAction, setStockAction] = useState<'none' | 'receive' | 'issue'>('none')
  const [invItemId, setInvItemId] = useState('')
  const [invBinId, setInvBinId] = useState('')
  const [issueZoneId, setIssueZoneId] = useState('')
  const [notes, setNotes] = useState('')

  const canCreate = atLeast(role, 'supervisor')
  const canSummary = atLeast(role, 'manager')

  const load = useCallback(async () => {
    if (!farmId) return
    const list = await api.transfers(farmId, { from, to, kind: kindFilter || undefined })
    setRows(list)
    if (canSummary && from && to) {
      setSummary(await api.transferSummary(farmId, from, to))
    } else {
      setSummary(null)
    }
  }, [farmId, from, to, kindFilter, canSummary])

  useEffect(() => {
    setErr('')
    load().catch((e) => setErr(message(e)))
  }, [load, refreshKey])

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    const qty = Number(quantity)
    if (!itemLabel.trim() || !Number.isFinite(qty) || qty <= 0) return
    setBusy(true); setErr('')
    try {
      const body: Record<string, unknown> = {
        transferDate,
        originDomain,
        destDomain,
        transferKind,
        itemLabel: itemLabel.trim(),
        quantity: qty,
        uomCode: uomCode.trim() || 'kg',
        ...(unitCost.trim() ? { unitCost: Number(unitCost) } : {}),
        ...(notes.trim() ? { notes: notes.trim() } : {}),
        ...(stockAction !== 'none' ? { stockAction, invItemId: invItemId || null } : {}),
        ...(stockAction === 'receive' ? { invBinId: invBinId || null } : {}),
        ...(stockAction === 'issue' ? { issueReferenceType: 'zone', issueReferenceId: issueZoneId || null } : {}),
      }
      await api.createTransfer(farmId, body, makeIdempotencyKey())
      setItemLabel(''); setQuantity(''); setUnitCost(''); setNotes('')
      await load()
      onCreated()
    } catch (ex) {
      setErr(message(ex))
    } finally {
      setBusy(false)
    }
  }

  const exportCsv = () => {
    downloadCsv(`transfers-${from}-${to}.csv`, rows.map((r) => ({
      date: r.transferDate,
      kind: t(locale, `xfer.kind.${r.transferKind}`),
      item: r.itemLabel,
      origin: r.originDomain,
      dest: r.destDomain,
      quantity: r.quantity,
      unit: r.uomCode,
      lotCode: r.traceLotCode,
      sourceLotCode: r.sourceTraceLotCode,
      unitCost: r.unitCost,
      totalCost: r.totalCost,
      incomplete: r.totalCost === null ? 'yes' : 'no',
    })))
  }

  const farmZones = zones.filter((z) => z.farmId === farmId)

  return (
    <div className="space-y-4">
      {canCreate && (
        <Card>
          <SectionHeader title={t(locale, 'xfer.newTitle')} />
          <form className="form-grid" onSubmit={(e) => void submit(e)}>
            <label>{t(locale, 'xfer.col.date')}
              <input type="date" required value={transferDate} onChange={(e) => setTransferDate(e.target.value)} />
            </label>
            <label>{t(locale, 'xfer.col.kind')}
              <select value={transferKind} onChange={(e) => {
                const k = e.target.value
                setTransferKind(k)
                const p = presetDomains(k)
                setOriginDomain(p.origin); setDestDomain(p.dest)
              }}>
                {KINDS.map((k) => <option key={k} value={k}>{t(locale, `xfer.kind.${k}`)}</option>)}
              </select>
            </label>
            <label>{t(locale, 'xfer.origin')}
              <select value={originDomain} onChange={(e) => setOriginDomain(e.target.value)}>
                {DOMAINS.map((d) => <option key={d} value={d}>{t(locale, `xfer.domain.${d}`)}</option>)}
              </select>
            </label>
            <label>{t(locale, 'xfer.dest')}
              <select value={destDomain} onChange={(e) => setDestDomain(e.target.value)}>
                {DOMAINS.map((d) => <option key={d} value={d}>{t(locale, `xfer.domain.${d}`)}</option>)}
              </select>
            </label>
            <label>{t(locale, 'xfer.col.item')}
              <input required maxLength={160} value={itemLabel} onChange={(e) => setItemLabel(e.target.value)} />
            </label>
            <label>{t(locale, 'xfer.col.qty')}
              <input type="number" min="0.001" step="any" required value={quantity} onChange={(e) => setQuantity(e.target.value)} />
            </label>
            <label>{t(locale, 'xfer.uom')}
              <input required maxLength={20} value={uomCode} onChange={(e) => setUomCode(e.target.value)} />
            </label>
            <label>{t(locale, 'xfer.unitCost')}
              <input type="number" min="0" step="any" value={unitCost} onChange={(e) => setUnitCost(e.target.value)} />
            </label>
            <label>{t(locale, 'xfer.stockAction')}
              <select value={stockAction} onChange={(e) => setStockAction(e.target.value as 'none' | 'receive' | 'issue')}>
                <option value="none">{t(locale, 'xfer.stock.none')}</option>
                <option value="receive">{t(locale, 'xfer.stock.receive')}</option>
                <option value="issue">{t(locale, 'xfer.stock.issue')}</option>
              </select>
            </label>
            {stockAction !== 'none' && (
              <label>{t(locale, 'inv.item')}
                <select required value={invItemId} onChange={(e) => setInvItemId(e.target.value)}>
                  <option value="">{t(locale, 'common.none')}</option>
                  {items.map((it) => <option key={it.id} value={it.id}>{it.code} · {it.name}</option>)}
                </select>
              </label>
            )}
            {stockAction === 'receive' && (
              <label>{t(locale, 'inv.bin')}
                <select required value={invBinId} onChange={(e) => setInvBinId(e.target.value)}>
                  <option value="">{t(locale, 'common.none')}</option>
                  {bins.map((b) => <option key={b.id} value={b.id}>{b.code}</option>)}
                </select>
              </label>
            )}
            {stockAction === 'issue' && (
              <label>{t(locale, 'inv.consumer.zone')}
                <select required value={issueZoneId} onChange={(e) => setIssueZoneId(e.target.value)}>
                  <option value="">{t(locale, 'common.none')}</option>
                  {farmZones.map((z) => <option key={z.id} value={z.id}>{z.code} · {z.name}</option>)}
                </select>
              </label>
            )}
            <label>{t(locale, 'xfer.notes')}
              <input maxLength={1000} value={notes} onChange={(e) => setNotes(e.target.value)} />
            </label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>
        </Card>
      )}

      <div className="filter-row">
        <label>{t(locale, 'alerts.fromDate')}<input type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></label>
        <label>{t(locale, 'alerts.toDate')}<input type="date" value={to} onChange={(e) => setTo(e.target.value)} /></label>
        <label>{t(locale, 'xfer.col.kind')}
          <select value={kindFilter} onChange={(e) => setKindFilter(e.target.value)}>
            <option value="">{t(locale, 'ui.all')}</option>
            {KINDS.map((k) => <option key={k} value={k}>{t(locale, `xfer.kind.${k}`)}</option>)}
          </select>
        </label>
      </div>

      {err && <Notice tone="error">{err}</Notice>}
      <TransfersView locale={locale} rows={rows} summary={summary} canViewCost={canCreate} onExport={exportCsv} />
    </div>
  )
}
