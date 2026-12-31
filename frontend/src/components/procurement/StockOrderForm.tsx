import { useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import type { InvItem, Supplier } from '../../types/api'
import { Button } from '../ui'

export interface OrderDraft { lines: { itemId: string; quantity: number; requestLineId?: string }[] }
interface Line { itemId: string; quantity: string; price: string; requestLineId?: string }

const EMPTY: Line = { itemId: '', quantity: '', price: '' }
const number = (s: string) => Number(s.replace(',', '.'))

/** An empty price stays null: unknown is not zero. */
export function orderBody(head: { orderCode: string; supplierId: string; orderDate: string; expectedDate: string; notes: string }, lines: Line[]) {
  const filled = lines.filter((l) => l.itemId || l.quantity)
  if (!head.orderCode.trim() || !head.supplierId || !head.orderDate || filled.length === 0) return null
  if (filled.some((l) => !l.itemId || !(number(l.quantity) > 0) || (l.price !== '' && !(number(l.price) >= 0)))) return null
  return {
    orderCode: head.orderCode.trim(), supplierId: head.supplierId, orderDate: head.orderDate,
    expectedDate: head.expectedDate || null, notes: head.notes.trim() || null,
    lines: filled.map((l) => ({
      itemId: l.itemId, quantity: number(l.quantity), unitPriceIdr: l.price === '' ? null : number(l.price),
      requestLineId: l.requestLineId ?? null,
    })),
  }
}

export default function StockOrderForm({ farmId, suppliers, items, draft, onSaved, onError, locale }: {
  farmId: string; suppliers: Supplier[]; items: InvItem[]; draft?: OrderDraft | null
  onSaved: () => Promise<void>; onError: (e: unknown) => void; locale: Locale
}) {
  const [head, setHead] = useState({ orderCode: '', supplierId: '', orderDate: new Date().toLocaleDateString('en-CA'), expectedDate: '', notes: '' })
  const [lines, setLines] = useState<Line[]>(() => draft
    ? draft.lines.map((l) => ({ itemId: l.itemId, quantity: String(l.quantity), price: '', requestLineId: l.requestLineId }))
    : [EMPTY])
  const [key] = useState(() => crypto.randomUUID())
  const [busy, setBusy] = useState(false)
  const body = orderBody(head, lines)
  const set = (i: number, patch: Partial<Line>) => setLines((all) => all.map((l, n) => n === i ? { ...l, ...patch } : l))

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!body) return
    setBusy(true)
    try {
      await api.prcCreateOrder(farmId, body, key)
      await onSaved()
    } catch (x) { onError(x) } finally { setBusy(false) }
  }

  return (
    <form className="form-grid" onSubmit={submit}>
      <label>{t(locale, 'prc.orderCode')}<input required maxLength={40} value={head.orderCode} onChange={(e) => setHead({ ...head, orderCode: e.target.value })} /></label>
      <label>{t(locale, 'prc.supplier')}
        <select required value={head.supplierId} onChange={(e) => setHead({ ...head, supplierId: e.target.value })}>
          <option value="">—</option>
          {suppliers.filter((s) => s.active).map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
        </select>
      </label>
      <label>{t(locale, 'prc.orderDate')}<input type="date" required value={head.orderDate} onChange={(e) => setHead({ ...head, orderDate: e.target.value })} /></label>
      <label>{t(locale, 'prc.expected')}<input type="date" min={head.orderDate} value={head.expectedDate} onChange={(e) => setHead({ ...head, expectedDate: e.target.value })} /></label>
      {lines.map((line, i) => (
        <fieldset key={i} className="space-y-2">
          <label>{t(locale, 'prc.item')}
            <select value={line.itemId} disabled={!!line.requestLineId} onChange={(e) => set(i, { itemId: e.target.value })}>
              <option value="">—</option>
              {items.map((x) => <option key={x.id} value={x.id}>{x.code} · {x.name}</option>)}
            </select>
          </label>
          <label>{t(locale, 'prc.quantity')}
            <span className="flex items-center gap-2">
              <input inputMode="decimal" value={line.quantity} onChange={(e) => set(i, { quantity: e.target.value })} />
              <span>{items.find((x) => x.id === line.itemId)?.uomCode ?? ''}</span>
            </span>
          </label>
          <label>{t(locale, 'prc.unitPrice')}<input inputMode="decimal" value={line.price} onChange={(e) => set(i, { price: e.target.value })} /></label>
          {lines.length > 1 && <Button type="button" onClick={() => setLines(lines.filter((_, n) => n !== i))}>{t(locale, 'prc.removeLine')}</Button>}
        </fieldset>
      ))}
      <Button type="button" onClick={() => setLines([...lines, EMPTY])}>{t(locale, 'prc.addLine')}</Button>
      <label>{t(locale, 'prc.notes')}<input maxLength={1000} value={head.notes} onChange={(e) => setHead({ ...head, notes: e.target.value })} /></label>
      <Button type="submit" variant="primary" disabled={busy || !body}>{t(locale, 'prc.save')}</Button>
    </form>
  )
}
