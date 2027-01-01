import { useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtNum } from '../../lib/locale'
import type { StockOrder } from '../../types/api'
import { Button } from '../ui'

const REASONS = ['damaged', 'expired', 'wrong_item', 'poor_quality', 'other']
export interface DeliveryLine { orderLineId: string; accepted: string; rejected: string; reason: string; lot: string; expires: string; bin: string }

const amount = (s: string) => s.trim() === '' ? 0 : Number(s.replace(',', '.'))

/** Lines left empty are not sent. Returns null while something is missing. */
export function receiptLines(lines: DeliveryLine[]) {
  const filled = lines.filter((l) => l.accepted.trim() !== '' || l.rejected.trim() !== '')
  const out = []
  for (const l of filled) {
    const accepted = amount(l.accepted)
    const rejected = amount(l.rejected)
    if (!(accepted >= 0) || !(rejected >= 0) || accepted + rejected <= 0) return null
    if (rejected > 0 && !l.reason) return null
    if (accepted > 0 && (!l.lot.trim() || !l.bin)) return null
    out.push({
      orderLineId: l.orderLineId, acceptedQty: accepted, rejectedQty: rejected,
      rejectReason: rejected > 0 ? l.reason : null, lotCode: l.lot.trim() || null,
      expiresOn: l.expires || null, binId: l.bin || null,
    })
  }
  return out.length ? out : null
}

const blank = (orderLineId: string): DeliveryLine => ({ orderLineId, accepted: '', rejected: '', reason: '', lot: '', expires: '', bin: '' })

export default function ReceiptForm({ farmId, orders, bins, onSaved, onError, locale }: {
  farmId: string; orders: StockOrder[]; bins: { id: string; name: string }[]
  onSaved: () => Promise<void>; onError: (e: unknown) => void; locale: Locale
}) {
  const [orderId, setOrderId] = useState('')
  const [deliveredOn, setDate] = useState(new Date().toLocaleDateString('en-CA'))
  const [noteNo, setNoteNo] = useState('')
  const [notes, setNotes] = useState('')
  const [lines, setLines] = useState<DeliveryLine[]>([])
  const [id] = useState(() => crypto.randomUUID())
  const [busy, setBusy] = useState(false)
  const order = orders.find((o) => o.id === orderId)
  const body = receiptLines(lines)
  const set = (i: number, patch: Partial<DeliveryLine>) => setLines((all) => all.map((l, n) => n === i ? { ...l, ...patch } : l))

  const pick = (next: string) => {
    setOrderId(next)
    setLines((orders.find((o) => o.id === next)?.lines ?? []).map((l) => blank(l.id)))
  }
  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!body || !order) return
    setBusy(true)
    try {
      await api.prcSubmitReceipt(farmId, {
        id, orderId, deliveredOn, deliveryNoteNo: noteNo.trim() || null, notes: notes.trim() || null, lines: body,
      })
      await onSaved()
    } catch (x) { onError(x) } finally { setBusy(false) }
  }

  return (
    <form className="form-grid" onSubmit={submit}>
      <label>{t(locale, 'prc.order')}
        <select required value={orderId} onChange={(e) => pick(e.target.value)}>
          <option value="">—</option>
          {orders.map((o) => <option key={o.id} value={o.id}>{o.orderCode} · {o.supplierName}</option>)}
        </select>
      </label>
      <label>{t(locale, 'prc.deliveredOn')}<input type="date" required value={deliveredOn} onChange={(e) => setDate(e.target.value)} /></label>
      <label>{t(locale, 'prc.deliveryNote')}<input maxLength={60} value={noteNo} onChange={(e) => setNoteNo(e.target.value)} /></label>
      {lines.map((line, i) => {
        const ordered = order?.lines.find((l) => l.id === line.orderLineId)
        if (!ordered) return null
        return (
          <fieldset key={i} className="space-y-2">
            <legend>{ordered.itemName} — {t(locale, 'prc.outstanding', { qty: `${fmtNum(ordered.outstandingQty, locale)} ${ordered.uomCode}` })}</legend>
            <label>{t(locale, 'prc.accepted')}<input inputMode="decimal" value={line.accepted} onChange={(e) => set(i, { accepted: e.target.value })} /></label>
            <label>{t(locale, 'prc.rejected')}<input inputMode="decimal" value={line.rejected} onChange={(e) => set(i, { rejected: e.target.value })} /></label>
            {amount(line.rejected) > 0 && (
              <label>{t(locale, 'prc.reason')}
                <select value={line.reason} onChange={(e) => set(i, { reason: e.target.value })}>
                  <option value="">—</option>
                  {REASONS.map((r) => <option key={r} value={r}>{t(locale, `prc.rejectReason.${r}`)}</option>)}
                </select>
              </label>
            )}
            <label>{t(locale, 'prc.lot')}<input maxLength={80} value={line.lot} onChange={(e) => set(i, { lot: e.target.value })} /></label>
            <label>{t(locale, 'prc.expires')}<input type="date" value={line.expires} onChange={(e) => set(i, { expires: e.target.value })} /></label>
            <label>{t(locale, 'prc.bin')}
              <select value={line.bin} onChange={(e) => set(i, { bin: e.target.value })}>
                <option value="">—</option>
                {bins.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
              </select>
            </label>
            <Button type="button" onClick={() => setLines([...lines.slice(0, i + 1), blank(line.orderLineId), ...lines.slice(i + 1)])}>
              {t(locale, 'prc.addLot')}
            </Button>
          </fieldset>
        )
      })}
      <label>{t(locale, 'prc.notes')}<input maxLength={1000} value={notes} onChange={(e) => setNotes(e.target.value)} /></label>
      <Button type="submit" variant="primary" disabled={busy || !body}>{t(locale, 'prc.save')}</Button>
    </form>
  )
}
