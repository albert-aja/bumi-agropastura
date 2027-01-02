import { ReferencePriceCard } from './ReferencePriceCard'
import { useCallback, useEffect, useMemo, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { createLatest } from '../lib/loads'
import { fmtDate, fmtNum } from '../lib/locale'
import { ageText, sinceHarvest } from '../lib/sinceHarvest'
import { formatGap, REASONS, reasonText, tripStatus, type Reason } from '../lib/harvest'
import { canSeePayment, GRADING_REASONS, gradingDifference, type GradingReason } from '../lib/delivery'
import { t, type Locale } from '../i18n'
import type {
  CareCue,
  BunchWeight,
  Farm,
  HarvestAdvisories,
  HarvestBlock,
  HarvestMill,
  HarvestReconciliation,
  HarvestReportRow,
  HarvestTrip,
  MillComparison,
  PalmHarvestEntry,
  SettlementMatch,
  TripHistory,
  ZoneSummary,
} from '../types/api'
import DeliveryPanel from './DeliveryPanel'
import { HarvestEnhancementsSection } from './harvest/HarvestEnhancementsSection'
import HarvestWriteOffsCard from './harvest/HarvestWriteOffsCard'
import { TraceSteps } from './TraceViewer'
import { Badge, Button, Card, EmptyState, Notice, SegmentedTabs, SlideOverDrawer, TableCard } from './ui'
import { atLeast } from '../lib/roles'
import { farmTodayIso } from '../lib/farmDate'
import { addDays } from '../lib/dates'

type HarvestTab = 'trips' | 'blocks' | 'counts' | 'writeOffs' | 'setup' | 'payment'

const message = (e: unknown) => (e instanceof Error ? e.message : String(e))

const isoDaysAgo = (days: number, timeZone?: string) => addDays(farmTodayIso(timeZone), -days)

export function TripTable({
  trips,
  locale,
  onSelect,
}: {
  trips: HarvestTrip[]
  locale: Locale
  onSelect: (trip: HarvestTrip) => void
}) {
  if (trips.length === 0) return <EmptyState>{t(locale, 'harvest.noTrips')}</EmptyState>
  return (
    <TableCard>
      <thead>
        <tr>
          <th>{t(locale, 'harvest.colDate')}</th>
          <th>{t(locale, 'harvest.colTruck')}</th>
          <th>{t(locale, 'harvest.colBunches')}</th>
          <th>{t(locale, 'harvest.colExpected')}</th>
          <th>{t(locale, 'harvest.colNet')}</th>
          <th>{t(locale, 'harvest.colGap')}</th>
          <th>{t(locale, 'harvest.colStatus')}</th>
        </tr>
      </thead>
      <tbody>
        {trips.map((tr) => {
          const st = tripStatus(tr)
          const bunches = tr.load.lines.reduce((s, l) => s + l.bunches, 0)
          return (
            <tr key={tr.rootId} className="cursor-pointer" onClick={() => onSelect(tr)}>
              <td>
                <button
                  type="button"
                  className="map-link-btn"
                  onClick={(e) => { e.stopPropagation(); onSelect(tr) }}
                >
                  {fmtDate(tr.load.loadedAt.slice(0, 10), locale)}
                </button>
              </td>
              <td>
                <strong>{tr.load.plate}</strong>
                <br />
                <span className="muted">{tr.load.driverName}</span>
              </td>
              <td>{fmtNum(bunches, locale, 0)}</td>
              <td>{tr.expectedKg != null ? fmtNum(tr.expectedKg, locale, 1) : '–'}</td>
              <td>{tr.ticket ? fmtNum(tr.ticket.netKg, locale, 1) : '–'}</td>
              <td>{formatGap(tr.gapPct, locale)}</td>
              <td>
                <Badge tone={st === 'check' ? 'bad' : st === 'ok' ? 'ok' : st === 'no_ticket' ? 'warn' : 'info'}>
                  {t(locale, `harvest.status.${st}`)}
                </Badge>
                {tr.weighedBeforeLoaded && (
                  <>
                    <br />
                    <Badge tone="warn">{t(locale, 'harvest.weighedBeforeLoaded')}</Badge>
                  </>
                )}
              </td>
            </tr>
          )
        })}
      </tbody>
    </TableCard>
  )
}

/** Per block, how long the oldest harvest not yet on a truck has waited. Loads are per zone, so it is not a load's age. */
export function WaitingFruit({ cues, locale }: { cues: CareCue[]; locale: Locale }) {
  const now = new Date()
  const rows = cues.filter((c) => c.code === 'SINCE_HARVEST' && c.params.commodity === 'palm_ffb'
    && Date.parse(c.showFrom) <= now.getTime() && now.getTime() < Date.parse(c.showUntil))
  if (rows.length === 0) return null
  return (
    <section aria-label={t(locale, 'harvestAge.heading')}>
      <h3>{t(locale, 'harvestAge.heading')}</h3>
      <ul>
        {rows.map((cue) => {
          const age = sinceHarvest(cue.params, now)
          if (!age) return null
          const target = typeof cue.params.targetHours === 'number' ? cue.params.targetHours : null
          const late = target !== null && now.getTime() - Date.parse(String(cue.params.harvestedAt)) >= target * 3_600_000
          return (
            <li key={cue.id}>
              <strong>{cue.subjectLabel}</strong>{' · '}
              {t(locale, 'harvestAge.oldest', { age: ageText(age, locale) })}
              {target !== null && (
                <> <Badge tone={late ? 'warn' : 'flag'}>{t(locale, late ? 'harvestAge.overTarget' : 'harvestAge.target', { hours: target })}</Badge></>
              )}
              {cue.placeholder && <div className="muted">{t(locale, 'careCue.placeholder')}</div>}
            </li>
          )
        })}
      </ul>
    </section>
  )
}

export function BlockTable({
  blocks,
  locale,
}: {
  blocks: HarvestBlock[]
  locale: Locale
}) {
  if (blocks.length === 0) return <EmptyState>{t(locale, 'harvest.noBlocks')}</EmptyState>
  return (
    <TableCard>
      <thead>
        <tr>
          <th>{t(locale, 'harvest.colZone')}</th>
          <th>{t(locale, 'harvest.colHarvested')}</th>
          <th>{t(locale, 'harvest.colLoaded')}</th>
          <th>{t(locale, 'harvest.colWrittenOff')}</th>
          <th>{t(locale, 'harvest.colWaiting')}</th>
          <th>{t(locale, 'harvest.colOldest')}</th>
          <th>{t(locale, 'harvest.colNotCompared')}</th>
        </tr>
      </thead>
      <tbody>
        {blocks.map((b) => (
          <tr key={b.zoneId}>
            <td><strong>{b.zoneCode}</strong></td>
            <td>{fmtNum(b.harvested, locale, 0)}</td>
            <td>{fmtNum(b.loaded, locale, 0)}</td>
            <td>{fmtNum(b.writtenOff, locale, 0)}</td>
            <td>{fmtNum(b.waiting, locale, 0)}</td>
            <td>{b.oldestWaitingDate ? fmtDate(b.oldestWaitingDate, locale) : '–'}</td>
            <td>{b.notComparedDays.length > 0 ? b.notComparedDays.join(', ') : '–'}</td>
          </tr>
        ))}
      </tbody>
    </TableCard>
  )
}

function TicketPhoto({ farmId, attachmentId }: { farmId: string; attachmentId: string }) {
  const [url, setUrl] = useState<string | null>(null)
  useEffect(() => {
    let active = true
    let created: string | null = null
    api.attachmentContent(farmId, attachmentId)
      .then((blob) => {
        if (!active) return
        created = URL.createObjectURL(blob)
        setUrl(created)
      })
      .catch(() => {})
    return () => {
      active = false
      if (created) URL.revokeObjectURL(created)
    }
  }, [farmId, attachmentId])
  if (!url) return null
  return <img src={url} alt="" className="max-h-72 w-full rounded object-contain border" />
}

export default function HarvestPanel({
  farm,
  zones,
  scopes,
  locale,
}: {
  farm: Farm
  zones: ZoneSummary[]
  scopes: string[]
  locale: Locale
}) {
  const farmId = farm.id
  const showPayment = canSeePayment(scopes)
  const canReconcileSettlements = atLeast(farm.role, 'manager')
  const [tab, setTab] = useState<HarvestTab>('trips')
  const [from, setFrom] = useState(() => isoDaysAgo(13, farm.timezone))
  const [to, setTo] = useState(() => isoDaysAgo(0, farm.timezone))
  const [data, setData] = useState<HarvestReconciliation | null>(null)
  const [palmEntries, setPalmEntries] = useState<PalmHarvestEntry[]>([])
  const [mills, setMills] = useState<HarvestMill[]>([])
  const [weights, setWeights] = useState<BunchWeight[]>([])
  const [comparisons, setComparisons] = useState<MillComparison[]>([])
  const [settlements, setSettlements] = useState<SettlementMatch[]>([])
  const [advisories, setAdvisories] = useState<HarvestAdvisories | null>(null)
  const [careCues, setCareCues] = useState<CareCue[]>([])
  const [loading, setLoading] = useState(true)
  const [err, setErr] = useState('')
  const [selected, setSelected] = useState<HarvestTrip | null>(null)
  const [history, setHistory] = useState<TripHistory | null>(null)
  const [editingPalm, setEditingPalm] = useState<PalmHarvestEntry | null>(null)
  const [editingPalmBunches, setEditingPalmBunches] = useState('')
  const [editingReport, setEditingReport] = useState<HarvestReportRow | null>(null)
  const [editingReportQty, setEditingReportQty] = useState('')

  // Setup state
  const [newMill, setNewMill] = useState('')
  const [startDateInput, setStartDateInput] = useState('')
  const [weightZone, setWeightZone] = useState(() => zones[0]?.id ?? '')
  const [weightAvg, setWeightAvg] = useState('')
  const [weightSample, setWeightSample] = useState('')
  const [weightFrom, setWeightFrom] = useState(() => isoDaysAgo(0, farm.timezone))

  // Resolve harvest alert inside drawer
  const [reasonCode, setReasonCode] = useState<Reason>('miscount')
  const [reasonNote, setReasonNote] = useState('')

  // Ticket entry/correction form inside drawer
  const [ticketGross, setTicketGross] = useState('')
  const latestLoad = useMemo(() => createLatest(), [])
  const [ticketTare, setTicketTare] = useState('')
  const [ticketCut, setTicketCut] = useState('')
  const [ticketNo, setTicketNo] = useState('')
  const [ticketMill, setTicketMill] = useState('')
  const [gradingRows, setGradingRows] = useState<{ reason: GradingReason; kg: string; percent: string }[]>([])

  const loadAll = useCallback(async () => {
    const isLatest = latestLoad.next()
    setLoading(true)
    setErr('')
    try {
      const loadErrors: string[] = []
      const [rec, pe, ms, bw, cmp, adv, stm, cues] = await Promise.all([
        api.harvestReconciliation(farmId, from, to),
        api.palmHarvestEntries(farmId, from, to),
        api.harvestMills(farmId),
        api.harvestBunchWeights(farmId),
        api.harvestMillComparison(farmId, from, to).catch((e) => { loadErrors.push(message(e)); return [] as MillComparison[] }),
        api.harvestAdvisories(farmId).catch((e) => { loadErrors.push(message(e)); return null }),
        canReconcileSettlements ? api.harvestSettlements(farmId).catch((e) => { loadErrors.push(message(e)); return [] as SettlementMatch[] }) : Promise.resolve([] as SettlementMatch[]),
        // the elapsed-time list is a reminder: without it the rest of the page still loads
        Promise.resolve().then(() => api.careCues(farmId)).then((list) => list.cues).catch(() => [] as CareCue[]),
      ])
      if (!isLatest()) return
      if (loadErrors.length > 0) setErr(loadErrors.join(' · '))
      setData(rec)
      setPalmEntries(pe)
      setMills(ms)
      setWeights(bw)
      setComparisons(cmp)
      setAdvisories(adv)
      setSettlements(stm)
      setCareCues(cues)
      setStartDateInput(rec.startDate ?? '')
      setSelected((cur) => (cur ? rec.trips.find((tr) => tr.rootId === cur.rootId) ?? null : null))
    } catch (e) {
      if (!isLatest()) return
      setErr(message(e))
    } finally {
      if (isLatest()) setLoading(false)
    }
  }, [farmId, from, to, canReconcileSettlements, latestLoad])

  useEffect(() => { void loadAll() }, [loadAll])

  // Poll every 15s while any trip or block is calculating
  useEffect(() => {
    const busy = data && (data.trips.some((x) => x.calculating) || data.blocks.some((x) => x.calculating))
    if (!busy) return
    const timer = window.setInterval(() => void loadAll(), 15000)
    return () => window.clearInterval(timer)
  }, [data, loadAll])

  const openTrip = (tr: HarvestTrip) => {
    setSelected(tr)
    setTicketNo(tr.ticket?.ticketNo ?? '')
    setTicketMill(tr.ticket?.millId ?? mills[0]?.id ?? '')
    setTicketGross(tr.ticket ? String(tr.ticket.grossKg) : '')
    setTicketTare(tr.ticket ? String(tr.ticket.tareKg) : '')
    setTicketCut(tr.ticket?.deductionKg != null ? String(tr.ticket.deductionKg) : '')
    setGradingRows(
      (tr.ticket?.grading ?? []).map((g) => ({
        reason: g.reason,
        kg: String(g.kg),
        percent: g.percent != null ? String(g.percent) : '',
      })),
    )
    api.tripHistory(farmId, tr.rootId).then(setHistory).catch(() => setHistory(null))
  }

  const diff = gradingDifference(ticketCut, gradingRows)
  const gradingInvalid = diff !== null && (Number.isNaN(diff) || Math.abs(diff) > 0.0001)

  const saveTicket = async (e: FormEvent) => {
    e.preventDefault()
    if (!selected || gradingInvalid) return
    setErr('')
    try {
      const gradingPayload = gradingRows
        .filter((r) => r.kg.trim() !== '')
        .map((r) => ({
          reason: r.reason,
          kg: Number(r.kg),
          ...(r.percent.trim() ? { percent: Number(r.percent) } : {}),
        }))
      await api.addMillTicket(farmId, {
        id: crypto.randomUUID(),
        loadId: selected.load.id,
        millId: ticketMill,
        ticketNo,
        grossKg: Number(ticketGross),
        tareKg: Number(ticketTare),
        deductionKg: ticketCut.trim() === '' ? null : Number(ticketCut),
        weighedAt: selected.ticket?.weighedAt ?? new Date().toISOString(),
        correctsId: selected.ticket?.id ?? null,
        voided: false,
        ...(gradingPayload.length > 0 ? { grading: gradingPayload } : {}),
      })
      await loadAll()
    } catch (e2) {
      setErr(message(e2))
    }
  }

  const cancelLoad = async (tr: HarvestTrip) => {
    if (!window.confirm(t(locale, 'harvest.confirmCancel'))) return
    try {
      await api.addTruckLoad(farmId, {
        id: crypto.randomUUID(),
        plate: tr.load.plate,
        driverName: tr.load.driverName,
        lines: tr.load.lines,
        loadedAt: tr.load.loadedAt,
        correctsId: tr.load.id,
        voided: true,
      })
      setSelected(null)
      await loadAll()
    } catch (e2) {
      setErr(message(e2))
    }
  }

  const resolveAlert = async (alertId: string) => {
    try {
      await api.resolve(farmId, alertId, reasonText(reasonCode, reasonNote))
      setReasonNote('')
      await loadAll()
    } catch (e2) {
      setErr(message(e2))
    }
  }

  const addMill = async (e: FormEvent) => {
    e.preventDefault()
    try {
      await api.addHarvestMill(farmId, newMill.trim())
      setNewMill('')
      await loadAll()
    } catch (e2) {
      setErr(message(e2))
    }
  }

  const saveStartDate = async (e: FormEvent) => {
    e.preventDefault()
    try {
      await api.setHarvestStartDate(farmId, startDateInput)
      await loadAll()
    } catch (e2) {
      setErr(message(e2))
    }
  }

  const addWeight = async (e: FormEvent) => {
    e.preventDefault()
    try {
      await api.addHarvestBunchWeight(farmId, {
        id: crypto.randomUUID(),
        zoneId: weightZone,
        avgKg: Number(weightAvg),
        sampleBunches: Number(weightSample),
        effectiveFrom: weightFrom,
      })
      setWeightAvg('')
      setWeightSample('')
      await loadAll()
    } catch (e2) {
      setErr(message(e2))
    }
  }

  const savePalmCorrection = async (e: FormEvent) => {
    e.preventDefault()
    if (!editingPalm) return
    const qty = Number(editingPalmBunches)
    if (!Number.isInteger(qty) || qty < 0) return
    setErr('')
    try {
      const id = crypto.randomUUID()
      await api.createPalmHarvestEntry(farmId, {
        id,
        blockId: editingPalm.blockId,
        zoneId: editingPalm.zoneId,
        harvestDate: editingPalm.harvestDate,
        bunchCount: qty,
        totalWeightKg: editingPalm.totalWeightKg,
        unharvestedBunches: editingPalm.unharvestedBunches,
        uncollectedBunches: editingPalm.uncollectedBunches,
        looseFruitLossKg: editingPalm.looseFruitLossKg,
        harvesterName: editingPalm.harvesterName,
        note: editingPalm.note,
        observedAt: editingPalm.observedAt,
        correctsId: editingPalm.id,
        voided: false,
      }, id)
      setEditingPalm(null)
      await loadAll()
    } catch (e2) {
      setErr(message(e2))
    }
  }

  const cancelPalmEntry = async (p: PalmHarvestEntry) => {
    if (!window.confirm(t(locale, 'harvest.confirmCancelCount'))) return
    setErr('')
    try {
      const id = crypto.randomUUID()
      await api.createPalmHarvestEntry(farmId, {
        id,
        blockId: p.blockId,
        zoneId: p.zoneId,
        harvestDate: p.harvestDate,
        bunchCount: p.bunchCount,
        totalWeightKg: p.totalWeightKg,
        unharvestedBunches: p.unharvestedBunches,
        uncollectedBunches: p.uncollectedBunches,
        looseFruitLossKg: p.looseFruitLossKg,
        harvesterName: p.harvesterName,
        note: p.note,
        observedAt: p.observedAt,
        correctsId: p.id,
        voided: true,
      }, id)
      await loadAll()
    } catch (e2) {
      setErr(message(e2))
    }
  }

  const saveReportCorrection = async (e: FormEvent) => {
    e.preventDefault()
    if (!editingReport) return
    const qty = Number(editingReportQty)
    if (!Number.isFinite(qty) || qty <= 0) return
    setErr('')
    try {
      await api.addHarvestReport(farmId, {
        id: crypto.randomUUID(),
        zoneId: editingReport.zoneId,
        quantity: qty,
        uom: editingReport.uom,
        grade: editingReport.grade,
        note: editingReport.note,
        observedAt: editingReport.observedAt,
        correctsId: editingReport.id,
        voided: false,
      })
      setEditingReport(null)
      await loadAll()
    } catch (e2) {
      setErr(message(e2))
    }
  }

  const cancelReport = async (r: HarvestReportRow) => {
    if (!window.confirm(t(locale, 'harvest.confirmCancelCount'))) return
    setErr('')
    try {
      await api.addHarvestReport(farmId, {
        id: crypto.randomUUID(),
        zoneId: r.zoneId,
        quantity: r.quantity,
        uom: r.uom,
        grade: r.grade,
        note: r.note,
        observedAt: r.observedAt,
        correctsId: r.id,
        voided: true,
      })
      await loadAll()
    } catch (e2) {
      setErr(message(e2))
    }
  }

  const tabs: { id: HarvestTab; label: string }[] = [
    { id: 'trips', label: t(locale, 'harvest.tabTrips') },
    { id: 'blocks', label: t(locale, 'harvest.tabBlocks') },
    { id: 'counts', label: t(locale, 'harvest.tabCounts') },
    { id: 'writeOffs', label: t(locale, 'harvest.tabWriteOffs') },
    ...(showPayment ? [{ id: 'payment' as HarvestTab, label: t(locale, 'delivery.tabPayment') }] : []),
    { id: 'setup', label: t(locale, 'harvest.tabSetup') },
  ]

  return (
    <section className="page">
      <h2>{t(locale, 'harvest.heading')}</h2>
      {data && !data.startDate && (
        <Notice tone="warn">
          {t(locale, 'harvest.noStartDate')}{' '}
          <button type="button" className="underline" onClick={() => setTab('setup')}>
            {t(locale, 'harvest.tabSetup')}
          </button>
        </Notice>
      )}
      <div className="mb-4 flex flex-wrap items-end gap-3">
        <label>
          {t(locale, 'palm.from')}
          <input type="date" value={from} onChange={(e) => setFrom(e.target.value)} />
        </label>
        <label>
          {t(locale, 'palm.to')}
          <input type="date" value={to} onChange={(e) => setTo(e.target.value)} />
        </label>
        <Button onClick={() => void loadAll()} disabled={loading}>{t(locale, 'palm.apply')}</Button>
      </div>
      {err && <Notice tone="error">{err}</Notice>}

      <div className="mb-4">
        <SegmentedTabs<HarvestTab> label={t(locale, 'harvest.heading')} value={tab} onChange={setTab} tabs={tabs} />
        <HarvestEnhancementsSection
          farmId={farmId}
          from={from}
          to={to}
          locale={locale}
          canReconcileSettlements={canReconcileSettlements}
          comparisons={comparisons}
          settlements={settlements}
          advisories={advisories}
          ticketOptions={(data?.trips ?? [])
            .filter((tr) => tr.ticket != null)
            .map((tr) => ({
              id: tr.ticket!.id,
              ticketNo: tr.ticket!.ticketNo,
              millName: tr.ticket!.millName,
            }))}
          onSettlementRecorded={() => void loadAll()}
        />
      </div>

      {tab === 'trips' && <WaitingFruit cues={careCues} locale={locale} />}
      {tab === 'trips' && <TripTable trips={data?.trips ?? []} locale={locale} onSelect={openTrip} />}
      {tab === 'blocks' && <BlockTable blocks={data?.blocks ?? []} locale={locale} />}
      {tab === 'payment' && showPayment && <DeliveryPanel farmId={farmId} from={from} to={to} locale={locale} timeZone={farm.timezone} />}

      {tab === 'writeOffs' && <HarvestWriteOffsCard farmId={farmId} locale={locale} />}

      {tab === 'counts' && (
        <div className="grid gap-4">
          {editingPalm && (
            <Card>
              <h3>{t(locale, 'harvest.correctEntry')} · {editingPalm.blockCode} ({fmtDate(editingPalm.harvestDate, locale)})</h3>
              <form className="flex flex-wrap gap-2 items-end" onSubmit={savePalmCorrection}>
                <label>
                  {t(locale, 'palm.bunchCount')}
                  <input type="number" min="0" step="1" required value={editingPalmBunches}
                    onChange={(e) => setEditingPalmBunches(e.target.value)} />
                </label>
                <Button variant="primary" type="submit">{t(locale, 'ui.save')}</Button>
                <Button type="button" onClick={() => setEditingPalm(null)}>{t(locale, 'ui.cancel')}</Button>
              </form>
            </Card>
          )}
          {editingReport && (
            <Card>
              <h3>{t(locale, 'harvest.correctEntry')} · {zones.find((z) => z.id === editingReport.zoneId)?.code ?? editingReport.zoneId}</h3>
              <form className="flex flex-wrap gap-2 items-end" onSubmit={saveReportCorrection}>
                <label>
                  {t(locale, 'harvest.colBunches')} ({editingReport.uom})
                  <input type="number" min="0.001" step="0.001" required value={editingReportQty}
                    onChange={(e) => setEditingReportQty(e.target.value)} />
                </label>
                <Button variant="primary" type="submit">{t(locale, 'ui.save')}</Button>
                <Button type="button" onClick={() => setEditingReport(null)}>{t(locale, 'ui.cancel')}</Button>
              </form>
            </Card>
          )}
          <Card>
            <h3>{t(locale, 'harvest.palmCountsTitle')}</h3>
            {palmEntries.length === 0 ? <EmptyState>{t(locale, 'palm.noEntries')}</EmptyState> : (
              <TableCard>
                <thead>
                  <tr>
                    <th>{t(locale, 'palm.colDate')}</th>
                    <th>{t(locale, 'palm.colBlock')}</th>
                    <th>{t(locale, 'palm.colBunches')}</th>
                    <th>{t(locale, 'palm.colAction')}</th>
                  </tr>
                </thead>
                <tbody>
                  {palmEntries.map((p) => (
                    <tr key={p.id}>
                      <td>{fmtDate(p.harvestDate, locale)}</td>
                      <td>{p.blockCode}</td>
                      <td>{fmtNum(p.bunchCount, locale, 0)}</td>
                      <td className="flex gap-2">
                        <Button onClick={() => { setEditingPalm(p); setEditingPalmBunches(String(p.bunchCount)) }}>
                          {t(locale, 'harvest.correctEntry')}
                        </Button>
                        <Button onClick={() => void cancelPalmEntry(p)}>
                          {t(locale, 'harvest.cancelRecord')}
                        </Button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </TableCard>
            )}
          </Card>
          <Card>
            <h3>{t(locale, 'harvest.reportsTitle')}</h3>
            {(data?.reports ?? []).length === 0 ? <EmptyState>{t(locale, 'harvest.noReports')}</EmptyState> : (
              <TableCard>
                <thead>
                  <tr>
                    <th>{t(locale, 'harvest.colDate')}</th>
                    <th>{t(locale, 'harvest.colZone')}</th>
                    <th>{t(locale, 'harvest.colBunches')}</th>
                    <th>{t(locale, 'palm.colAction')}</th>
                  </tr>
                </thead>
                <tbody>
                  {(data?.reports ?? []).map((r) => (
                    <tr key={r.id}>
                      <td>{fmtDate(r.observedAt.slice(0, 10), locale)}</td>
                      <td>{zones.find((z) => z.id === r.zoneId)?.code ?? r.zoneId}</td>
                      <td>{fmtNum(r.quantity, locale, 2)} {r.uom}</td>
                      <td className="flex gap-2">
                        <Button onClick={() => { setEditingReport(r); setEditingReportQty(String(r.quantity)) }}>
                          {t(locale, 'harvest.correctEntry')}
                        </Button>
                        <Button onClick={() => void cancelReport(r)}>
                          {t(locale, 'harvest.cancelRecord')}
                        </Button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </TableCard>
            )}
          </Card>
        </div>
      )}

      {tab === 'setup' && (
        <div className="grid gap-4 md:grid-cols-2">
          <Card>
            <h3>{t(locale, 'harvest.startDateTitle')}</h3>
            <form className="flex gap-2 items-end" onSubmit={saveStartDate}>
              <label className="flex-1">
                {t(locale, 'harvest.startDate')}
                <input type="date" required value={startDateInput} onChange={(e) => setStartDateInput(e.target.value)} />
              </label>
              <Button variant="primary" type="submit">{t(locale, 'ui.save')}</Button>
            </form>
          </Card>
          <Card>
            <h3>{t(locale, 'harvest.millsTitle')}</h3>
            <form className="flex gap-2 items-end mb-3" onSubmit={addMill}>
              <label className="flex-1">
                {t(locale, 'harvest.millName')}
                <input type="text" required value={newMill} onChange={(e) => setNewMill(e.target.value)} />
              </label>
              <Button variant="primary" type="submit">{t(locale, 'ui.add')}</Button>
            </form>
            <ul>{mills.map((m) => <li key={m.id}>{m.name}</li>)}</ul>
          </Card>
          <Card className="md:col-span-2">
            <h3>{t(locale, 'harvest.weightsTitle')}</h3>
            <form className="grid gap-2 md:grid-cols-5 items-end mb-3" onSubmit={addWeight}>
              <label>
                {t(locale, 'harvest.colZone')}
                <select value={weightZone} onChange={(e) => setWeightZone(e.target.value)} required>
                  {zones.map((z) => <option key={z.id} value={z.id}>{z.code}</option>)}
                </select>
              </label>
              <label>
                {t(locale, 'harvest.avgKg')}
                <input type="number" step="0.001" min="0.001" required value={weightAvg} onChange={(e) => setWeightAvg(e.target.value)} />
              </label>
              <label>
                {t(locale, 'harvest.sampleBunches')}
                <input type="number" step="1" min="1" required value={weightSample} onChange={(e) => setWeightSample(e.target.value)} />
              </label>
              <label>
                {t(locale, 'harvest.effectiveFrom')}
                <input type="date" required value={weightFrom} onChange={(e) => setWeightFrom(e.target.value)} />
              </label>
              <Button variant="primary" type="submit">{t(locale, 'ui.add')}</Button>
            </form>
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'harvest.colZone')}</th>
                  <th>{t(locale, 'harvest.avgKg')}</th>
                  <th>{t(locale, 'harvest.sampleBunches')}</th>
                  <th>{t(locale, 'harvest.effectiveFrom')}</th>
                </tr>
              </thead>
              <tbody>
                {weights.map((w) => (
                  <tr key={w.id}>
                    <td>{zones.find((z) => z.id === w.zoneId)?.code ?? w.zoneId}</td>
                    <td>{fmtNum(w.avgKg, locale, 3)}</td>
                    <td>{fmtNum(w.sampleBunches, locale, 0)}</td>
                    <td>{fmtDate(w.effectiveFrom, locale)}</td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          </Card>
        </div>
      )}

      {selected && (
        <SlideOverDrawer
          title={`${selected.load.plate} · ${selected.load.driverName}`}
          closeLabel={t(locale, 'ui.cancel')}
          onClose={() => setSelected(null)}
        >
          <div className="grid gap-4">
            {selected.ticket?.photos.map((p) => <TicketPhoto key={p.id} farmId={farmId} attachmentId={p.id} />)}

            {selected.alerts.map((a) => (
              <Card key={a.id}>
                <strong>{t(locale, `alertCode.${a.code}`)}</strong>
                <p className="muted mb-2">{a.message}</p>
                <div className="grid gap-2">
                  <select value={reasonCode} onChange={(e) => setReasonCode(e.target.value as Reason)}>
                    {REASONS.map((r) => <option key={r} value={r}>{t(locale, `harvest.reason.${r}`)}</option>)}
                  </select>
                  <input type="text" placeholder={t(locale, 'ui.note')} value={reasonNote} onChange={(e) => setReasonNote(e.target.value)} />
                  <Button variant="primary" onClick={() => void resolveAlert(a.id)}>{t(locale, 'queue.resolve')}</Button>
                </div>
              </Card>
            ))}

            <Card>
              <h3>{t(locale, selected.ticket ? 'harvest.correctTicket' : 'harvest.addTicket')}</h3>
              <form className="grid gap-2" onSubmit={saveTicket}>
                <label>
                  {t(locale, 'harvest.millName')}
                  <select value={ticketMill} onChange={(e) => setTicketMill(e.target.value)} required>
                    {mills.map((m) => <option key={m.id} value={m.id}>{m.name}</option>)}
                  </select>
                </label>
                <label>
                  {t(locale, 'delivery.colTicket')}
                  <input type="text" required value={ticketNo} onChange={(e) => setTicketNo(e.target.value)} />
                </label>
                <div className="grid grid-cols-3 gap-2">
                  <label>
                    {t(locale, 'harvest.grossKg')}
                    <input type="number" step="0.001" required value={ticketGross} onChange={(e) => setTicketGross(e.target.value)} />
                  </label>
                  <label>
                    {t(locale, 'harvest.tareKg')}
                    <input type="number" step="0.001" required value={ticketTare} onChange={(e) => setTicketTare(e.target.value)} />
                  </label>
                  <label>
                    {t(locale, 'delivery.colCut')}
                    <input type="number" step="0.001" value={ticketCut} onChange={(e) => setTicketCut(e.target.value)} />
                  </label>
                </div>

                <div>
                  <div className="flex items-center justify-between mb-1">
                    <span className="muted">{t(locale, 'delivery.cutDetails')}</span>
                    <Button type="button" onClick={() => setGradingRows((rs) => [...rs, { reason: 'unripe', kg: '', percent: '' }])}>
                      {t(locale, 'delivery.addGradingRow')}
                    </Button>
                  </div>
                  {gradingRows.map((row, idx) => (
                    <div key={idx} className="grid grid-cols-4 gap-2 mb-1">
                      <select
                        value={row.reason}
                        onChange={(e) => setGradingRows((rs) => rs.map((x, i) => i === idx ? { ...x, reason: e.target.value as GradingReason } : x))}
                      >
                        {GRADING_REASONS.map((r) => <option key={r} value={r}>{t(locale, `delivery.grading.${r}`)}</option>)}
                      </select>
                      <input type="number" step="0.001" placeholder="kg" value={row.kg}
                        onChange={(e) => setGradingRows((rs) => rs.map((x, i) => i === idx ? { ...x, kg: e.target.value } : x))} />
                      <input type="number" step="0.01" placeholder="%" value={row.percent}
                        onChange={(e) => setGradingRows((rs) => rs.map((x, i) => i === idx ? { ...x, percent: e.target.value } : x))} />
                      <Button type="button" onClick={() => setGradingRows((rs) => rs.filter((_, i) => i !== idx))}>×</Button>
                    </div>
                  ))}
                  {diff !== null && (
                    <p className={gradingInvalid ? 'text-red-600 text-sm' : 'muted text-sm'}>
                      {t(locale, 'delivery.gradingDiff', { diff: Number.isNaN(diff) ? '–' : fmtNum(diff, locale, 3) })}
                    </p>
                  )}
                </div>

                <Button variant="primary" type="submit" disabled={gradingInvalid}>{t(locale, 'ui.save')}</Button>
              </form>
            </Card>

            {history && history.trace.length > 0 && (
              <Card>
                <h3>{t(locale, 'trace.heading')}</h3>
                <TraceSteps steps={history.trace as never[]} locale={locale} />
              </Card>
            )}

            <Button type="button" onClick={() => void cancelLoad(selected)}>{t(locale, 'harvest.cancelRecord')}</Button>
          </div>
        </SlideOverDrawer>
      )}

      <ReferencePriceCard farmId={farmId} initialCode="OIL_PALM_FFB" locale={locale} />
    </section>
  )
}
