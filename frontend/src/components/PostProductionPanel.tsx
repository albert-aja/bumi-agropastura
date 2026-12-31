import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { downloadCsv } from '../lib/csv'
import { fmtDate, fmtNum } from '../lib/locale'
import { fetchAll } from '../lib/paging'
import { atLeast } from '../lib/roles'
import { makeIdempotencyKey } from '../lib/wizard'
import type {
  BulkHandoff,
  CoaRecord,
  Farm,
  GradingRun,
  PostProdSummary,
  ProcessingRun,
  ProductionLot,
  RecallTrace,
  StorageUnit,
} from '../types/api'
import { AlertTriangle, Boxes, Factory, FileCheck2, Truck } from 'lucide-react'
import { Badge, Button, Card, EmptyState, KpiCard, Notice, PageHeader, SectionHeader, SegmentedTabs, TableCard } from './ui'
import { LotCodePicker } from './ui/LotCodePicker'
import { farmTodayIso } from '../lib/farmDate'

export type PostProdTab = 'storage' | 'processing' | 'coa' | 'recall' | 'handoffs'

const UNIT_KINDS = ['silo', 'tank', 'cold_room', 'warehouse_bay'] as const
const MOVE_TYPES = ['deposit', 'withdraw', 'transfer_in', 'transfer_out', 'loss', 'adjustment'] as const
const CONTAINERS = ['loose', 'sack', 'drum', 'tanker', 'ibc_tote', 'crate', 'bin', 'other'] as const
const PROCESS_TYPES = ['milling', 'drying', 'extraction', 'sorting', 'fermentation', 'other'] as const
const COA_STATUSES = ['pass', 'fail', 'pending'] as const
const message = (e: unknown) => (e instanceof Error ? e.message : String(e))

interface GradingLineDraft {
  grade: string
  containerType: string
  packageCount: string
  quantityKg: string
}

export function isGradingBalanced(inputKg: string, rejectedKg: string, outputs: GradingLineDraft[]): boolean {
  const inp = Number(inputKg)
  const rej = rejectedKg.trim() === '' ? 0 : Number(rejectedKg)
  if (!Number.isFinite(inp) || inp <= 0 || !Number.isFinite(rej) || rej < 0 || outputs.length === 0) return false
  let sum = 0
  for (const line of outputs) {
    const qty = Number(line.quantityKg)
    if (!line.grade.trim() || !Number.isFinite(qty) || qty <= 0) return false
    sum += qty
  }
  return Math.abs(inp - (sum + rej)) <= 0.001
}

