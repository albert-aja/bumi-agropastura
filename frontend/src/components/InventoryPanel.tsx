import { fmtDate, fmtNum } from '../lib/locale'
import { downloadCsv } from '../lib/csv'
import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { sendOnce, type Held } from '../lib/idempotency'
import { atLeast } from '../lib/roles'
import { buildBody, CATEGORIES, CONSUMERS, filterBinStock, FORMS, OPERATOR_ACTIONS, UNITS, type Action, type Field } from '../lib/inventory'
import type { CropProtectionProduct, Farm, InvBin, InvBinStock, InvItem, InvLot, InvReservation, InvStock, InvWarehouse, ZoneSummary } from '../types/api'
import { AlertTriangle, Boxes, Lock, Package, Plus, Warehouse } from 'lucide-react'
import InventoryCostSection from './InventoryCostSection'
import InventoryMovements from './InventoryMovements'
import MrpForecastPanel from './MrpForecastPanel'
import ProcurementTab, { type ProcurementView } from './procurement/ProcurementTab'
import StockCountReview from './inventory/StockCountReview'
import TransfersSection from './TransfersSection'
import { Button, Badge, EmptyState, KpiCard, Notice, PageHeader, Progress, SegmentedTabs, SlideOverDrawer, TableCard, useConfirm } from './ui'

interface Data {
  stock: InvStock[]
  items: InvItem[]
  warehouses: InvWarehouse[]
  bins: InvBin[]
  reservations: InvReservation[]
  binStock: InvBinStock[]
}
const EMPTY: Data = { stock: [], items: [], warehouses: [], bins: [], reservations: [], binStock: [] }
const message = (e: unknown) => (e instanceof Error ? e.message : String(e))
type InventoryView = 'stock' | 'movements' | 'bins' | 'transfers' | 'costs' | 'mrp' | 'purchasing' | 'counts'

export function StockTable({
  stock,
  locale,
  onPick,
  canEditThreshold = false,
  onEditThreshold,
}: {
  stock: InvStock[]
  locale: Locale
  onPick?: (itemId: string) => void
  canEditThreshold?: boolean
  onEditThreshold?: (itemId: string, next: number | null) => Promise<void>
}) {
  const [editingId, setEditingId] = useState<string | null>(null)
  const [draft, setDraft] = useState('')
  const [saving, setSaving] = useState(false)
  if (stock.length === 0) return <EmptyState icon={Package}>{t(locale, 'inv.noStock')}</EmptyState>
  return (
    <TableCard className="bench-table">
        <thead>
          <tr>
            {['item', 'onHand', 'expired', 'reserved', 'available', 'reorderThreshold', 'level'].map((k) => (
              <th key={k}>{t(locale, `inv.${k}`)}</th>
            ))}
          </tr>
        </thead>
        <tbody>
          {stock.map((s) => (
            <tr key={s.itemId}>
              <td>
                <button type="button" className="map-link-btn inv-item-btn" onClick={() => onPick?.(s.itemId)}>
                  {s.code} · {s.name}
                </button>
                {s.lowStock && (
                  <span className="ml-2"><Badge tone="warn">{t(locale, 'inv.lowStock')}</Badge></span>
                )}
              </td>
              <td>{fmtNum(s.onHand, locale)} {s.uomCode}</td>
              <td className={s.expired > 0 ? 'inv-warn' : ''}>{s.expired}</td>
              <td>{fmtNum(s.reserved, locale)}</td>
              <td><strong>{fmtNum(s.available, locale)}</strong></td>
              <td>
                {editingId === s.itemId && onEditThreshold ? (
                  <span className="flex gap-1 items-center">
                    <input
                      type="number"
                      min="0"
                      step="any"
                      className="w-20"
                      value={draft}
                      onChange={(e) => setDraft(e.target.value)}
                    />
                    <Button disabled={saving} onClick={async () => {
                      setSaving(true)
                      try {
                        const parsed = draft.trim() === '' ? null : Number(draft)
                        await onEditThreshold(s.itemId, parsed !== null && Number.isFinite(parsed) && parsed >= 0 ? parsed : null)
                        setEditingId(null)
                      } finally { setSaving(false) }
                    }}>{t(locale, 'common.save')}</Button>
                    <Button disabled={saving} onClick={() => setEditingId(null)}>{t(locale, 'common.cancel')}</Button>
                  </span>
                ) : (
                  <span className="flex gap-2 items-center">
                    {s.reorderThreshold == null ? '—' : `${fmtNum(s.reorderThreshold, locale)} ${s.uomCode}`}
                    {canEditThreshold && onEditThreshold && (
                      <Button variant="secondary" onClick={() => {
                        setEditingId(s.itemId)
                        setDraft(s.reorderThreshold == null ? '' : String(s.reorderThreshold))
                      }}>{t(locale, 'common.edit')}</Button>
                    )}
                  </span>
                )}
              </td>
              <td className="w-40"><Progress label={t(locale, 'inv.level')} tone={s.lowStock ? 'warn' : 'ok'} value={s.onHand > 0 ? s.available / s.onHand : null} /></td>
            </tr>
          ))}
        </tbody>
    </TableCard>
  )
}

