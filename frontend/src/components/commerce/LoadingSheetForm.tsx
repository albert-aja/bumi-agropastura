import { useState, type FormEvent } from 'react'
import { t, type Locale } from '../../i18n'
import { fmtNum } from '../../lib/locale'
import type { DispatchableLot, DispatchableTrip, LoadingSheet, Order } from '../../types/api'
import { Button, Card } from '../ui'

export interface LoadingSheetBody {
  id: string
  orderId: string
  tripId: string | null
  vehiclePlate: string | null
  driverName: string | null
  sealNumber: string | null
  lines: Record<string, unknown>[]
}

const numberOrNull = (text: string) => (text.trim() === '' ? null : Number(text))

/** Only confirmed and partly delivered sales orders ship. */
export const isShippable = (o: Order) => o.direction === 'sale' && (o.status === 'confirmed' || o.status === 'partial')

export default function LoadingSheetForm({
  locale, busy, orders, lots, trips, initial, onSubmit,
}: {
  locale: Locale
  busy: boolean
  orders: Order[]
  lots: DispatchableLot[]
  trips: DispatchableTrip[]
  initial?: LoadingSheet
  onSubmit: (body: LoadingSheetBody) => void
}) {
  const [id] = useState(() => initial?.id ?? crypto.randomUUID())
  const [orderId, setOrderId] = useState(initial?.orderId ?? '')
  const [tripId, setTripId] = useState(initial?.tripId ?? '')
  const [plate, setPlate] = useState(initial?.vehiclePlate ?? '')
  const [driver, setDriver] = useState(initial?.driverName ?? '')
  const [seal, setSeal] = useState(initial?.sealNumber ?? '')
  const [picked, setPicked] = useState<Record<string, { packages: string; weight: string }>>(() =>
    Object.fromEntries((initial?.lines ?? []).filter((l) => l.traceLotId).map((l) =>
      [l.traceLotId as string, { packages: l.packageCount?.toString() ?? '', weight: l.weightKg?.toString() ?? '' }])))

  const trip = trips.find((x) => x.id === tripId)
  const heads = trip?.heads ?? []
  const ready = orderId !== '' && (Object.keys(picked).length > 0 || heads.length > 0)

  const toggle = (lotId: string) => setPicked((old) => {
    const next = { ...old }
    if (next[lotId]) delete next[lotId]
    else next[lotId] = { packages: '', weight: '' }
    return next
  })
  const set = (lotId: string, field: 'packages' | 'weight', value: string) =>
    setPicked((old) => ({ ...old, [lotId]: { ...old[lotId], [field]: value } }))

  const submit = (e: FormEvent) => {
    e.preventDefault()
    if (!ready) return
    const lotLines = lots.filter((l) => picked[l.id]).map((l) => ({
      traceLotId: l.id, quantity: l.quantity, uomCode: l.uomCode,
      packageCount: numberOrNull(picked[l.id].packages), weightKg: numberOrNull(picked[l.id].weight),
    }))
    onSubmit({
      id, orderId, tripId: tripId || null, vehiclePlate: plate || null, driverName: driver || null,
      sealNumber: seal || null,
      lines: [...lotLines, ...heads.map((h) => ({ groupId: h.groupId, headCount: h.heads }))],
    })
  }

  return (
    <Card className="mb-4">
      <form className="stack" onSubmit={submit}>
        <div className="form-row">
          <select aria-label={t(locale, 'dsp.order')} value={orderId} onChange={(e) => setOrderId(e.target.value)} required disabled={!!initial}>
            <option value="">{t(locale, 'dsp.order')}</option>
            {orders.filter(isShippable).map((o) => <option key={o.id} value={o.id}>{o.orderCode} · {o.counterpartyName}</option>)}
          </select>
          {trips.length > 0 && (
            <select aria-label={t(locale, 'dsp.trip')} value={tripId} onChange={(e) => setTripId(e.target.value)}>
              <option value="">{t(locale, 'dsp.noTrip')}</option>
              {trips.map((x) => <option key={x.id} value={x.id}>{x.code} · {x.heads.map((h) => `${h.groupCode} ${h.heads}`).join(', ')}</option>)}
            </select>
          )}
          <input placeholder={t(locale, 'dsp.plate')} value={plate} onChange={(e) => setPlate(e.target.value)} />
          <input placeholder={t(locale, 'dsp.driver')} value={driver} onChange={(e) => setDriver(e.target.value)} />
          <input placeholder={t(locale, 'dsp.seal')} value={seal} onChange={(e) => setSeal(e.target.value)} />
        </div>
        <fieldset>
          <legend>{t(locale, 'dsp.lots')}</legend>
          {lots.length === 0 && <p>{t(locale, 'com.empty')}</p>}
          {lots.map((l) => (
            <div key={l.id} className="form-row">
              <label>
                <input type="checkbox" checked={!!picked[l.id]} disabled={l.heldReason !== null} onChange={() => toggle(l.id)} />
                {' '}{l.lotCode} · {fmtNum(l.quantity, locale, 2)} {l.uomCode}{l.originLabel ? ` · ${l.originLabel}` : ''}
                {l.heldReason !== null && <strong> [{t(locale, 'com.lotHeld')}: {l.heldReason}]</strong>}
              </label>
              {picked[l.id] && (
                <>
                  <input type="number" min="0" step="1" placeholder={t(locale, 'dsp.packages')} value={picked[l.id].packages} onChange={(e) => set(l.id, 'packages', e.target.value)} />
                  <input type="number" min="0" step="any" placeholder={t(locale, 'com.weightKg')} value={picked[l.id].weight} onChange={(e) => set(l.id, 'weight', e.target.value)} />
                </>
              )}
            </div>
          ))}
        </fieldset>
        <Button type="submit" disabled={busy || !ready}>{t(locale, initial ? 'dsp.saveSheet' : 'dsp.newSheet')}</Button>
      </form>
    </Card>
  )
}
