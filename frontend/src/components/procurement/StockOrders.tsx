import { useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { downloadCsv, type CsvRow } from '../../lib/csv'
import { fmtDate, fmtNum } from '../../lib/locale'
import type { InvItem, StockOrder, Supplier } from '../../types/api'
import { Badge, Button, EmptyState, SlideOverDrawer, useConfirm } from '../ui'
import ResponsiveTable from './ResponsiveTable'
import StockOrderForm, { type OrderDraft } from './StockOrderForm'

export function orderCsvRows(orders: StockOrder[], showPrices: boolean): CsvRow[] {
  return orders.flatMap((o) => o.lines.map((l) => ({
    order: o.orderCode, supplier: o.supplierName, orderDate: o.orderDate, expectedDate: o.expectedDate,
    status: o.status, item: l.itemName, ordered: l.orderedQty, received: l.acceptedQty, unit: l.uomCode,
    ...(showPrices ? { unitPriceIdr: l.unitPriceIdr } : {}),
  })))
}

export default function StockOrders({ farmId, orders, suppliers, items, isManager, draft, onDraftDone, onChanged, onError, locale }: {
  farmId: string; orders: StockOrder[]; suppliers: Supplier[]; items: InvItem[]; isManager: boolean
  /** Lines copied from an approved purchase request. */
  draft?: OrderDraft | null; onDraftDone?: () => void
  onChanged: () => Promise<void>; onError: (e: unknown) => void; locale: Locale
}) {
  const [ask, dialog] = useConfirm(locale)
  const [creating, setCreating] = useState(false)
  const [closing, setClosing] = useState<StockOrder | null>(null)
  const [reason, setReason] = useState('')
  const [busy, setBusy] = useState(false)

  const act = async (order: StockOrder, action: 'confirm' | 'cancel' | 'settle-short', body?: unknown) => {
    setBusy(true)
    try {
      await api.prcOrderAction(farmId, order.id, action, body)
      await onChanged()
      setClosing(null)
    } catch (e) { onError(e) } finally { setBusy(false) }
  }
  const closeShort = (e: FormEvent) => {
    e.preventDefault()
    if (closing && reason.trim()) void act(closing, 'settle-short', { reason: reason.trim() })
  }
  const done = () => { setCreating(false); onDraftDone?.() }

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap gap-2">
        {isManager && <Button variant="primary" onClick={() => setCreating(true)}>{t(locale, 'prc.newOrder')}</Button>}
        <Button disabled={orders.length === 0} onClick={() => downloadCsv('purchase-orders.csv', orderCsvRows(orders, isManager))}>
          {t(locale, 'inv.exportCsv')}
        </Button>
      </div>
      {orders.length === 0 ? <EmptyState>{t(locale, 'prc.noOrders')}</EmptyState> : (
        <ResponsiveTable<StockOrder> rows={orders} rowKey={(o) => o.id} columns={[
          { label: t(locale, 'prc.order'), render: (o) => <><div className="font-medium">{o.orderCode}</div><div className="muted text-xs">{o.supplierName}</div></> },
          { label: t(locale, 'prc.expected'), render: (o) => o.expectedDate ? fmtDate(o.expectedDate, locale) : '—' },
          { label: t(locale, 'prc.lines'), render: (o) => o.lines.map((l) => (
            <div key={l.id} className="text-sm">
              {l.itemName}: {t(locale, 'prc.receivedOf', { received: fmtNum(l.acceptedQty, locale), ordered: fmtNum(l.orderedQty, locale), unit: l.uomCode })}
              {isManager && <span className="muted"> · {l.unitPriceIdr == null ? '—' : `Rp ${fmtNum(l.unitPriceIdr, locale)}`}</span>}
            </div>
          )) },
          { label: t(locale, 'prc.status'), render: (o) => <>
            <Badge tone={o.status === 'fulfilled' ? 'ok' : 'flag'}>{t(locale, `prc.orderStatus.${o.status}`)}</Badge>
            {o.closedShortReason && <div className="muted text-xs">{t(locale, 'prc.closedShort')}: {o.closedShortReason}</div>}
          </> },
          ...(isManager ? [{ label: t(locale, 'prc.actions'), render: (o: StockOrder) => (
            <span className="flex flex-wrap gap-1">
              {o.status === 'draft' && <Button disabled={busy} onClick={() => void act(o, 'confirm')}>{t(locale, 'prc.confirmOrder')}</Button>}
              {(o.status === 'draft' || o.status === 'confirmed') && (
                <Button disabled={busy} onClick={async () => { if (await ask(t(locale, 'prc.cancelAsk', { code: o.orderCode }))) void act(o, 'cancel') }}>
                  {t(locale, 'prc.cancelOrder')}
                </Button>
              )}
              {o.status === 'partial' && <Button disabled={busy} onClick={() => { setClosing(o); setReason('') }}>{t(locale, 'prc.closeShort')}</Button>}
            </span>
          ) }] : []),
        ]} />
      )}
      {isManager && (creating || draft) && (
        <SlideOverDrawer title={t(locale, 'prc.newOrder')} closeLabel={t(locale, 'common.close')} onClose={done}>
          <StockOrderForm farmId={farmId} suppliers={suppliers} items={items} draft={draft} locale={locale}
            onSaved={async () => { done(); await onChanged() }} onError={onError} />
        </SlideOverDrawer>
      )}
      {closing && (
        <SlideOverDrawer title={t(locale, 'prc.closeShort')} closeLabel={t(locale, 'common.close')} onClose={() => setClosing(null)}>
          <form className="form-grid" onSubmit={closeShort}>
            <label>{t(locale, 'prc.reason')}<input value={reason} maxLength={500} required onChange={(e) => setReason(e.target.value)} /></label>
            <Button type="submit" variant="primary" disabled={busy || !reason.trim()}>{t(locale, 'prc.closeShort')}</Button>
          </form>
        </SlideOverDrawer>
      )}
      {dialog}
    </div>
  )
}
