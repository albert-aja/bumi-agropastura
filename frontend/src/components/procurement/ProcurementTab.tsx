import { useCallback, useEffect, useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { atLeast } from '../../lib/roles'
import type { Farm, GoodsReceipt, InvItem, PurchaseRequest, PurchaseSuggestions, Scorecard, StockOrder, Supplier } from '../../types/api'
import { Notice, SegmentedTabs } from '../ui'
import PurchaseRequests from './PurchaseRequests'
import ReceiptReview from './ReceiptReview'
import StockOrders from './StockOrders'
import Suppliers from './Suppliers'
import type { OrderDraft } from './StockOrderForm'

export type ProcurementView = 'requests' | 'orders' | 'receipts' | 'suppliers'
type Data = {
  orders: StockOrder[]; receipts: GoodsReceipt[]; suppliers: Supplier[]
  requests: PurchaseRequest[]; suggestions: PurchaseSuggestions; scorecards: Scorecard[]
}
const EMPTY: Data = { orders: [], receipts: [], suppliers: [], scorecards: [], requests: [], suggestions: { suggestions: [], unlinkedForecastLines: 0 } }

export default function ProcurementTab({ farm, items, bins, onStockChanged, initialView = 'orders', locale }: {
  farm: Farm; items: InvItem[]; bins: { id: string; name: string }[]; onStockChanged: () => void
  initialView?: ProcurementView; locale: Locale
}) {
  const [view, setView] = useState<ProcurementView>(initialView)
  const [draft, setDraft] = useState<OrderDraft | null>(null)
  const [data, setData] = useState<Data>(EMPTY)
  const [err, setErr] = useState('')
  const isManager = atLeast(farm.role, 'manager')
  const fail = useCallback((e: unknown) => setErr(e instanceof Error ? e.message : String(e)), [])

  const reload = useCallback(async () => {
    const [orders, receipts, suppliers, requests, suggestions, scorecards] = await Promise.all([
      api.prcOrders(farm.id), api.prcReceipts(farm.id), api.prcSuppliers(farm.id),
      api.prcRequests(farm.id), api.prcSuggestions(farm.id), api.prcScorecards(farm.id),
    ])
    setData({ orders, receipts, suppliers, requests, suggestions, scorecards })
  }, [farm.id])

  useEffect(() => { setErr(''); reload().catch(fail) }, [reload, fail])

  const changed = async () => { setErr(''); await reload(); onStockChanged() }

  return (
    <div className="space-y-3">
      {err && <Notice tone="error">{err}</Notice>}
      <SegmentedTabs<ProcurementView> label={t(locale, 'prc.tab')} value={view} onChange={setView}
        tabs={[
          { id: 'requests', label: t(locale, 'prc.requests') },
          { id: 'orders', label: t(locale, 'prc.orders') },
          { id: 'receipts', label: t(locale, 'prc.deliveries') },
          { id: 'suppliers', label: t(locale, 'prc.suppliers') },
        ]} />
      {view === 'suppliers' && (
        <Suppliers farmId={farm.id} suppliers={data.suppliers} scorecards={data.scorecards} isManager={isManager}
          onChanged={changed} onError={fail} locale={locale} />
      )}
      {view === 'requests' && (
        <PurchaseRequests farmId={farm.id} items={items} requests={data.requests} suggestions={data.suggestions} isManager={isManager}
          onOrder={(next) => { setDraft(next); setView('orders') }} onChanged={changed} onError={fail} locale={locale} />
      )}
      {view === 'orders' && (
        <StockOrders farmId={farm.id} orders={data.orders} suppliers={data.suppliers} items={items} isManager={isManager}
          draft={draft} onDraftDone={() => setDraft(null)} onChanged={changed} onError={fail} locale={locale} />
      )}
      {view === 'receipts' && (
        <ReceiptReview farmId={farm.id} receipts={data.receipts} orders={data.orders} bins={bins} canDecide={atLeast(farm.role, 'supervisor')}
          isManager={isManager} onChanged={changed} onError={fail} locale={locale} />
      )}
    </div>
  )
}
