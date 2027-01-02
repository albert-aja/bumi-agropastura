import { useMemo, useState, type FormEvent } from 'react'
import { Plus, Trash2 } from 'lucide-react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtDate, fmtNum } from '../../lib/locale'
import { makeIdempotencyKey } from '../../lib/wizard'
import type { Contract, Counterparty, LotDispatch, Order, ProductionLot, WeighbridgeTicket } from '../../types/api'
import { Badge, Button, Card, EmptyState, SectionHeader, TableCard } from '../ui'
import {
  computeOrderLineTotal,
  computeOrderSubtotal,
  fmtMoney,
  formatLotOption,
  isLotHeldForDispatch,
  lotAge,
  msgOf,
  newLineDraft,
  type OrderLineDraft,
} from './commerceMath'
import type { CommerceForms } from './formContext'

export function OrdersTables({
  locale,
  isManager,
  showPrices = true,
  orders,
  dispatches,
  harvestDates,
  onOrderStatus,
}: {
  locale: Locale
  isManager: boolean
  /** False for a dispatch clerk, who sees neither prices nor the dispatch ledger. */
  showPrices?: boolean
  orders: Order[]
  dispatches: LotDispatch[]
  harvestDates: Record<string, string>
  onOrderStatus?: (id: string, status: string) => void
}) {
  return (
    <div className="stack">
      <SectionHeader title={t(locale, 'com.orders')} />
      {orders.length === 0 ? (
        <EmptyState>{t(locale, 'com.empty')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'com.code')}</th>
              <th>{t(locale, 'com.direction')}</th>
              <th>{t(locale, 'com.counterparty')}</th>
              <th>{t(locale, 'com.date')}</th>
              <th>{t(locale, 'com.product')}</th>
              {showPrices && <th>{t(locale, 'com.unitPrice')}</th>}
              {showPrices && <th>{t(locale, 'com.total')}</th>}
              <th>{t(locale, 'com.status')}</th>
              {isManager && <th>{t(locale, 'com.actions')}</th>}
            </tr>
          </thead>
          <tbody>
            {orders.map((o) => {
              const first = o.lines[0]
              return (
                <tr key={o.id}>
                  <td><strong>{o.orderCode}</strong></td>
                  <td>{t(locale, `com.dir.${o.direction}`)}</td>
                  <td>{o.counterpartyName}</td>
                  <td>{fmtDate(o.orderDate, locale)}</td>
                  <td>{first ? `${first.productCode} · ${fmtNum(first.quantity, locale, 2)} ${first.uomCode}` : '—'}{o.lines.length > 1 ? ` (+${o.lines.length - 1})` : ''}</td>
                  {showPrices && <td>{first ? fmtMoney(first.unitPriceIdr, locale) : '—'}</td>}
                  {showPrices && <td>{first ? fmtMoney(first.lineTotalIdr, locale) : '—'}</td>}
                  <td><Badge tone={o.status === 'fulfilled' ? 'ok' : o.status === 'cancelled' ? 'neutral' : 'warn'}>{o.status}</Badge></td>
                  {isManager && (
                    <td>
                      {o.status === 'draft' && (
                        <Button variant="secondary" onClick={() => onOrderStatus?.(o.id, 'confirmed')}>
                          {t(locale, 'com.confirm')}
                        </Button>
                      )}
                      {(o.status === 'confirmed' || o.status === 'partial') && (
                        <Button variant="secondary" onClick={() => onOrderStatus?.(o.id, 'fulfilled')}>
                          {t(locale, 'com.fulfill')}
                        </Button>
                      )}
                      {o.status !== 'fulfilled' && o.status !== 'cancelled' && (
                        <Button variant="secondary" onClick={() => onOrderStatus?.(o.id, 'cancelled')}>
                          {t(locale, 'com.cancel')}
                        </Button>
                      )}
                    </td>
                  )}
                </tr>
              )
            })}
          </tbody>
        </TableCard>
      )}

      {showPrices && <SectionHeader title={t(locale, 'com.dispatches')} />}
      {!showPrices ? null : dispatches.length === 0 ? (
        <EmptyState>{t(locale, 'com.empty')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'com.code')}</th>
              <th>{t(locale, 'com.order')}</th>
              <th>{t(locale, 'com.lot')}</th>
              <th>{t(locale, 'com.ticket')}</th>
              <th>{t(locale, 'com.qty')}</th>
              <th>{t(locale, 'com.weightKg')}</th>
              <th>{t(locale, 'com.date')}</th>
              <th>{t(locale, 'harvestAge.toDispatch')}</th>
            </tr>
          </thead>
          <tbody>
            {dispatches.map((d) => (
              <tr key={d.id}>
                <td><strong>{d.dispatchCode}</strong></td>
                <td>{d.orderCode}</td>
                <td>{d.lotCode}</td>
                <td>{d.ticketNo ?? '—'}</td>
                <td>{fmtNum(d.quantity, locale, 2)} {d.uomCode}</td>
                <td>{d.weightKg === null ? '—' : fmtNum(d.weightKg, locale, 2)}</td>
                <td>{fmtDate(d.dispatchedOn, locale)}</td>
                <td>{lotAge(harvestDates[d.traceLotId], new Date(`${d.dispatchedOn}T00:00:00`), locale) ?? '—'}</td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}
    </div>
  )
}

/** The order and dispatch forms. Stays mounted while another tab shows, so what was typed is kept. */
export default function OrdersTab({
  active,
  forms,
  isManager,
  counterparties,
  contracts,
  orders,
  tickets,
  lots,
  harvestDates,
}: {
  active: boolean
  forms: CommerceForms
  isManager: boolean
  counterparties: Counterparty[]
  contracts: Contract[]
  orders: Order[]
  tickets: WeighbridgeTicket[]
  lots: ProductionLot[]
  harvestDates: Record<string, string>
}) {
  const { farm, locale, today, toast, setError, load } = forms

  // Form states — Multi-line Order
  const [orderCode, setOrderCode] = useState('')
  const [orderCpId, setOrderCpId] = useState('')
  const [orderDir, setOrderDir] = useState('sale')
  const [orderContractId, setOrderContractId] = useState('')
  const [orderExpectedDate, setOrderExpectedDate] = useState('')
  const [orderLines, setOrderLines] = useState<OrderLineDraft[]>(() => [newLineDraft(0)])
  // Form states — Dispatch
  const [dspCode, setDspCode] = useState('')
  const [dspOrderId, setDspOrderId] = useState('')
  const [dspTicketId, setDspTicketId] = useState('')
  const [dspLotId, setDspLotId] = useState('')
  const [dspLotSearch, setDspLotSearch] = useState('')
  const [dspQty, setDspQty] = useState('')
  const [dspUnit, setDspUnit] = useState('kg')

  const filteredLots = useMemo(() => {
    const q = dspLotSearch.trim().toLowerCase()
    if (!q) return lots
    return lots.filter((l) => `${l.lotCode} ${l.productCode}`.toLowerCase().includes(q))
  }, [lots, dspLotSearch])

  const orderSubtotal = useMemo(() => computeOrderSubtotal(orderLines), [orderLines])

  const submitOrder = async (e: FormEvent) => {
    e.preventDefault()
    const normalizedLines = orderLines.map((line) => ({
      productCode: line.productCode.trim(),
      grade: line.grade.trim() || null,
      quantity: Number(line.quantity),
      uomCode: line.uomCode.trim(),
      unitPriceIdr: line.unitPriceIdr.trim() === '' ? null : Number(line.unitPriceIdr),
    }))
    if (normalizedLines.some((l) => !l.productCode || !l.uomCode || !Number.isFinite(l.quantity) || l.quantity <= 0)) {
      setError(t(locale, 'com.error.positiveQty'))
      return
    }
    try {
      await api.createCommerceOrder(farm.id, {
        orderCode,
        direction: orderDir,
        counterpartyId: orderCpId,
        contractId: orderContractId || null,
        orderDate: today,
        expectedDate: orderExpectedDate || null,
        lines: normalizedLines,
      }, makeIdempotencyKey())
      setOrderCode(''); setOrderContractId(''); setOrderExpectedDate(''); setOrderLines([newLineDraft(0)])
      toast.success(t(locale, 'com.toast.orderCreated'))
      await load()
    } catch (err) {
      const m = msgOf(err)
      setError(m)
      toast.error(m)
    }
  }

  const submitDispatch = async (e: FormEvent) => {
    e.preventDefault()
    const chosenLot = lots.find((l) => l.id === dspLotId)
    if (chosenLot && isLotHeldForDispatch(chosenLot)) {
      setError(t(locale, 'com.error.lotHeld'))
      return
    }
    try {
      await api.createCommerceDispatch(farm.id, {
        dispatchCode: dspCode,
        orderId: dspOrderId,
        traceLotId: dspLotId,
        weighbridgeTicketId: dspTicketId || null,
        quantity: Number(dspQty),
        uomCode: dspUnit,
        dispatchedOn: today,
      }, makeIdempotencyKey())
      setDspCode(''); setDspLotId(''); setDspTicketId(''); setDspQty('')
      toast.success(t(locale, 'com.toast.created'))
      await load()
    } catch (err) {
      const m = msgOf(err)
      setError(m)
      toast.error(m)
    }
  }

  const dspLotAge = lotAge(harvestDates[dspLotId], new Date(), locale)

  if (!active) return null

  return (
      <div className="stack mb-4">
        {isManager && (
          <Card>
            <h4 className="m-0 mb-2 text-sm font-semibold">{t(locale, 'com.addOrder')}</h4>
            <form className="space-y-3" onSubmit={(e) => void submitOrder(e)}>
              <div className="grid gap-2 md:grid-cols-5">
                <input placeholder={t(locale, 'com.code')} value={orderCode} onChange={(e) => setOrderCode(e.target.value)} required />
                <select value={orderDir} onChange={(e) => setOrderDir(e.target.value)}>
                  <option value="sale">{t(locale, 'com.dir.sale')}</option>
                  <option value="purchase">{t(locale, 'com.dir.purchase')}</option>
                </select>
                <select value={orderCpId} onChange={(e) => setOrderCpId(e.target.value)} required>
                  <option value="">{t(locale, 'com.counterparty')}</option>
                  {counterparties.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
                </select>
                <select value={orderContractId} onChange={(e) => setOrderContractId(e.target.value)}>
                  <option value="">{t(locale, 'com.optionalContract')}</option>
                  {contracts.map((ct) => <option key={ct.id} value={ct.id}>{ct.contractCode} · {ct.productCode}</option>)}
                </select>
                <input className="tabular-nums" type="date" aria-label={t(locale, 'com.expectedDate')} value={orderExpectedDate} onChange={(e) => setOrderExpectedDate(e.target.value)} />
              </div>

              <div className="space-y-2">
                {orderLines.map((line, idx) => {
                  const lineTotal = computeOrderLineTotal(line)
                  return (
                    <div key={line.id} className="grid items-center gap-2 md:grid-cols-6">
                      <input
                        placeholder={t(locale, 'com.product')}
                        value={line.productCode}
                        onChange={(e) => setOrderLines((prev) => prev.map((r) => (r.id === line.id ? { ...r, productCode: e.target.value } : r)))}
                        required
                      />
                      <input
                        placeholder={t(locale, 'com.grade')}
                        value={line.grade}
                        onChange={(e) => setOrderLines((prev) => prev.map((r) => (r.id === line.id ? { ...r, grade: e.target.value } : r)))}
                      />
                      <input
                        className="tabular-nums"
                        type="number"
                        step="0.01"
                        min="0.01"
                        placeholder={t(locale, 'com.qty')}
                        value={line.quantity}
                        onChange={(e) => setOrderLines((prev) => prev.map((r) => (r.id === line.id ? { ...r, quantity: e.target.value } : r)))}
                        required
                      />
                      <input
                        placeholder={t(locale, 'com.unit')}
                        value={line.uomCode}
                        onChange={(e) => setOrderLines((prev) => prev.map((r) => (r.id === line.id ? { ...r, uomCode: e.target.value } : r)))}
                        required
                      />
                      <input
                        className="tabular-nums"
                        type="number"
                        step="0.01"
                        min="0"
                        placeholder={t(locale, 'com.unitPrice')}
                        value={line.unitPriceIdr}
                        onChange={(e) => setOrderLines((prev) => prev.map((r) => (r.id === line.id ? { ...r, unitPriceIdr: e.target.value } : r)))}
                      />
                      <div className="flex items-center justify-between gap-2">
                        <span className="text-xs font-medium tabular-nums">
                          {lineTotal === null ? '—' : `${fmtNum(lineTotal, locale, 0)} IDR`}
                        </span>
                        <Button
                          type="button"
                          variant="secondary"
                          aria-label={t(locale, 'com.removeLine')}
                          disabled={orderLines.length <= 1}
                          onClick={() => setOrderLines((prev) => prev.filter((r) => r.id !== line.id))}
                        >
                          <Trash2 size={14} aria-hidden="true" />
                        </Button>
                      </div>
                    </div>
                  )
                })}
              </div>

              <div className="flex flex-wrap items-center justify-between gap-2 border-t pt-2">
                <Button
                  type="button"
                  variant="secondary"
                  onClick={() => setOrderLines((prev) => [...prev, newLineDraft(prev.length)])}
                >
                  <Plus size={14} className="mr-1" aria-hidden="true" />
                  {t(locale, 'com.addLine')}
                </Button>
                <div className="flex items-center gap-3">
                  <span className="text-sm font-medium tabular-nums">
                    {t(locale, 'com.orderSubtotal')}:{' '}
                    {orderSubtotal.total === null ? '—' : `${fmtNum(orderSubtotal.total, locale, 0)} IDR`}
                  </span>
                  <Button type="submit">{t(locale, 'com.addOrder')}</Button>
                </div>
              </div>
            </form>
          </Card>
        )}

        <Card>
          <h4 className="m-0 mb-2 text-sm font-semibold">{t(locale, 'com.addDispatch')}</h4>
          <form className="grid gap-2 md:grid-cols-4" onSubmit={(e) => void submitDispatch(e)}>
            <input placeholder={t(locale, 'com.code')} value={dspCode} onChange={(e) => setDspCode(e.target.value)} required />
            <select value={dspOrderId} onChange={(e) => setDspOrderId(e.target.value)} required>
              <option value="">{t(locale, 'com.order')}</option>
              {orders.map((o) => <option key={o.id} value={o.id}>{o.orderCode} · {o.counterpartyName}</option>)}
            </select>
            <select value={dspTicketId} onChange={(e) => setDspTicketId(e.target.value)}>
              <option value="">{t(locale, 'com.optionalTicket')}</option>
              {tickets.filter((tk) => !tk.voided).map((tk) => (
                <option key={tk.id} value={tk.id}>{tk.ticketNo} · {fmtNum(tk.netKg, locale, 1)} kg</option>
              ))}
            </select>
            <input
              type="search"
              placeholder={t(locale, 'com.searchLot')}
              value={dspLotSearch}
              onChange={(e) => setDspLotSearch(e.target.value)}
            />
            <select value={dspLotId} onChange={(e) => setDspLotId(e.target.value)} required className="md:col-span-2">
              <option value="">{t(locale, 'com.lot')}</option>
              {filteredLots.map((lot) => {
                const held = isLotHeldForDispatch(lot)
                return (
                  <option key={lot.id} value={lot.id} disabled={held}>
                    {formatLotOption(lot, locale)}
                  </option>
                )
              })}
            </select>
            {dspLotAge && <p className="muted md:col-span-4">{t(locale, 'harvestAge.since', { age: dspLotAge })}</p>}
            <input className="tabular-nums" type="number" step="0.01" min="0.01" placeholder={t(locale, 'com.qty')} value={dspQty} onChange={(e) => setDspQty(e.target.value)} required />
            <input placeholder={t(locale, 'com.unit')} value={dspUnit} onChange={(e) => setDspUnit(e.target.value)} required />
            <div>
              <Button type="submit">{t(locale, 'com.addDispatch')}</Button>
            </div>
          </form>
        </Card>
      </div>
  )
}