/** Pure presentational view exported for SSR tests. */
export function PostProductionView({
  locale,
  tab,
  summary,
  units,
  gradingRuns,
  processingRuns,
  coas,
  recallTrace,
  handoffs,
  canViewCost,
  onQuarantineRecall,
  onExport,
}: {
  locale: Locale
  tab: PostProdTab
  summary: PostProdSummary
  units: StorageUnit[]
  gradingRuns: GradingRun[]
  processingRuns: ProcessingRun[]
  coas: CoaRecord[]
  recallTrace: RecallTrace | null
  handoffs: BulkHandoff[]
  canViewCost: boolean
  onQuarantineRecall?: () => void
  onExport?: () => void
}) {
  return (
    <div className="space-y-4">
      <Notice tone="warn">{t(locale, 'pp.disclaimer')}</Notice>

      <div className="kpi-grid">
        <KpiCard icon={Boxes} label={t(locale, 'pp.kpiUnits')} value={summary.storageUnits} />
        <KpiCard icon={Boxes} label={t(locale, 'pp.kpiStoredKg')} value={fmtNum(summary.totalStoredKg, locale, 1)} />
        <KpiCard icon={Factory} label={t(locale, 'pp.kpiProcessing')} value={summary.processingRuns} />
        <KpiCard icon={FileCheck2} tone={summary.coaFailCount > 0 ? 'warn' : 'ok'} label={t(locale, 'pp.kpiCoaPass')} value={`${summary.coaPassCount} (${summary.coaFailCount} fail)`} />
        <KpiCard icon={Truck} label={t(locale, 'pp.kpiHandoffs')} value={summary.handoffsDispatched} />
      </div>

      {onExport && (
        <div className="flex justify-end">
          <Button onClick={onExport}>{t(locale, 'pp.exportCsv')}</Button>
        </div>
      )}

      {tab === 'storage' && (
        <div className="space-y-4">
          <SectionHeader title={t(locale, 'pp.unitsTitle')} />
          {units.length === 0 ? <EmptyState icon={Boxes}>{t(locale, 'pp.unitsEmpty')}</EmptyState> : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'pp.code')}</th>
                  <th>{t(locale, 'pp.name')}</th>
                  <th>{t(locale, 'pp.kind')}</th>
                  <th>{t(locale, 'pp.storedKg')}</th>
                  <th>{t(locale, 'pp.capacityKg')}</th>
                  <th>{t(locale, 'pp.sensor')}</th>
                </tr>
              </thead>
              <tbody>
                {units.map((u) => (
                  <tr key={u.id}>
                    <td><strong>{u.code}</strong></td>
                    <td>{u.name}</td>
                    <td>{t(locale, `pp.kind.${u.unitKind}`)}</td>
                    <td>{fmtNum(u.onHandKg, locale, 1)}</td>
                    <td>{u.capacityKg == null ? '—' : fmtNum(u.capacityKg, locale, 0)}</td>
                    <td>
                      {u.latestTempC == null && u.latestRhPct == null ? '—' : (
                        <span>
                          {u.latestTempC == null ? '—' : `${fmtNum(u.latestTempC, locale, 1)}°C`} /{' '}
                          {u.latestRhPct == null ? '—' : `${fmtNum(u.latestRhPct, locale, 0)}%`}{' '}
                          {u.sensorOutOfRange && <Badge tone="warn"><AlertTriangle size={12} aria-hidden /> {t(locale, 'pp.sensorAlert')}</Badge>}
                        </span>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}

          <SectionHeader title={t(locale, 'pp.gradingTitle')} />
          {gradingRuns.length === 0 ? <EmptyState>{t(locale, 'pp.gradingEmpty')}</EmptyState> : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'pp.runCode')}</th>
                  <th>{t(locale, 'pp.date')}</th>
                  <th>{t(locale, 'pp.sourceLot')}</th>
                  <th>{t(locale, 'pp.inputKg')}</th>
                  <th>{t(locale, 'pp.outputKg')}</th>
                  <th>{t(locale, 'pp.lossKg')}</th>
                </tr>
              </thead>
              <tbody>
                {gradingRuns.map((g) => (
                  <tr key={g.id}>
                    <td><strong>{g.runCode}</strong></td>
                    <td>{fmtDate(g.gradedOn, locale)}</td>
                    <td>{g.sourceLotCode}</td>
                    <td>{fmtNum(g.inputKg, locale, 1)}</td>
                    <td>{fmtNum(g.outputKg, locale, 1)}</td>
                    <td>{fmtNum(g.rejectedKg, locale, 1)}</td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}
        </div>
      )}

      {tab === 'processing' && (processingRuns.length === 0 ? (
        <EmptyState icon={Factory}>{t(locale, 'pp.processingEmpty')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'pp.runCode')}</th>
              <th>{t(locale, 'pp.date')}</th>
              <th>{t(locale, 'pp.processType')}</th>
              <th>{t(locale, 'pp.inputKg')}</th>
              <th>{t(locale, 'pp.outputKg')}</th>
              <th>{t(locale, 'pp.lossKg')}</th>
              <th>{t(locale, 'pp.yieldPct')}</th>
              {canViewCost && <th>{t(locale, 'pp.cost')}</th>}
            </tr>
          </thead>
          <tbody>
            {processingRuns.map((p) => (
              <tr key={p.id}>
                <td><strong>{p.runCode}</strong></td>
                <td>{fmtDate(p.processedOn, locale)}</td>
                <td>{t(locale, `pp.proc.${p.processType}`)}</td>
                <td>{fmtNum(p.totalInputKg, locale, 1)}</td>
                <td>{fmtNum(p.totalOutputKg, locale, 1)}</td>
                <td>{fmtNum(p.lossKg, locale, 1)}</td>
                <td>{fmtNum(p.yieldPct, locale, 1)}%</td>
                {canViewCost && <td>{p.processingCostIdr == null ? '—' : fmtNum(p.processingCostIdr, locale, 0)}</td>}
              </tr>
            ))}
          </tbody>
        </TableCard>
      ))}

      {tab === 'coa' && (coas.length === 0 ? (
        <EmptyState icon={FileCheck2}>{t(locale, 'pp.coaEmpty')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'pp.coaNumber')}</th>
              <th>{t(locale, 'pp.date')}</th>
              <th>{t(locale, 'pp.lotCode')}</th>
              <th>{t(locale, 'pp.labName')}</th>
              <th>{t(locale, 'pp.moisture')}</th>
              <th>{t(locale, 'pp.impurities')}</th>
              <th>{t(locale, 'pp.ffa')}</th>
              <th>{t(locale, 'pp.aflatoxin')}</th>
              <th>{t(locale, 'pp.status')}</th>
            </tr>
          </thead>
          <tbody>
            {coas.map((c) => (
              <tr key={c.id}>
                <td><strong>{c.coaNumber}</strong></td>
                <td>{fmtDate(c.testedOn, locale)}</td>
                <td>{c.lotCode}</td>
                <td>{c.labName}</td>
                <td>{c.moisturePct == null ? '—' : fmtNum(c.moisturePct, locale, 2)}</td>
                <td>{c.impuritiesPct == null ? '—' : fmtNum(c.impuritiesPct, locale, 2)}</td>
                <td>{c.ffaPct == null ? '—' : fmtNum(c.ffaPct, locale, 2)}</td>
                <td>{c.aflatoxinPpb == null ? '—' : fmtNum(c.aflatoxinPpb, locale, 1)}</td>
                <td>
                  <Badge tone={c.status === 'pass' ? 'ok' : c.status === 'fail' ? 'bad' : 'warn'}>
                    {t(locale, `pp.coa.${c.status}`)}
                  </Badge>
                </td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      ))}

      {tab === 'recall' && recallTrace && (
        <div className="space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <strong>{recallTrace.rootLotCode}</strong>
              <span className="muted ml-2 text-sm">
                {t(locale, 'pp.affectedStorage')}: {recallTrace.affectedStorageCodes.join(', ') || '—'} ·{' '}
                {t(locale, 'pp.affectedHandoffs')}: {recallTrace.affectedHandoffCodes.join(', ') || '—'}
              </span>
            </div>
            {onQuarantineRecall && (
              <Button variant="primary" onClick={onQuarantineRecall}>{t(locale, 'pp.recallQuarantine')}</Button>
            )}
          </div>
          <SectionHeader title={t(locale, 'pp.upstreamTitle')} />
          <TableCard>
            <thead><tr><th>{t(locale, 'pp.lotCode')}</th><th>{t(locale, 'pp.kind')}</th><th>{t(locale, 'pp.status')}</th></tr></thead>
            <tbody>{recallTrace.upstream.map((n) => (
              <tr key={n.lotId}><td>{n.lotCode}</td><td>{n.lotKind}</td><td>{n.status}</td></tr>
            ))}</tbody>
          </TableCard>
          <SectionHeader title={t(locale, 'pp.downstreamTitle')} />
          <TableCard>
            <thead><tr><th>{t(locale, 'pp.lotCode')}</th><th>{t(locale, 'pp.kind')}</th><th>{t(locale, 'pp.status')}</th></tr></thead>
            <tbody>{recallTrace.downstream.map((n) => (
              <tr key={n.lotId}><td>{n.lotCode}</td><td>{n.lotKind}</td><td>{n.status}</td></tr>
            ))}</tbody>
          </TableCard>
        </div>
      )}

      {tab === 'handoffs' && (handoffs.length === 0 ? (
        <EmptyState icon={Truck}>{t(locale, 'pp.handoffsEmpty')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'pp.handoffCode')}</th>
              <th>{t(locale, 'pp.date')}</th>
              <th>{t(locale, 'pp.recipient')}</th>
              <th>{t(locale, 'pp.vehicleSeal')}</th>
              <th>{t(locale, 'pp.weightKg')}</th>
              <th>{t(locale, 'pp.coaNumber')}</th>
              {canViewCost && <th>{t(locale, 'pp.value')}</th>}
              <th>{t(locale, 'pp.status')}</th>
            </tr>
          </thead>
          <tbody>
            {handoffs.map((h) => (
              <tr key={h.id}>
                <td><strong>{h.handoffCode}</strong></td>
                <td>{fmtDate(h.dispatchedOn, locale)}</td>
                <td>{h.recipientName}</td>
                <td>{[h.vehiclePlate, h.sealNumber].filter(Boolean).join(' / ') || '—'}</td>
                <td>{fmtNum(h.totalWeightKg, locale, 1)}</td>
                <td>{h.coaNumber ?? '—'}</td>
                {canViewCost && <td>{h.totalValueIdr == null ? '—' : fmtNum(h.totalValueIdr, locale, 0)}</td>}
                <td>
                  <Badge tone={h.status === 'recalled' ? 'bad' : h.status === 'received' ? 'ok' : 'info'}>
                    {t(locale, `pp.handoff.${h.status}`)}
                  </Badge>
                </td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      ))}
    </div>
  )
}

export default function PostProductionPanel({ farm, locale }: { farm: Farm; locale: Locale }) {
  const [tab, setTab] = useState<PostProdTab>('storage')
  const [summary, setSummary] = useState<PostProdSummary>({
    storageUnits: 0, totalStoredKg: 0, sensorAlertUnits: 0, gradingRuns: 0,
    processingRuns: 0, coaPassCount: 0, coaFailCount: 0, handoffsDispatched: 0,
  })
  const [units, setUnits] = useState<StorageUnit[]>([])
  const [gradingRuns, setGradingRuns] = useState<GradingRun[]>([])
  const [processingRuns, setProcessingRuns] = useState<ProcessingRun[]>([])
  const [coas, setCoas] = useState<CoaRecord[]>([])
  const [handoffs, setHandoffs] = useState<BulkHandoff[]>([])
  const [lots, setLots] = useState<ProductionLot[]>([])
  const [recallLotId, setRecallLotId] = useState('')
  const [recallTrace, setRecallTrace] = useState<RecallTrace | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  const [unitForm, setUnitForm] = useState({ code: '', name: '', unitKind: 'silo', capacityKg: '' })
  const [moveForm, setMoveForm] = useState({
    unitId: '', traceLotId: '', movementType: 'deposit', quantityKg: '', note: '',
  })
  const [gradingForm, setGradingForm] = useState<{
    runCode: string
    sourceLotId: string
    storageUnitId: string
    gradedOn: string
    inputKg: string
    rejectedKg: string
    notes: string
    outputs: GradingLineDraft[]
  }>({
    runCode: '',
    sourceLotId: '',
    storageUnitId: '',
    gradedOn: farmTodayIso(farm.timezone),
    inputKg: '',
    rejectedKg: '0',
    notes: '',
    outputs: [{ grade: '', containerType: 'sack', packageCount: '', quantityKg: '' }],
  })
  const [procForm, setProcForm] = useState({
    runCode: '', processType: 'milling', inputLotId: '', inputKg: '', productCode: 'CPO', grade: 'A', outputKg: '', lossKg: '', storageUnitId: '',
  })
  const [coaForm, setCoaForm] = useState({
    coaNumber: '', traceLotId: '', labName: '', status: 'pass', moisturePct: '', impuritiesPct: '', ffaPct: '',
  })
  const [handoffForm, setHandoffForm] = useState({
    handoffCode: '', recipientName: '', vehiclePlate: '', sealNumber: '', lotId: '', qtyKg: '', coaId: '',
  })

  const canManage = atLeast(farm.role, 'manager')
  const canSupervise = atLeast(farm.role, 'supervisor')

  const load = useCallback(async () => {
    setError('')
    try {
      const [s, u, g, p, c, h, lotPage] = await Promise.all([
        api.ppSummary(farm.id),
        api.ppStorageUnits(farm.id),
        api.ppGradingRuns(farm.id),
        api.ppProcessingRuns(farm.id),
        api.ppCoas(farm.id),
        api.ppHandoffs(farm.id),
        fetchAll((offset) => api.lots(farm.id, { limit: 200, offset }), 200),
      ])
      setSummary(s); setUnits(u); setGradingRuns(g); setProcessingRuns(p); setCoas(c); setHandoffs(h); setLots(lotPage.rows)
    } catch (e) { setError(message(e)) }
  }, [farm.id])

  useEffect(() => { void load() }, [load])

  const submitUnit = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true); setError('')
    try {
      await api.createPpStorageUnit(farm.id, {
        code: unitForm.code.trim(), name: unitForm.name.trim(), unitKind: unitForm.unitKind,
        capacityKg: unitForm.capacityKg ? Number(unitForm.capacityKg) : null,
      }, makeIdempotencyKey())
      setUnitForm({ code: '', name: '', unitKind: 'silo', capacityKg: '' })
      await load()
    } catch (err) { setError(message(err)) } finally { setBusy(false) }
  }

  const submitMovement = async (e: FormEvent) => {
    e.preventDefault()
    const targetUnitId = moveForm.unitId || units[0]?.id || ''
    const qty = Number(moveForm.quantityKg)
    if (!targetUnitId || !moveForm.traceLotId.trim() || !Number.isFinite(qty) || qty === 0) return
    setBusy(true); setError('')
    try {
      await api.recordPpStorageMovement(farm.id, targetUnitId, {
        traceLotId: moveForm.traceLotId.trim(),
        movementType: moveForm.movementType,
        quantityKg: qty,
        note: moveForm.note.trim() || null,
      }, makeIdempotencyKey())
      setMoveForm((cur) => ({ ...cur, traceLotId: '', quantityKg: '', note: '' }))
      await load()
    } catch (err) { setError(message(err)) } finally { setBusy(false) }
  }

  const gradingBalanced = isGradingBalanced(gradingForm.inputKg, gradingForm.rejectedKg, gradingForm.outputs)

  const submitGrading = async (e: FormEvent) => {
    e.preventDefault()
    if (!gradingBalanced || !gradingForm.runCode.trim() || !gradingForm.sourceLotId.trim()) return
    setBusy(true); setError('')
    try {
      await api.createPpGradingRun(farm.id, {
        runCode: gradingForm.runCode.trim(),
        sourceLotId: gradingForm.sourceLotId.trim(),
        storageUnitId: gradingForm.storageUnitId || null,
        gradedOn: gradingForm.gradedOn,
        inputKg: Number(gradingForm.inputKg),
        rejectedKg: gradingForm.rejectedKg.trim() === '' ? 0 : Number(gradingForm.rejectedKg),
        outputs: gradingForm.outputs.map((line) => ({
          grade: line.grade.trim(),
          containerType: line.containerType,
          packageCount: line.packageCount.trim() === '' ? null : Number(line.packageCount),
          quantityKg: Number(line.quantityKg),
        })),
        notes: gradingForm.notes.trim() || null,
      }, makeIdempotencyKey())
      setGradingForm({
        runCode: '',
        sourceLotId: '',
        storageUnitId: '',
        gradedOn: farmTodayIso(farm.timezone),
        inputKg: '',
        rejectedKg: '0',
        notes: '',
        outputs: [{ grade: '', containerType: 'sack', packageCount: '', quantityKg: '' }],
      })
      await load()
    } catch (err) { setError(message(err)) } finally { setBusy(false) }
  }

  const procBalanced = (() => {
    const inp = Number(procForm.inputKg)
    const out = Number(procForm.outputKg)
    const loss = Number(procForm.lossKg)
    return inp > 0 && out >= 0 && loss >= 0 && Math.abs(inp - (out + loss)) <= 0.001
  })()

  const submitProcessing = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true); setError('')
    try {
      await api.createPpProcessingRun(farm.id, {
        runCode: procForm.runCode.trim(), processType: procForm.processType, processedOn: farmTodayIso(farm.timezone),
        lossKg: Number(procForm.lossKg),
        inputs: [{ inputLotId: procForm.inputLotId.trim(), quantityKg: Number(procForm.inputKg) }],
        outputs: [{
          productCode: procForm.productCode.trim(), grade: procForm.grade.trim() || null,
          quantityKg: Number(procForm.outputKg), storageUnitId: procForm.storageUnitId || null,
        }],
      }, makeIdempotencyKey())
      setProcForm((cur) => ({ ...cur, runCode: '', inputLotId: '', inputKg: '', outputKg: '', lossKg: '' }))
      await load()
    } catch (err) { setError(message(err)) } finally { setBusy(false) }
  }

  const submitCoa = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true); setError('')
    try {
      await api.recordPpCoa(farm.id, {
        coaNumber: coaForm.coaNumber.trim(), traceLotId: coaForm.traceLotId.trim(),
        labName: coaForm.labName.trim(), testedOn: farmTodayIso(farm.timezone), status: coaForm.status,
        moisturePct: coaForm.moisturePct ? Number(coaForm.moisturePct) : null,
        impuritiesPct: coaForm.impuritiesPct ? Number(coaForm.impuritiesPct) : null,
        ffaPct: coaForm.ffaPct ? Number(coaForm.ffaPct) : null,
      }, makeIdempotencyKey())
      setCoaForm((cur) => ({ ...cur, coaNumber: '', traceLotId: '', moisturePct: '', impuritiesPct: '', ffaPct: '' }))
      await load()
    } catch (err) { setError(message(err)) } finally { setBusy(false) }
  }

  const runRecall = async (e: FormEvent) => {
    e.preventDefault()
    if (!recallLotId.trim()) return
    setBusy(true); setError('')
    try {
      setRecallTrace(await api.ppRecallTrace(farm.id, recallLotId.trim()))
    } catch (err) { setError(message(err)) } finally { setBusy(false) }
  }

  const quarantineRecall = async () => {
    if (!recallTrace) return
    const reason = window.prompt(t(locale, 'pp.recallReasonPrompt'))
    if (!reason || !reason.trim()) return
    setBusy(true); setError('')
    try {
      setRecallTrace(await api.quarantinePpRecall(farm.id, recallTrace.rootLotId, reason.trim(), makeIdempotencyKey()))
      await load()
    } catch (err) { setError(message(err)) } finally { setBusy(false) }
  }

  const submitHandoff = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true); setError('')
    try {
      await api.createPpHandoff(farm.id, {
        handoffCode: handoffForm.handoffCode.trim(),
        recipientName: handoffForm.recipientName.trim(),
        dispatchedOn: farmTodayIso(farm.timezone),
        vehiclePlate: handoffForm.vehiclePlate.trim() || null,
        sealNumber: handoffForm.sealNumber.trim() || null,
        coaId: handoffForm.coaId || null,
        lots: [{ inputLotId: handoffForm.lotId.trim(), quantityKg: Number(handoffForm.qtyKg) }],
      }, makeIdempotencyKey())
      setHandoffForm((cur) => ({ ...cur, handoffCode: '', vehiclePlate: '', sealNumber: '', lotId: '', qtyKg: '' }))
      await load()
    } catch (err) { setError(message(err)) } finally { setBusy(false) }
  }

  const exportCsv = () => {
    if (tab === 'handoffs') {
      downloadCsv(`handoffs-${farm.code}.csv`, handoffs.map((h) => ({
        handoffCode: h.handoffCode, dispatchedOn: h.dispatchedOn, recipientName: h.recipientName,
        vehiclePlate: h.vehiclePlate, sealNumber: h.sealNumber, totalWeightKg: h.totalWeightKg,
        coaNumber: h.coaNumber, status: h.status,
      })))
    } else if (tab === 'processing') {
      downloadCsv(`processing-${farm.code}.csv`, processingRuns.map((p) => ({
        runCode: p.runCode, processedOn: p.processedOn, processType: p.processType,
        totalInputKg: p.totalInputKg, totalOutputKg: p.totalOutputKg, lossKg: p.lossKg, yieldPct: p.yieldPct,
      })))
    } else if (tab === 'coa') {
      downloadCsv(`coa-${farm.code}.csv`, coas.map((c) => ({
        coaNumber: c.coaNumber, testedOn: c.testedOn, lotCode: c.lotCode, labName: c.labName,
        status: c.status, moisturePct: c.moisturePct, impuritiesPct: c.impuritiesPct, ffaPct: c.ffaPct,
      })))
    } else if (tab === 'storage') {
      downloadCsv(`storage-units-${farm.code}.csv`, units.map((u) => ({
        code: u.code, name: u.name, unitKind: u.unitKind, onHandKg: u.onHandKg,
        capacityKg: u.capacityKg, sensorAlert: u.sensorOutOfRange ? 'yes' : 'no',
      })))
    }
  }

  return (
    <section className="page space-y-4">
      <PageHeader title={t(locale, 'pp.heading')} />
      {error && <Notice tone="error">{error}</Notice>}

      <SegmentedTabs<PostProdTab>
        label={t(locale, 'pp.heading')}
        value={tab}
        onChange={setTab}
        tabs={(['storage', 'processing', 'coa', 'recall', 'handoffs'] as const).map((id) => ({
          id, label: t(locale, `pp.tab.${id}`),
        }))}
      />

      {tab === 'recall' && (
        <Card>
          <form className="flex flex-wrap items-end gap-2" onSubmit={(e) => void runRecall(e)}>
            <LotCodePicker
              lots={lots}
              value={recallLotId}
              onChange={setRecallLotId}
              label={t(locale, 'pp.recallLotLabel')}
              locale={locale}
              required
              idPrefix="pp-recall-lot"
            />
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'pp.recallRun')}</Button>
          </form>
        </Card>
      )}

      <PostProductionView
        locale={locale}
        tab={tab}
        summary={summary}
        units={units}
        gradingRuns={gradingRuns}
        processingRuns={processingRuns}
        coas={coas}
        recallTrace={recallTrace}
        handoffs={handoffs}
        canViewCost={canManage}
        onQuarantineRecall={canManage && recallTrace ? () => void quarantineRecall() : undefined}
        onExport={tab === 'recall' ? undefined : exportCsv}
      />

      {tab === 'storage' && canManage && (
        <Card>
          <SectionHeader title={t(locale, 'pp.addUnit')} />
          <form className="form-grid" onSubmit={(e) => void submitUnit(e)}>
            <label>{t(locale, 'pp.code')}<input required maxLength={40} value={unitForm.code} onChange={(e) => setUnitForm((v) => ({ ...v, code: e.target.value }))} /></label>
            <label>{t(locale, 'pp.name')}<input required maxLength={120} value={unitForm.name} onChange={(e) => setUnitForm((v) => ({ ...v, name: e.target.value }))} /></label>
            <label>{t(locale, 'pp.kind')}<select value={unitForm.unitKind} onChange={(e) => setUnitForm((v) => ({ ...v, unitKind: e.target.value }))}>
              {UNIT_KINDS.map((k) => <option key={k} value={k}>{t(locale, `pp.kind.${k}`)}</option>)}
            </select></label>
            <label>{t(locale, 'pp.capacityKg')}<input type="number" min="0.001" step="any" value={unitForm.capacityKg} onChange={(e) => setUnitForm((v) => ({ ...v, capacityKg: e.target.value }))} /></label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>
        </Card>
      )}

      {tab === 'storage' && canSupervise && units.length > 0 && (
        <Card>
          <SectionHeader title={t(locale, 'pp.addMovement')} />
          <form className="form-grid" onSubmit={(e) => void submitMovement(e)}>
            <label>{t(locale, 'pp.storageUnit')}
              <select required value={moveForm.unitId || units[0]?.id || ''} onChange={(e) => setMoveForm((v) => ({ ...v, unitId: e.target.value }))}>
                {units.map((u) => <option key={u.id} value={u.id}>{u.code} · {u.name}</option>)}
              </select>
            </label>
            <LotCodePicker
              lots={lots}
              value={moveForm.traceLotId}
              onChange={(traceLotId) => setMoveForm((v) => ({ ...v, traceLotId }))}
              label={t(locale, 'pp.lotId')}
              locale={locale}
              required
              idPrefix="pp-move-lot"
            />
            <label>{t(locale, 'pp.moveType')}
              <select value={moveForm.movementType} onChange={(e) => setMoveForm((v) => ({ ...v, movementType: e.target.value }))}>
                {MOVE_TYPES.map((k) => <option key={k} value={k}>{t(locale, `pp.moveType.${k}`)}</option>)}
              </select>
            </label>
            <label>{t(locale, 'pp.quantityKg')}
              <input
                type="number"
                step="any"
                min={moveForm.movementType === 'adjustment' ? undefined : '0.001'}
                required
                value={moveForm.quantityKg}
                onChange={(e) => setMoveForm((v) => ({ ...v, quantityKg: e.target.value }))}
              />
              {moveForm.movementType === 'adjustment' && <span className="muted text-xs">{t(locale, 'pp.moveAdjustHint')}</span>}
            </label>
            <label>{t(locale, 'pp.note')}<input maxLength={1000} value={moveForm.note} onChange={(e) => setMoveForm((v) => ({ ...v, note: e.target.value }))} /></label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>
        </Card>
      )}

      {tab === 'storage' && canSupervise && (
        <Card className="space-y-3">
          <SectionHeader title={t(locale, 'pp.addGrading')} />
          <form className="space-y-3" onSubmit={(e) => void submitGrading(e)}>
            <div className="form-grid">
              <label>{t(locale, 'pp.runCode')}<input required maxLength={40} value={gradingForm.runCode} onChange={(e) => setGradingForm((v) => ({ ...v, runCode: e.target.value }))} /></label>
              <label>{t(locale, 'pp.gradedOn')}<input type="date" required value={gradingForm.gradedOn} onChange={(e) => setGradingForm((v) => ({ ...v, gradedOn: e.target.value }))} /></label>
              <LotCodePicker
                lots={lots}
                value={gradingForm.sourceLotId}
                onChange={(sourceLotId) => setGradingForm((v) => ({ ...v, sourceLotId }))}
                label={t(locale, 'pp.sourceLot')}
                locale={locale}
                required
                idPrefix="pp-grading-lot"
              />
              <label>{t(locale, 'pp.storageUnit')}
                <select value={gradingForm.storageUnitId} onChange={(e) => setGradingForm((v) => ({ ...v, storageUnitId: e.target.value }))}>
                  <option value="">{t(locale, 'common.none')}</option>
                  {units.map((u) => <option key={u.id} value={u.id}>{u.code} · {u.name}</option>)}
                </select>
              </label>
              <label>{t(locale, 'pp.inputKg')}<input type="number" min="0.001" step="any" required value={gradingForm.inputKg} onChange={(e) => setGradingForm((v) => ({ ...v, inputKg: e.target.value }))} /></label>
              <label>{t(locale, 'pp.rejectedKg')}<input type="number" min="0" step="any" value={gradingForm.rejectedKg} onChange={(e) => setGradingForm((v) => ({ ...v, rejectedKg: e.target.value }))} /></label>
              <label>{t(locale, 'pp.note')}<input maxLength={1000} value={gradingForm.notes} onChange={(e) => setGradingForm((v) => ({ ...v, notes: e.target.value }))} /></label>
            </div>
            <div className="space-y-2">
              <strong className="block text-sm">{t(locale, 'pp.outputsTitle')}</strong>
              {gradingForm.outputs.map((line, idx) => (
                <div key={idx} className="form-grid">
                  <label>{t(locale, 'pp.grade')}<input required maxLength={40} value={line.grade} onChange={(e) => setGradingForm((v) => ({
                    ...v,
                    outputs: v.outputs.map((item, i) => (i === idx ? { ...item, grade: e.target.value } : item)),
                  }))} /></label>
                  <label>{t(locale, 'pp.container')}
                    <select value={line.containerType} onChange={(e) => setGradingForm((v) => ({
                      ...v,
                      outputs: v.outputs.map((item, i) => (i === idx ? { ...item, containerType: e.target.value } : item)),
                    }))}>
                      {CONTAINERS.map((c) => <option key={c} value={c}>{t(locale, `pp.container.${c}`)}</option>)}
                    </select>
                  </label>
                  <label>{t(locale, 'pp.packageCount')}<input type="number" min="1" step="1" value={line.packageCount} onChange={(e) => setGradingForm((v) => ({
                    ...v,
                    outputs: v.outputs.map((item, i) => (i === idx ? { ...item, packageCount: e.target.value } : item)),
                  }))} /></label>
                  <label>{t(locale, 'pp.quantityKg')}<input type="number" min="0.001" step="any" required value={line.quantityKg} onChange={(e) => setGradingForm((v) => ({
                    ...v,
                    outputs: v.outputs.map((item, i) => (i === idx ? { ...item, quantityKg: e.target.value } : item)),
                  }))} /></label>
                  {gradingForm.outputs.length > 1 && (
                    <Button type="button" variant="secondary" onClick={() => setGradingForm((v) => ({
                      ...v,
                      outputs: v.outputs.filter((_, i) => i !== idx),
                    }))}>{t(locale, 'pp.removeOutputLine')}</Button>
                  )}
                </div>
              ))}
              <div className="flex flex-wrap items-center gap-2">
                <Button type="button" variant="secondary" onClick={() => setGradingForm((v) => ({
                  ...v,
                  outputs: [...v.outputs, { grade: '', containerType: 'sack', packageCount: '', quantityKg: '' }],
                }))}>{t(locale, 'pp.addOutputLine')}</Button>
                {gradingForm.inputKg && (
                  <Badge tone={gradingBalanced ? 'ok' : 'bad'}>{t(locale, gradingBalanced ? 'pp.balanceOk' : 'pp.balanceBad')}</Badge>
                )}
                <Button type="submit" variant="primary" disabled={busy || !gradingBalanced}>{t(locale, 'ui.save')}</Button>
              </div>
            </div>
          </form>
        </Card>
      )}

      {tab === 'processing' && canSupervise && (
        <Card>
          <SectionHeader title={t(locale, 'pp.addProcessing')} />
          <form className="form-grid" onSubmit={(e) => void submitProcessing(e)}>
            <label>{t(locale, 'pp.runCode')}<input required maxLength={40} value={procForm.runCode} onChange={(e) => setProcForm((v) => ({ ...v, runCode: e.target.value }))} /></label>
            <label>{t(locale, 'pp.processType')}<select value={procForm.processType} onChange={(e) => setProcForm((v) => ({ ...v, processType: e.target.value }))}>
              {PROCESS_TYPES.map((k) => <option key={k} value={k}>{t(locale, `pp.proc.${k}`)}</option>)}
            </select></label>
            <LotCodePicker
              lots={lots}
              value={procForm.inputLotId}
              onChange={(inputLotId) => setProcForm((v) => ({ ...v, inputLotId }))}
              label={t(locale, 'pp.lotId')}
              locale={locale}
              required
              idPrefix="pp-proc-lot"
            />
            <label>{t(locale, 'pp.inputKg')}<input type="number" min="0.001" step="any" required value={procForm.inputKg} onChange={(e) => setProcForm((v) => ({ ...v, inputKg: e.target.value }))} /></label>
            <label>{t(locale, 'pp.productCode')}<input required maxLength={60} value={procForm.productCode} onChange={(e) => setProcForm((v) => ({ ...v, productCode: e.target.value }))} /></label>
            <label>{t(locale, 'pp.outputKg')}<input type="number" min="0.001" step="any" required value={procForm.outputKg} onChange={(e) => setProcForm((v) => ({ ...v, outputKg: e.target.value }))} /></label>
            <label>{t(locale, 'pp.lossKg')}<input type="number" min="0" step="any" required value={procForm.lossKg} onChange={(e) => setProcForm((v) => ({ ...v, lossKg: e.target.value }))} /></label>
            <div>
              {procForm.inputKg && procForm.outputKg && procForm.lossKg && (
                <Badge tone={procBalanced ? 'ok' : 'bad'}>{t(locale, procBalanced ? 'pp.balanceOk' : 'pp.balanceBad')}</Badge>
              )}
            </div>
            <Button type="submit" variant="primary" disabled={busy || !procBalanced}>{t(locale, 'ui.save')}</Button>
          </form>
        </Card>
      )}

      {tab === 'coa' && canSupervise && (
        <Card>
          <SectionHeader title={t(locale, 'pp.addCoa')} />
          <form className="form-grid" onSubmit={(e) => void submitCoa(e)}>
            <label>{t(locale, 'pp.coaNumber')}<input required maxLength={60} value={coaForm.coaNumber} onChange={(e) => setCoaForm((v) => ({ ...v, coaNumber: e.target.value }))} /></label>
            <LotCodePicker
              lots={lots}
              value={coaForm.traceLotId}
              onChange={(traceLotId) => setCoaForm((v) => ({ ...v, traceLotId }))}
              label={t(locale, 'pp.lotId')}
              locale={locale}
              required
              idPrefix="pp-coa-lot"
            />
            <label>{t(locale, 'pp.labName')}<input required maxLength={160} value={coaForm.labName} onChange={(e) => setCoaForm((v) => ({ ...v, labName: e.target.value }))} /></label>
            <label>{t(locale, 'pp.status')}<select value={coaForm.status} onChange={(e) => setCoaForm((v) => ({ ...v, status: e.target.value }))}>
              {COA_STATUSES.map((s) => <option key={s} value={s}>{t(locale, `pp.coa.${s}`)}</option>)}
            </select></label>
            <label>{t(locale, 'pp.moisture')}<input type="number" min="0" max="100" step="any" value={coaForm.moisturePct} onChange={(e) => setCoaForm((v) => ({ ...v, moisturePct: e.target.value }))} /></label>
            <label>{t(locale, 'pp.impurities')}<input type="number" min="0" max="100" step="any" value={coaForm.impuritiesPct} onChange={(e) => setCoaForm((v) => ({ ...v, impuritiesPct: e.target.value }))} /></label>
            <label>{t(locale, 'pp.ffa')}<input type="number" min="0" max="100" step="any" value={coaForm.ffaPct} onChange={(e) => setCoaForm((v) => ({ ...v, ffaPct: e.target.value }))} /></label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>
        </Card>
      )}

      {tab === 'handoffs' && canManage && (
        <Card>
          <SectionHeader title={t(locale, 'pp.addHandoff')} />
          <form className="form-grid" onSubmit={(e) => void submitHandoff(e)}>
            <label>{t(locale, 'pp.handoffCode')}<input required maxLength={40} value={handoffForm.handoffCode} onChange={(e) => setHandoffForm((v) => ({ ...v, handoffCode: e.target.value }))} /></label>
            <label>{t(locale, 'pp.recipient')}<input maxLength={160} value={handoffForm.recipientName} onChange={(e) => setHandoffForm((v) => ({ ...v, recipientName: e.target.value }))} /></label>
            <LotCodePicker
              lots={lots}
              value={handoffForm.lotId}
              onChange={(lotId) => setHandoffForm((v) => ({ ...v, lotId }))}
              label={t(locale, 'pp.lotId')}
              locale={locale}
              required
              idPrefix="pp-handoff-lot"
            />
            <label>{t(locale, 'pp.weightKg')}<input type="number" min="0.001" step="any" required value={handoffForm.qtyKg} onChange={(e) => setHandoffForm((v) => ({ ...v, qtyKg: e.target.value }))} /></label>
            <label>{t(locale, 'pp.vehicleSeal')}<input maxLength={40} value={handoffForm.vehiclePlate} onChange={(e) => setHandoffForm((v) => ({ ...v, vehiclePlate: e.target.value }))} /></label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>
        </Card>
      )}
    </section>
  )
}