export default function InventoryPanel({ farms, zones, locale, selectedItemId }: {
  farms: Farm[]; zones: ZoneSummary[]; locale: Locale; selectedItemId?: string
}) {
  const [ask, dialog] = useConfirm(locale)
  const [farmId, setFarmId] = useState('')
  const [data, setData] = useState<Data>(EMPTY)
  const [action, setAction] = useState<Action>('receipts')
  const [values, setValues] = useState<Record<string, string>>({})
  const [lots, setLots] = useState<InvLot[]>([])
  const [shown, setShown] = useState('')
  const [shownLots, setShownLots] = useState<InvLot[]>([])
  const [consumers, setConsumers] = useState<{ id: string; label: string }[]>([])
  const [cpProducts, setCpProducts] = useState<CropProtectionProduct[]>([])
  const [busy, setBusy] = useState(false)
  // unanswered sends, one per farm and action, because the server keeps keys per farm and endpoint
  const [held, setHeld] = useState<Record<string, Held | null>>({})
  const [err, setErr] = useState('')
  const [done, setDone] = useState('')
  const [entry, setEntry] = useState(false)
  const [holdLotId, setHoldLotId] = useState<string | null>(null)
  const [holdAction, setHoldAction] = useState<'hold' | 'release'>('hold')
  const [holdReason, setHoldReason] = useState('')
  const [holdBusy, setHoldBusy] = useState(false)
  const [query, setQuery] = useState('')
  const [category, setCategory] = useState('')
  const [inventoryView, setInventoryView] = useState<InventoryView>('stock')
  const [movementRefreshKey, setMovementRefreshKey] = useState(0)
  const [purchasingView, setPurchasingView] = useState<ProcurementView>('orders')
  const farm = farms.find((f) => f.id === (farmId || farms[0]?.id))
  const id = farm?.id ?? ''

  const reload = useCallback(async (farmId: string) => {
    const [stock, items, warehouses, bins, reservations, binStock] = await Promise.all([
      api.invStock(farmId), api.invItems(farmId), api.invWarehouses(farmId), api.invBins(farmId), api.invReservations(farmId),
      api.invBinStock(farmId),
    ])
    return { stock, items, warehouses, bins, reservations, binStock }
  }, [])

  // everything picked belongs to one farm, so a farm change clears it
  useEffect(() => {
    let current = true
    setData(EMPTY); setValues({}); setShown(''); setErr(''); setDone('')
    if (id) reload(id).then((d) => { if (current) setData(d) }).catch((e) => { if (current) setErr(message(e)) })
    return () => { current = false }
  }, [id, reload])

  useEffect(() => {
    let current = true
    setCpProducts([])
    const orgId = farm?.organizationId
    if (!orgId) return
    api.listCropProtectionProducts(orgId)
      .then((rows) => { if (current) setCpProducts(rows) })
      .catch(() => { /* optional lookup */ })
    return () => { current = false }
  }, [farm?.organizationId])

  const itemId = values.itemId ?? ''
  useEffect(() => {
    let current = true
    setLots([])
    if (id && itemId) api.invLots(id, itemId).then((l) => { if (current) setLots(l) })
      .catch((e) => { if (current) setErr(message(e)) })
    return () => { current = false }
  }, [id, itemId, data])

  useEffect(() => {
    let current = true
    setShownLots([])
    if (id && shown) api.invLots(id, shown).then((l) => { if (current) setShownLots(l) }).catch((e) => setErr(message(e)))
    return () => { current = false }
  }, [id, shown, data])

  useEffect(() => {
    if (selectedItemId && data.items.some((item) => item.id === selectedItemId)) setShown(selectedItemId)
  }, [data.items, selectedItemId])

  const consumerType = values.referenceType ?? ''
  useEffect(() => {
    let current = true
    setConsumers([])
    if (!id || !consumerType) return
    if (consumerType === 'zone') {
      setConsumers(zones.filter((z) => z.farmId === id).map((z) => ({ id: z.id, label: `${z.code} · ${z.name}` })))
      return
    }
    if (consumerType === 'equipment') {
      api.equipment(id)
        .then((rows) => { if (current) setConsumers(rows.map((r) => ({ id: r.id, label: `${r.code} · ${r.name}` }))) })
        .catch((e) => { if (current) setErr(message(e)) })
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
  const slot = `${id}/${active}`

  const run = async (call: () => Promise<unknown>) => {
    setBusy(true); setErr(''); setDone('')
    try {
      await call()
      setValues({})
      setDone(t(locale, 'inv.saved'))
      setData(await reload(id))
      setMovementRefreshKey((k) => k + 1)
    } catch (e) { setErr(message(e)) } finally { setBusy(false) }
  }
  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!body) return
    setBusy(true); setErr(''); setDone('')
    const { held: next, result } = await sendOnce(held[slot] ?? null, (key) => api.invPost(id, active, body, key))
    setHeld((h) => ({ ...h, [slot]: next }))
    if (result.kind === 'saved') { setValues({}); setDone(t(locale, 'inv.saved')) }
    else if ('error' in result) setErr(message(result.error))
    else setErr(t(locale, 'inv.alreadyRecorded'))
    // the stock table is how the user sees what was recorded; a failed refresh must not hide the message above
    try {
      if (result.kind !== 'refused') {
        setData(await reload(id))
        setMovementRefreshKey((k) => k + 1)
      }
    } catch (x) { if (result.kind === 'saved') setErr(message(x)) } finally { setBusy(false) }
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
      case 'lot': return lots.map((l) => [l.lotId, `${l.lotCode} (${fmtNum(l.onHand, locale)})`])
      case 'category': return CATEGORIES.map((c) => [c, t(locale, `inv.category.${c}`)])
      case 'unit': return UNITS.map((u) => [u, u])
      case 'consumerType': return CONSUMERS.map((c) => [c, t(locale, `inv.consumer.${c}`)])
      case 'consumer': return consumers.map((c) => [c.id, c.label])
      case 'cropProtectionProduct': return cpProducts.map((p) => [p.productId, `${p.name} (${p.activeIngredient})`])
      default: return null
    }
  }

  const needle = query.trim().toLowerCase()
  const visible = data.stock.filter((s) =>
    (!needle || `${s.code} ${s.name}`.toLowerCase().includes(needle)) &&
    (!category || data.items.find((i) => i.id === s.itemId)?.category === category))
  const visibleBins = filterBinStock(data.binStock, data.items, query, category)
  const canViewCosts = atLeast(farm?.role, 'manager')
  const canViewMrp = atLeast(farm?.role, 'supervisor')
  const activeView: InventoryView =
    (inventoryView === 'costs' && !canViewCosts) || ((inventoryView === 'mrp' || inventoryView === 'purchasing' || inventoryView === 'counts') && !canViewMrp)
      ? 'stock' : inventoryView
  const exportRows = activeView === 'stock' ? visible.map((row) => ({
    code: row.code, name: row.name, onHand: row.onHand, expired: row.expired, reserved: row.reserved, available: row.available, unit: row.uomCode,
  })) : visibleBins.map((row) => ({
    itemCode: row.itemCode, itemName: row.itemName, warehouse: row.warehouseName, bin: row.binCode, onHand: row.onHand, unit: row.uomCode,
  }))

  return (
    <section className="page">
      <PageHeader title={t(locale, 'inv.heading')} actions={
        <>
          {farms.length > 1 && (
            <label>{t(locale, 'gis.farm')}
              <select value={id} onChange={(e) => setFarmId(e.target.value)}>
                {farms.map((f) => <option key={f.id} value={f.id}>{f.name}</option>)}
              </select>
            </label>
          )}
          <Button variant="primary" icon={Plus} onClick={() => { setEntry(true); setDone('') }}>{t(locale, 'inv.newEntry')}</Button>
        </>
      } />
      {err && <Notice tone="error">{err}</Notice>}
      <div className="kpi-grid">
        <KpiCard icon={Boxes} label={t(locale, 'inv.kpiItems')} value={data.items.length} />
        <KpiCard icon={Warehouse} label={t(locale, 'inv.kpiPlaces')} value={`${data.warehouses.length} / ${data.bins.length}`} />
        <KpiCard icon={AlertTriangle} tone="warn" label={t(locale, 'inv.kpiExpired')} value={data.stock.filter((s) => s.expired > 0).length} />
        <KpiCard icon={Lock} label={t(locale, 'inv.kpiHolds')} value={data.reservations.filter((r) => r.status === 'active').length} />
      </div>
      <div className="mb-3 flex flex-wrap gap-2">
        <input type="search" aria-label={t(locale, 'ui.search')} placeholder={t(locale, 'inv.searchHint')} value={query} onChange={(e) => setQuery(e.target.value)} />
        <select aria-label={t(locale, 'inv.field.category')} value={category} onChange={(e) => setCategory(e.target.value)}>
          <option value="">{t(locale, 'ui.all')}</option>
          {CATEGORIES.map((c) => <option key={c} value={c}>{t(locale, `inv.category.${c}`)}</option>)}
        </select>
      </div>
      <div className="inventory-followups">
        <SegmentedTabs<InventoryView> label={t(locale, 'inv.heading')} value={activeView} onChange={setInventoryView}
          tabs={[
            { id: 'stock', label: t(locale, 'inv.stockSummary') },
            { id: 'movements', label: t(locale, 'inv.movements') },
            { id: 'bins', label: t(locale, 'inv.binStock') },
            { id: 'transfers', label: t(locale, 'inv.transfers') },
            ...(canViewCosts ? [{ id: 'costs' as const, label: t(locale, 'inv.costs') }] : []),
            ...(canViewMrp ? [{ id: 'mrp' as const, label: t(locale, 'inv.mrpTab') }] : []),
            ...(canViewMrp ? [{ id: 'purchasing' as const, label: t(locale, 'prc.tab') }] : []),
            ...(canViewMrp ? [{ id: 'counts' as const, label: t(locale, 'count.tab') }] : []),
          ]} />
        {activeView !== 'movements' && activeView !== 'costs' && activeView !== 'transfers' && activeView !== 'mrp' && activeView !== 'purchasing' && activeView !== 'counts' && (
          <Button className="mb-2" disabled={exportRows.length === 0} onClick={() => downloadCsv(`inventory-${activeView}.csv`, exportRows)}>
            {t(locale, 'inv.exportCsv')}
          </Button>
        )}
      </div>
      {activeView === 'stock' && (
        <StockTable
          stock={visible}
          locale={locale}
          onPick={setShown}
          canEditThreshold={atLeast(farm?.role, 'supervisor')}
          onEditThreshold={async (itemId, next) => {
            await run(() => api.invUpdateItemThreshold(id, itemId, next))
          }}
        />
      )}
      {activeView === 'movements' && (
        <InventoryMovements farmId={id} query={query} category={category} refreshKey={movementRefreshKey} locale={locale} />
      )}
      {activeView === 'bins' && (visibleBins.length === 0 ? <EmptyState>{t(locale, 'inv.noBinStock')}</EmptyState> : (
        <TableCard><thead><tr>{['item', 'warehouse', 'bin', 'onHand'].map((key) => <th key={key}>{t(locale, `inv.${key}`)}</th>)}</tr></thead>
          <tbody>{visibleBins.map((row) => <tr key={`${row.itemId}-${row.binId}`}><td>{row.itemCode} · {row.itemName}</td>
            <td>{row.warehouseName}</td><td>{row.binCode}</td><td>{fmtNum(row.onHand, locale)} {row.uomCode}</td></tr>)}</tbody>
        </TableCard>
      ))}
      {activeView === 'transfers' && (
        <TransfersSection farmId={id} timeZone={farm?.timezone} role={farm?.role} items={data.items} bins={data.bins} zones={zones}
          refreshKey={movementRefreshKey} onCreated={() => {
            setMovementRefreshKey((k) => k + 1)
            void reload(id).then(setData).catch((e) => setErr(message(e)))
          }} locale={locale} />
      )}
      {activeView === 'costs' && canViewCosts && (
        <InventoryCostSection farmId={id} timeZone={farm?.timezone} refreshKey={movementRefreshKey} locale={locale} />
      )}
      {activeView === 'mrp' && canViewMrp && (
        <>
          <Button className="mb-2" onClick={() => { setPurchasingView('requests'); setInventoryView('purchasing') }}>
            {t(locale, 'prc.toRequests')}
          </Button>
          <MrpForecastPanel farmId={id} canViewCost={canViewCosts} canEditMappings={canViewCosts} locale={locale} refreshKey={movementRefreshKey} />
        </>
      )}
      {activeView === 'counts' && canViewMrp && (
        <StockCountReview farmId={id} showCost={canViewCosts} locale={locale}
          onStockChanged={() => {
            setMovementRefreshKey((k) => k + 1)
            void reload(id).then(setData).catch((e) => setErr(message(e)))
          }} />
      )}
      {activeView === 'purchasing' && farm && canViewMrp && (
        <ProcurementTab farm={farm} initialView={purchasingView} items={data.items} bins={data.bins.map((b) => ({ id: b.id, name: binName(b) }))} locale={locale}
          onStockChanged={() => {
            setMovementRefreshKey((k) => k + 1)
            void reload(id).then(setData).catch((e) => setErr(message(e)))
          }} />
      )}
      {shown && (
        <LotListSection
          itemName={itemName(shown)}
          lots={shownLots}
          locale={locale}
          canHold={atLeast(farm?.role, 'supervisor')}
          activeLotId={holdLotId}
          activeAction={holdAction}
          reason={holdReason}
          busy={holdBusy}
          onStart={(lotId, nextAction) => { setHoldLotId(lotId); setHoldAction(nextAction); setHoldReason(''); setErr('') }}
          onCancel={() => { setHoldLotId(null); setHoldReason('') }}
          onReasonChange={setHoldReason}
          onSubmit={async () => {
            if (!id || !holdLotId) return
            if (!holdReason.trim()) { setErr(t(locale, 'inv.holdReasonRequired')); return }
            const code = shownLots.find((x) => x.lotId === holdLotId)?.lotCode ?? ''
            if (holdAction === 'release' && !(await ask(t(locale, 'ui.confirmReleaseHold', { name: code })))) return
            setHoldBusy(true); setErr('')
            try {
              const updated = holdAction === 'hold'
                ? await api.invHoldLot(id, holdLotId, holdReason.trim())
                : await api.invReleaseLot(id, holdLotId, holdReason.trim())
              setShownLots((prev) => prev.map((x) => (x.lotId === updated.lotId ? updated : x)))
              setHoldLotId(null); setHoldReason('')
              await reload(id).then(setData)
            } catch (e) { setErr(message(e)) }
            finally { setHoldBusy(false) }
          }}
        />
      )}

      {entry && (
      <SlideOverDrawer title={t(locale, 'inv.record')} closeLabel={t(locale, 'common.close')} onClose={() => setEntry(false)}>
      <SegmentedTabs label={t(locale, 'inv.record')} value={active} onChange={(a) => { setAction(a); setValues({}); setDone('') }}
        tabs={actions.map((a) => ({ id: a, label: t(locale, `inv.action.${a}`) }))} />
      <form className="form-grid mt-4" onSubmit={submit}>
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
        <Button type="submit" variant="primary" disabled={busy || !body}>{t(locale, busy ? 'common.saving' : 'common.save')}</Button>
      </form>
      {err && <Notice tone="error">{err}</Notice>}
      {held[slot] && (
        <Notice tone="warn">
          {t(locale, 'inv.unconfirmed')}{' '}
          <Button disabled={busy} onClick={() => { setHeld((h) => ({ ...h, [slot]: null })); setValues({}); setErr('') }}>
            {t(locale, 'inv.startNew')}
          </Button>
        </Notice>
      )}
      {done && <p className="text-ok" role="status">{done}</p>}
      </SlideOverDrawer>
      )}

      {data.reservations.some((r) => r.status === 'active') && (
        <>
          <h3>{t(locale, 'inv.holds')}</h3>
          <ul>
            {data.reservations.filter((r) => r.status === 'active').map((r) => (
              <li key={r.id}>
                {itemName(r.itemId)}: {r.quantity - r.fulfilledQuantity} · {t(locale, `inv.consumer.${r.referenceType}`)}{' '}
                {atLeast(farm?.role, 'supervisor') && (
                  <Button disabled={busy} onClick={async () => {
                    if (await ask(t(locale, 'ui.confirmReleaseHold', { name: itemName(r.itemId) }))) await run(() => api.invRelease(id, r.id))
                  }}>
                    {t(locale, 'inv.release')}
                  </Button>
                )}
              </li>
            ))}
          </ul>
        </>
      )}
      {dialog}
    </section>
  )
}

