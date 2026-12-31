import { useCallback, useEffect, useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { atLeast } from '../../lib/roles'
import type { Farm, GoodsReceipt, InvItem, StockOrder, Supplier } from '../../types/api'
import { Notice, SegmentedTabs } from '../ui'
import ReceiptReview from './ReceiptReview'
import StockOrders from './StockOrders'

type View = 'orders' | 'receipts'

export default function ProcurementTab({ farm, items, bins, onStockChanged, locale }: {
  farm: Farm; items: InvItem[]; bins: { id: string; name: string }[]; onStockChanged: () => void; locale: Locale
}) {
  const [view, setView] = useState<View>('orders')
  const [data, setData] = useState<{ orders: StockOrder[]; receipts: GoodsReceipt[]; suppliers: Supplier[] }>({ orders: [], receipts: [], suppliers: [] })
  const [err, setErr] = useState('')
  const isManager = atLeast(farm.role, 'manager')
  const fail = useCallback((e: unknown) => setErr(e instanceof Error ? e.message : String(e)), [])

  const reload = useCallback(async () => {
    const [orders, receipts, suppliers] = await Promise.all([
      api.prcOrders(farm.id), api.prcReceipts(farm.id), api.prcSuppliers(farm.id),
    ])
    setData({ orders, receipts, suppliers })
  }, [farm.id])

  useEffect(() => { setErr(''); reload().catch(fail) }, [reload, fail])

  const changed = async () => { setErr(''); await reload(); onStockChanged() }

  return (
    <div className="space-y-3">
      {err && <Notice tone="error">{err}</Notice>}
      <SegmentedTabs<View> label={t(locale, 'prc.tab')} value={view} onChange={setView}
        tabs={[{ id: 'orders', label: t(locale, 'prc.orders') }, { id: 'receipts', label: t(locale, 'prc.deliveries') }]} />
      {view === 'orders' && (
        <StockOrders farmId={farm.id} orders={data.orders} suppliers={data.suppliers} items={items} isManager={isManager}
          onChanged={changed} onError={fail} locale={locale} />
      )}
      {view === 'receipts' && (
        <ReceiptReview farmId={farm.id} receipts={data.receipts} orders={data.orders} bins={bins} canDecide={atLeast(farm.role, 'supervisor')}
          isManager={isManager} onChanged={changed} onError={fail} locale={locale} />
      )}
    </div>
  )
}
