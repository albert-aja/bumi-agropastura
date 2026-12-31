import { fmtDate, fmtNum } from '../lib/locale'
import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { FERT, NEXT_STATES, reserveBody, reserveReady, type FertAction } from '../lib/fertilizer'
import { usableLots } from '../lib/manure'
import { atLeast } from '../lib/roles'
import type { ManureLot, Farm, FertAvailability, FertBatch, FertDispatch, BlockHold, NutrientCredit } from '../types/api'
import { Button, Card, EmptyState, Notice, SegmentedTabs, TableCard, useConfirm } from './ui'
import ApiForm, { type Choices } from './ApiForm'
import NutrientPanel from './NutrientPanel'
import { SprayAdvisory } from './WeatherForecastCard'

interface Hold { id: string; batchId: string; internal: boolean; label: string }
type Options = [string, string][]

const message = (e: unknown) => (e instanceof Error ? e.message : String(e))

export default function FertilizerPanel({ farms, locale }: { farms: Farm[]; locale: Locale }) {
  const [ask, dialog] = useConfirm(locale)
  const num = (n: number | null) => fmtNum(n, locale)
  const [farmId, setFarmId] = useState('')
  const [action, setAction] = useState<FertAction>('batch')
  const [batches, setBatches] = useState<FertBatch[]>([])
  const [credits, setCredits] = useState<NutrientCredit[]>([])
  const [offers, setOffers] = useState<FertAvailability[] | null>(null)
  const [dispatches, setDispatches] = useState<FertDispatch[]>([])
  const [blocks, setBlocks] = useState<Options>([])
  const [zones, setZones] = useState<Options>([])
  const [lots, setLots] = useState<{ farmId: string; rows: ManureLot[] }>({ farmId: '', rows: [] })
  // the API lists neither SKUs nor holds, so those made here are remembered until the page is reloaded
  const [newSkus, setNewSkus] = useState<Options>([])
  const [holds, setHolds] = useState<(Hold & { farmId: string })[]>([])
  const [blockHolds, setBlockHolds] = useState<BlockHold[]>([])
  const [picked, setPicked] = useState<Record<string, string>>({})
  const [note, setNote] = useState('')
  const [reload, setReload] = useState(0)
  const [err, setErr] = useState('')
  const farm = farms.find((f) => f.id === (farmId || farms[0]?.id))
  const id = farm?.id ?? ''
  const actions = (Object.keys(FERT) as FertAction[]).filter((a) => atLeast(farm?.role, FERT[a].role))
  const active = actions.includes(action) ? action : actions[0]

  useEffect(() => { setBatches([]); setCredits([]); setOffers(null); setDispatches([]); setBlocks([]); setZones([]); setNewSkus([]); setBlockHolds([]); setNote('') }, [id])
  useEffect(() => {
    if (!id) return
    let current = true
    setErr('')
    const fail = (e: unknown) => { if (current) setErr(message(e)) }
    api.fertBatches(id).then((b) => { if (current) setBatches(b) }).catch(fail)
    api.fertHolds(id).then((h) => { if (current) setBlockHolds(h) }).catch(fail)
    api.nutrientCredits(id).then((c) => { if (current) setCredits(c) }).catch(fail)
    // refused for roles or organisations without commerce; the rest of the page still works
    api.fertAvailability(id).then((o) => { if (current) setOffers(o) }).catch(() => { if (current) setOffers(null) })
    api.fertDispatches(id).then((d) => { if (current) setDispatches(d) }).catch((e) => { if (current) { setDispatches([]); setErr(message(e)) } })
    // refused without the livestock module; batches then work without the lot picker
    api.manureLots(id, true).then((rows) => { if (current) setLots({ farmId: id, rows }) })
      .catch(() => { if (current) setLots({ farmId: id, rows: [] }) })
    api.gisFeatures(id, { subjectType: 'block' }).then((fc) => {
      if (current) setBlocks(fc.features.map((f): [string, string] => [f.id ?? '', `${f.properties.code} · ${f.properties.name}`]))
    }).catch(() => {})
    api.gisFeatures(id, { subjectType: 'zone' }).then((fc) => {
      if (current) setZones(fc.features.map((f): [string, string] => [f.id ?? '', `${f.properties.code} · ${f.properties.name}`]))
    }).catch(() => {})
    return () => { current = false }
  }, [id, reload])

  const batchName = (batch: string) => batches.find((b) => b.id === batch)?.batchCode ?? batch
  const blockName = (block: string) => blocks.find(([b]) => b === block)?.[1] ?? block
  const skus = new Map<string, string>([
    ...(offers ?? []).flatMap((o): Options => (o.skuId ? [[o.skuId, o.skuCode ?? o.skuId]] : [])),
    ...newSkus,
  ])
  // block holds come from the server; sale holds have no list, so those made here are remembered
  const myHolds = [
    ...blockHolds.map((h) => ({
      id: h.id, batchId: h.batchId, internal: true,
      label: `${h.batchCode} · ${fmtNum(h.outstanding, locale)} ${h.uomCode} · ${blockName(h.blockId)}`,
    })),
    ...holds.filter((h) => h.farmId === id && !h.internal),
  ]
  const current = batches.find((b) => b.id === picked.batchId)
  const choices: Choices = {
    batchId: batches.filter((b) => b.disposition !== 'DEPLETED')
      .map((b) => [b.id, `${b.batchCode} · ${t(locale, `opt.disposition.${b.disposition}`)}`]),
    to: (NEXT_STATES[current?.disposition ?? ''] ?? []).map((s) => [s, t(locale, `opt.disposition.${s}`)]),
    blockId: blocks,
    sourceTraceLotId: usableLots(lots.farmId === id ? lots.rows : [])
      .map((l) => [l.traceLotId, `${l.lotCode} · ${num(l.onHand)} ${l.uomCode}`]),
    skuId: [...skus],
    uomCode: [['kg', 'kg'], ['L', 'L']],
    reservationId: active === 'dispatch'
      ? myHolds.filter((h) => !h.internal).map((h) => [h.id, h.label])
      : myHolds.filter((h) => h.internal && h.batchId === picked.batchId).map((h) => [h.id, h.label]),
  }

  const submit = async (body: Record<string, unknown>, key: string) => {
    if (active === 'batch') await api.fertCreateBatch(id, body)
    if (active === 'qa') await api.fertQaLog(id, String(body.batchId), { ...body, batchId: undefined })
    if (active === 'disposition') await api.fertDisposition(id, String(body.batchId), { ...body, batchId: undefined })
    if (active === 'transfer') {
      const r = await api.fertTransfer(id, body, key)
      setHolds((all) => all.filter((h) => h.id !== body.reservationId))
      setNote(t(locale, 'fert.transferred', { cost: num(r.totalCost), n: num(r.estimatedNKg), p: num(r.estimatedPKg), k: num(r.estimatedKKg) }))
    }
    if (active === 'sku') {
      const made = await api.fertCreateSku(id, body)
      setNewSkus((all) => [...all, [made.id, String(body.code)]])
    }
    if (active === 'packing') {
      const r = await api.fertPack(id, body)
      setNote(t(locale, 'fert.packed', { bulk: num(r.bulkConsumed), loss: num(r.lossQuantity), cost: num(r.unitCostPerPack) }))
    }
    if (active === 'reserve') {
      const sent = reserveBody(body as Parameters<typeof reserveBody>[0])
      const r = await api.fertReserve(id, sent)
      const amount = sent.skuId ? `${sent.packs} × ${skus.get(String(sent.skuId)) ?? ''}` : String(sent.quantity)
      setHolds((all) => [...all, {
        id: r.id, farmId: id, batchId: String(sent.batchId), internal: sent.type === 'internal_block',
        label: `${batchName(String(sent.batchId))} · ${amount} · ${sent.customerRef ?? blockName(String(sent.blockId))}`,
      }])
      setNote(t(locale, 'fert.held', { cost: num(r.landedUnitCost) }))
    }
    if (active === 'dispatch') {
      const { reservationId, ...rest } = body
      const r = await api.fertDispatch(id, String(reservationId), rest, key)
      setHolds((all) => all.filter((h) => h.id !== reservationId))
      setNote(t(locale, 'fert.dispatched', { qty: num(r.quantity), rev: num(r.revenue), cog: num(r.costOfGoods) }))
    }
    setReload((n) => n + 1)
  }

  const release = async (hold: string) => {
    if (!(await ask(t(locale, 'fert.confirmRelease')))) return
    setErr('')
    try {
      await api.fertRelease(id, hold)
      setHolds((all) => all.filter((h) => h.id !== hold))
      setReload((n) => n + 1)
    } catch (e) {
      setErr(message(e))
    }
  }

  const confirmCreditUnit = async (creditId: string, unit: 'element' | 'oxide') => {
    setErr('')
    try {
      await api.nutrientConfirmCreditPkUnit(id, creditId, unit)
      setReload((n) => n + 1)
    } catch (e) {
      setErr(message(e))
    }
  }
  const head = (keys: string[]) => <thead><tr>{keys.map((k) => <th key={k}>{t(locale, `fert.col.${k}`)}</th>)}</tr></thead>

  return (
    <section className="page">
      <h2>{t(locale, 'fert.heading')}</h2>
      {farm && <SprayAdvisory farmId={id} timeZone={farm.timezone} locale={locale} />}
      <div className="mb-3 flex flex-wrap items-end gap-3">
        {farms.length > 1 && <label>{t(locale, 'gis.farm')}
          <select value={id} onChange={(e) => { setFarmId(e.target.value); setPicked({}) }}>
            {farms.map((f) => <option key={f.id} value={f.id}>{f.name}</option>)}
          </select>
        </label>}
      </div>
      {err && <Notice tone="error">{err}</Notice>}

      <h3>{t(locale, 'fert.batches')}</h3>
      {batches.length === 0 ? <EmptyState>{t(locale, 'fert.none')}</EmptyState> : (
        <TableCard className="bench-table">
          {head(['batch', 'state', 'onHand', 'heldFarm', 'heldSale', 'available', 'unitCost', 'yield', 'npk', 'expires'])}
          <tbody>
            {batches.map((b) => (
              <tr key={b.id}>
                <td>{b.batchCode} · {t(locale, `opt.form.${b.form}`)}</td>
                <td>{t(locale, `opt.disposition.${b.disposition}`)}</td>
                <td>{num(b.onHandBulk)} {b.uomCode}</td>
                <td>{num(b.reservedInternal)}</td>
                <td>{num(b.reservedCommercial)}</td>
                <td>{num(b.availableBulk)}</td>
                <td>{num(b.unitCost)}</td>
                <td>{num(b.yieldPct)}</td>
                <td>{num(b.estimatedNPct)} / {num(b.estimatedPPct)} / {num(b.estimatedKPct)} · {t(locale, `opt.pkUnit.${b.pkUnit ?? 'unknown'}`)}</td>
                <td>{fmtDate(b.expiresOn, locale)}</td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}

      {active && (
        <>
          <h3>{t(locale, 'fert.actions')}</h3>
          <SegmentedTabs label={t(locale, 'fert.heading')} value={active} onChange={(a) => { setAction(a); setPicked({}); setNote('') }}
            tabs={actions.map((a) => ({ id: a, label: t(locale, `fert.action.${a}`) }))} />
          <p className="muted my-3">{t(locale, `fert.help.${active}`)}</p>
          <Card className="mb-4">
          <ApiForm
            key={`${id}:${active}`}
            prefix="fert.field"
            fields={FERT[active].fields}
            lines={FERT[active].lines}
            choices={choices}
            locale={locale}
            ready={active === 'reserve' ? reserveReady : undefined}
            onValues={(v) => { setPicked(v); if (Object.keys(v).length) setNote('') }}
            onSubmit={submit}
          />
          </Card>
          {note && <p>{note}</p>}
        </>
      )}

      {myHolds.length > 0 && (
        <>
          <h3>{t(locale, 'fert.holds')}</h3>
          <p className="muted">{t(locale, 'fert.holdsNote')}</p>
          <ul>
            {myHolds.map((h) => (
              <li key={h.id}>{h.label} <Button onClick={() => void release(h.id)}>{t(locale, 'fert.release')}</Button></li>
            ))}
          </ul>
        </>
      )}

      {offers && offers.length > 0 && (
        <>
          <h3>{t(locale, 'fert.forSale')}</h3>
          <TableCard className="bench-table">
            {head(['batch', 'pack', 'available', 'unitCost', 'expires', 'certificate', 'labNpk'])}
            <tbody>
              {offers.map((o) => (
                <tr key={`${o.batchId}:${o.skuId ?? ''}`}>
                  <td>{o.batchCode}</td>
                  <td>{o.skuCode ?? t(locale, 'opt.packType.bulk')}</td>
                  <td>{o.availablePacks ?? `${num(o.availableBulk)} ${o.uomCode}`}</td>
                  <td>{num(o.unitCost)}</td>
                  <td>{fmtDate(o.expiresOn, locale)}</td>
                  <td>{o.labCertificateRef ?? '—'}</td>
                  <td>{num(o.labNPct)} / {num(o.labPPct)} / {num(o.labKPct)}</td>
                </tr>
              ))}
            </tbody>
          </TableCard>
        </>
      )}

      {dispatches.length > 0 && (
        <>
          <h3>{t(locale, 'fert.dispatches')}</h3>
          <TableCard className="bench-table">
            {head(['date', 'batch', 'qty', 'unitPrice', 'revenue', 'cog', 'freight', 'docRef'])}
            <tbody>
              {dispatches.map((d) => (
                <tr key={d.id}>
                  <td>{fmtDate(d.dispatchDate, locale)}</td>
                  <td>{batchName(d.batchId)}</td>
                  <td>{d.packs != null ? `${d.packs} × ` : ''}{num(d.quantity)}</td>
                  <td>{num(d.unitPrice)}</td>
                  <td>{num(d.revenue)} {d.currency}</td>
                  <td>{num(d.costOfGoods)}</td>
                  <td>{num(d.freightCost)}</td>
                  <td>{d.documentRef ?? '—'}</td>
                </tr>
              ))}
            </tbody>
          </TableCard>
        </>
      )}

      {credits.length > 0 && (
        <>
          <h3>{t(locale, 'fert.credits')}</h3>
          <TableCard className="bench-table">
            {head(['date', 'block', 'batch', 'npkKg', 'basis'])}
            <tbody>
              {credits.map((c, i) => (
                <tr key={i}>
                  <td>{fmtDate(c.creditDate, locale)}</td>
                  <td>{blockName(c.blockId)}</td>
                  <td>{c.batchId ? batchName(c.batchId) : t(locale, 'fert.creditManure')}</td>
                  <td>
                    {num(c.estimatedNKg)} / {num(c.estimatedPKg)} / {num(c.estimatedKKg)} · {t(locale, `opt.pkUnit.${c.pkUnit ?? 'unknown'}`)}
                    {!c.pkUnit && atLeast(farm?.role, 'supervisor') && (
                      <div className="flex flex-wrap gap-1 mt-1">
                        <Button onClick={() => void confirmCreditUnit(c.id, 'element')}>{t(locale, 'nutrient.confirmUnit.element')}</Button>
                        <Button onClick={() => void confirmCreditUnit(c.id, 'oxide')}>{t(locale, 'nutrient.confirmUnit.oxide')}</Button>
                      </div>
                    )}
                  </td>
                  <td>{c.basis}</td>
                </tr>
              ))}
            </tbody>
          </TableCard>
        </>
      )}

      {farm && <NutrientPanel farm={farm} blocks={blocks} zones={zones} locale={locale} reload={reload} />}
      {dialog}
    </section>
  )
}