export function LotListSection({
  itemName,
  lots,
  locale,
  canHold,
  activeLotId,
  activeAction,
  reason,
  busy,
  onStart,
  onCancel,
  onReasonChange,
  onSubmit,
}: {
  itemName: string
  lots: InvLot[]
  locale: Locale
  canHold: boolean
  activeLotId?: string | null
  activeAction?: 'hold' | 'release'
  reason?: string
  busy?: boolean
  onStart?: (lotId: string, action: 'hold' | 'release') => void
  onCancel?: () => void
  onReasonChange?: (v: string) => void
  onSubmit?: () => void
}) {
  return (
    <div>
      <h3>{t(locale, 'inv.lots', { item: itemName })}</h3>
      <ul className="lot-list">
        {lots.map((l) => (
          <li key={l.lotId} className={l.expired || l.blocked ? 'lot-tag inv-warn' : 'lot-tag'}>
            <span>
              {l.lotCode}: {fmtNum(l.onHand, locale)}
              {l.unitCostIdr !== null && ` · ${fmtNum(l.unitCostIdr, locale)} ${l.currency ?? 'IDR'}`}
              {l.expiresOn && ` · ${t(locale, l.expired ? 'inv.expiredOn' : 'inv.expiresOn', { date: fmtDate(l.expiresOn, locale) })}`}
              {l.blocked && ` · ${t(locale,
                l.blockReason === 'trace_lot'
                  ? 'inv.heldTrace'
                  : l.blockReason === 'RETRO_PHI_HOLD' || l.blockReason === 'PHI_HOLD'
                    ? 'inv.heldPhi'
                    : 'inv.heldManual',
              )}`}
            </span>
            {canHold && activeLotId !== l.lotId && (
              <span className="flex gap-1 mt-1">
                {!l.blocked && (
                  <Button variant="secondary" disabled={busy} onClick={() => onStart?.(l.lotId, 'hold')}>
                    {t(locale, 'inv.holdLot')}
                  </Button>
                )}
                {l.blockReason === 'manual' && (
                  <Button variant="secondary" disabled={busy} onClick={() => onStart?.(l.lotId, 'release')}>
                    {t(locale, 'inv.releaseLot')}
                  </Button>
                )}
              </span>
            )}
            {canHold && activeLotId === l.lotId && (
              <div className="flex gap-1 mt-1">
                <input
                  type="text"
                  placeholder={t(locale, 'inv.holdReason')}
                  value={reason ?? ''}
                  onChange={(e) => onReasonChange?.(e.target.value)}
                />
                <Button variant="secondary" disabled={busy} onClick={() => onSubmit?.()}>
                  {t(locale, activeAction === 'release' ? 'inv.releaseLot' : 'inv.holdLot')}
                </Button>
                <Button variant="secondary" disabled={busy} onClick={() => onCancel?.()}>
                  {t(locale, 'common.cancel')}
                </Button>
              </div>
            )}
          </li>
        ))}
      </ul>
    </div>
  )
}
