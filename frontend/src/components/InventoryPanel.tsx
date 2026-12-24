import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { atLeast } from '../lib/roles'
import { buildBody, CATEGORIES, CONSUMERS, FORMS, OPERATOR_ACTIONS, UNITS, type Action, type Field } from '../lib/inventory'
import type { Farm, InvBin, InvItem, InvLot, InvReservation, InvStock, InvWarehouse, ZoneSummary } from '../types/api'

interface Data {
  stock: InvStock[]
  items: InvItem[]
  warehouses: InvWarehouse[]
  bins: InvBin[]
  reservations: InvReservation[]
}
const EMPTY: Data = { stock: [], items: [], warehouses: [], bins: [], reservations: [] }
const message = (e: unknown) => (e instanceof Error ? e.message : String(e))

export function StockTable({ stock, locale, onPick }: { stock: InvStock[]; locale: Locale; onPick?: (itemId: string) => void }) {
  if (stock.length === 0) return <p>{t(locale, 'inv.noStock')}</p>
  return (
    <div className="bench-wrap">
      <table className="bench-table">
        <thead>
          <tr>{['item', 'onHand', 'expired', 'reserved', 'available'].map((k) => <th key={k}>{t(locale, `inv.${k}`)}</th>)}</tr>
        </thead>
        <tbody>
          {stock.map((s) => (
            <tr key={s.itemId}>
              <td>
                <button type="button" className="map-link-btn inv-item-btn" onClick={() => onPick?.(s.itemId)}>
                  {s.code} · {s.name}
                </button>
              </td>
              <td>{s.onHand} {s.uomCode}</td>
              <td className={s.expired > 0 ? 'inv-warn' : ''}>{s.expired}</td>
              <td>{s.reserved}</td>
              <td><strong>{s.available}</strong></td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

export default function InventoryPanel({ farms, zones, locale }: { farms: Farm[]; zones: ZoneSummary[]; locale: Locale }) {
  const [farmId, setFarmId] = useState('')
  const [data, setData] = useState<Data>(EMPTY)
  const [action, setAction] = useState<Action>('receipts')
  const [values, setValues] = useState<Record<string, string>>({})
  const [lots, setLots] = useState<InvLot[]>([])
  const [shown, setShown] = useState('')
  const [shownLots, setShownLots] = useState<InvLot[]>([])
  const [consumers, setConsumers] = useState<{ id: string; label: string }[]>([])
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState('')
  const [done, setDone] = useState('')
  const farm = farms.find((f) => f.id === (farmId || farms[0]?.id))
  const id = farm?.id ?? ''

  const reload = useCallback(async (farmId: string) => {
    const [stock, items, warehouses, bins, reservations] = await Promise.all([
      api.invStock(farmId), api.invItems(farmId), api.invWarehouses(farmId), api.invBins(farmId), api.invReservations(farmId),
    ])
    return { stock, items, warehouses, bins, reservations }
  }, [])

  // everything picked belongs to one farm, so a farm change clears it
  useEffect(() => {
    let current = true
    setData(EMPTY); setValues({}); setShown(''); setErr(''); setDone('')
    if (id) reload(id).then((d) => { if (current) setData(d) }).catch((e) => { if (current) setErr(message(e)) })
    return () => { current = false }
  }, [id, reload])

  const itemId = values.itemId ?? ''
  useEffect(() => {
    let current = true
    setLots([])
    if (id && itemId) api.invLots(id, itemId).then((l) => { if (current) setLots(l) }).catch(() => {})
    return () => { current = false }
  }, [id, itemId, data])

  useEffect(() => {
    let current = true
    setShownLots([])
    if (id && shown) api.invLots(id, shown).then((l) => { if (current) setShownLots(l) }).catch((e) => setErr(message(e)))
    return () => { current = false }
  }, [id, shown, data])

  const consumerType = values.referenceType ?? ''
  useEffect(() => {
    let current = true
    setConsumers([])
    if (!id || !consumerType) return
    if (consumerType === 'zone') {
      setConsumers(zones.filter((z) => z.farmId === id).map((z) => ({ id: z.id, label: `${z.code} · ${z.name}` })))
      return
    }
    api.labelRows(id, consumerType === 'herd' ? 'group' : 'work_order')
      .then((rows) => { if (current) setConsumers(rows.map((r) => ({ id: r.id, label: r.name ?? r.title ?? r.id }))) })
      .catch((e) => { if (current) setErr(message(e)) })
    return () => { current = false }
  }, [id, consumerType, zones])

  const actions = (Object.keys(FORMS) as Action[])
    .filter((a) => atLeast(farm?.role, 'supervisor') || OPERATOR_ACTIONS.includes(a))
  const active = actions.includes(action) ? action : actions[0]
  const body = buildBody(active, values)

  const run = async (call: () => Promise<unknown>) => {
    setBusy(true); setErr(''); setDone('')
    try {
      await call()
      setValues({})
      setDone(t(locale, 'inv.saved'))
      setData(await reload(id))
    } catch (e) { setErr(message(e)) } finally { setBusy(false) }
  }
  const submit = (e: FormEvent) => {
    e.preventDefault()
    if (body) void run(() => api.invPost(id, active, body))
  }
  const set = (key: string, value: string) => setValues((v) => ({
    ...v,
    [key]: value,
    ...(key === 'itemId' ? { lotId: '' } : {}),
    ...(key === 'referenceType' ? { referenceId: '' } : {}),
  }))

  const binName = (b: InvBin) => `${data.warehouses.find((w) => w.id === b.warehouseId)?.code ?? '?'} / ${b.code}`
  const itemName = (itemId: string) => {
    const i = data.items.find((x) => x.id === itemId)
    return i ? `${i.code} · ${i.name}` : itemId
  }
  const options = (f: Field): [string, string][] | null => {
    switch (f.kind) {
      case 'item': return data.items.map((i) => [i.id, `${i.code} · ${i.name} (${i.uomCode})`])
      case 'bin': return data.bins.map((b) => [b.id, binName(b)])
      case 'warehouse': return data.warehouses.map((w) => [w.id, `${w.code} · ${w.name}`])
      case 'lot': return lots.map((l) => [l.lotId, `${l.lotCode} (${l.onHand})`])
      case 'category': return CATEGORIES.map((c) => [c, t(locale, `inv.category.${c}`)])
      case 'unit': return UNITS.map((u) => [u, u])
      case 'consumerType': return CONSUMERS.map((c) => [c, t(locale, `inv.consumer.${c}`)])
      case 'consumer': return consumers.map((c) => [c.id, c.label])
      default: return null
    }
  }

  return (
    <section className="right">
      <h2>{t(locale, 'inv.heading')}</h2>
      <div className="label-controls">
        <label>{t(locale, 'gis.farm')}
          <select value={id} onChange={(e) => setFarmId(e.target.value)}>
            {farms.map((f) => <option key={f.id} value={f.id}>{f.name}</option>)}
          </select>
        </label>
      </div>
      {err && <div className="error">{err}</div>}
      <StockTable stock={data.stock} locale={locale} onPick={setShown} />
      {shown && (
        <div>
          <h3>{t(locale, 'inv.lots', { item: itemName(shown) })}</h3>
          <ul>
            {shownLots.map((l) => (
              <li key={l.lotId} className={l.expired ? 'inv-warn' : ''}>
                {l.lotCode}: {l.onHand}
                {l.expiresOn && ` · ${t(locale, l.expired ? 'inv.expiredOn' : 'inv.expiresOn', { date: l.expiresOn })}`}
              </li>
            ))}
          </ul>
        </div>
      )}

      <h3>{t(locale, 'inv.record')}</h3>
      <div className="tabs">
        {actions.map((a) => (
          <button key={a} type="button" className={a === active ? 'on' : ''} onClick={() => { setAction(a); setValues({}); setDone('') }}>
            {t(locale, `inv.action.${a}`)}
          </button>
        ))}
      </div>
      <form className="label-controls" onSubmit={submit}>
        {FORMS[active].map((f) => {
          const choices = options(f)
          return (
            <label key={f.key}>
              {t(locale, `inv.field.${f.key}`)}{f.optional && ` (${t(locale, 'common.optional')})`}
              {choices ? (
                <select value={values[f.key] ?? ''} onChange={(e) => set(f.key, e.target.value)}>
                  <option value="">{t(locale, 'common.none')}</option>
                  {choices.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
                </select>
              ) : (
                <input
                  type={f.kind === 'number' ? 'number' : f.kind === 'date' ? 'date' : 'text'}
                  step="any"
                  value={values[f.key] ?? ''}
                  onChange={(e) => set(f.key, e.target.value)}
                />
              )}
            </label>
          )
        })}
        <button type="submit" disabled={busy || !body}>{t(locale, busy ? 'common.saving' : 'common.save')}</button>
      </form>
      {done && <p>{done}</p>}

      {data.reservations.some((r) => r.status === 'active') && (
        <>
          <h3>{t(locale, 'inv.holds')}</h3>
          <ul>
            {data.reservations.filter((r) => r.status === 'active').map((r) => (
              <li key={r.id}>
                {itemName(r.itemId)}: {r.quantity - r.fulfilledQuantity} · {t(locale, `inv.consumer.${r.referenceType}`)}{' '}
                {atLeast(farm?.role, 'supervisor') && (
                  <button type="button" disabled={busy} onClick={() => void run(() => api.invRelease(id, r.id))}>
                    {t(locale, 'inv.release')}
                  </button>
                )}
              </li>
            ))}
          </ul>
        </>
      )}
    </section>
  )
}
