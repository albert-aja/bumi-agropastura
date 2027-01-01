import { useMemo, useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtDate, fmtNum } from '../../lib/locale'
import type { Order, WeighbridgeTicket } from '../../types/api'
import { Button, Card, EmptyState, SectionHeader, TableCard } from '../ui'
import { msgOf } from './commerceMath'
import type { CommerceForms } from './formContext'

export function WeighbridgeTables({ locale, tickets }: { locale: Locale; tickets: WeighbridgeTicket[] }) {
  return (
    <div className="stack">
      <SectionHeader title={t(locale, 'com.tickets')} />
      {tickets.length === 0 ? (
        <EmptyState>{t(locale, 'com.empty')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'com.ticket')}</th>
              <th>{t(locale, 'com.order')}</th>
              <th>{t(locale, 'com.plate')}</th>
              <th>{t(locale, 'com.grossKg')}</th>
              <th>{t(locale, 'com.tareKg')}</th>
              <th>{t(locale, 'com.netKg')}</th>
              <th>{t(locale, 'com.deductionKg')}</th>
              <th>{t(locale, 'com.payableKg')}</th>
              <th>{t(locale, 'com.weighedAt')}</th>
            </tr>
          </thead>
          <tbody>
            {tickets.map((tk) => (
              <tr key={tk.id}>
                <td><strong>{tk.ticketNo}</strong></td>
                <td>{tk.orderCode ?? '—'}</td>
                <td>{tk.vehiclePlate}{tk.driverName ? ` · ${tk.driverName}` : ''}</td>
                <td>{fmtNum(tk.grossKg, locale, 1)}</td>
                <td>{fmtNum(tk.tareKg, locale, 1)}</td>
                <td>{fmtNum(tk.netKg, locale, 1)}</td>
                <td>{fmtNum(tk.deductionKg, locale, 1)}</td>
                <td><strong>{fmtNum(tk.payableKg, locale, 1)}</strong></td>
                <td>{fmtDate(tk.weighedAt.slice(0, 10), locale)}</td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}
    </div>
  )
}

/** The ticket form. Stays mounted while another tab shows, so what was typed is kept. */
export default function WeighbridgeTab({ active, forms, orders }: { active: boolean; forms: CommerceForms; orders: Order[] }) {
  const { farm, locale, toast, busy, setBusy, keyFor, clearKey, setError, load } = forms

  const [tkNo, setTkNo] = useState('')
  const [tkOrderId, setTkOrderId] = useState('')
  const [tkOrderSearch, setTkOrderSearch] = useState('')
  const [tkPlate, setTkPlate] = useState('')
  const [tkGross, setTkGross] = useState('')
  const [tkTare, setTkTare] = useState('')
  const [tkDed, setTkDed] = useState('0')

  const filteredTkOrders = useMemo(() => {
    const q = tkOrderSearch.trim().toLowerCase()
    if (!q) return orders
    return orders.filter((o) => `${o.orderCode} ${o.counterpartyName}`.toLowerCase().includes(q))
  }, [orders, tkOrderSearch])

  const submitTicket = async (e: FormEvent) => {
    e.preventDefault()
    if (busy) return
    const body = {
      ticketNo: tkNo,
      orderId: tkOrderId || null,
      vehiclePlate: tkPlate,
      grossKg: Number(tkGross),
      tareKg: Number(tkTare),
      deductionKg: Number(tkDed || '0'),
    }
    setBusy(true)
    try {
      await api.createCommerceWeighbridgeTicket(farm.id, {
        ...body,
        weighedAt: new Date().toISOString(),
      }, keyFor('ticket', body))
      clearKey('ticket')
      setTkNo(''); setTkOrderId(''); setTkPlate(''); setTkGross(''); setTkTare(''); setTkDed('0')
      toast.success(t(locale, 'com.toast.created'))
      await load()
    } catch (err) {
      const m = msgOf(err)
      setError(m)
      toast.error(m)
    } finally {
      setBusy(false)
    }
  }

  if (!active) return null

  return (
    <Card className="mb-4">
      <form className="grid gap-2 md:grid-cols-4" onSubmit={(e) => void submitTicket(e)}>
        <input placeholder={t(locale, 'com.ticket')} value={tkNo} onChange={(e) => setTkNo(e.target.value)} required />
        <input
          type="search"
          placeholder={t(locale, 'com.searchOrder')}
          value={tkOrderSearch}
          onChange={(e) => setTkOrderSearch(e.target.value)}
        />
        <select value={tkOrderId} onChange={(e) => setTkOrderId(e.target.value)} className="md:col-span-2">
          <option value="">{t(locale, 'com.optionalOrder')}</option>
          {filteredTkOrders.map((o) => <option key={o.id} value={o.id}>{o.orderCode} · {o.counterpartyName}</option>)}
        </select>
        <input placeholder={t(locale, 'com.plate')} value={tkPlate} onChange={(e) => setTkPlate(e.target.value)} required />
        <input className="tabular-nums" type="number" step="0.01" min="0.01" placeholder={t(locale, 'com.grossKg')} value={tkGross} onChange={(e) => setTkGross(e.target.value)} required />
        <input className="tabular-nums" type="number" step="0.01" min="0" placeholder={t(locale, 'com.tareKg')} value={tkTare} onChange={(e) => setTkTare(e.target.value)} required />
        <input className="tabular-nums" type="number" step="0.01" min="0" placeholder={t(locale, 'com.deductionKg')} value={tkDed} onChange={(e) => setTkDed(e.target.value)} />
        <div>
          <Button type="submit">{t(locale, 'com.addTicket')}</Button>
        </div>
      </form>
    </Card>
  )
}
