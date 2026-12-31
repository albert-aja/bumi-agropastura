import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { downloadCsv } from '../lib/csv'
import { fmtDate, fmtNum } from '../lib/locale'
import { atLeast } from '../lib/roles'
import { makeIdempotencyKey } from '../lib/wizard'
import type { Farm, NurseryBatch, PalmBlockSummary, PlantationStand, PlantationSummary, ReplantingPlan } from '../types/api'
import { CalendarClock, Sprout, Trees, Wheat } from 'lucide-react'
import { Badge, Button, Card, EmptyState, KpiCard, Notice, SectionHeader, SegmentedTabs, TableCard } from './ui'
import { farmTodayIso } from '../lib/farmDate'

type SubTab = 'stands' | 'nursery' | 'replanting'
const COUNT_EVENTS = ['census', 'infill', 'mortality', 'cull', 'replant_clear'] as const
const PLAN_STATUSES = ['planned', 'approved', 'in_progress', 'completed', 'cancelled'] as const
const message = (e: unknown) => (e instanceof Error ? e.message : String(e))
const uid = () => crypto.randomUUID()

export function PlantationView({
  locale,
  subTab,
  summary,
  stands,
  batches,
  plans,
  canViewCost,
  onExport,
  onEditPlan,
}: {
  locale: Locale
  subTab: SubTab
  summary: PlantationSummary
  stands: PlantationStand[]
  batches: NurseryBatch[]
  plans: ReplantingPlan[]
  canViewCost: boolean
  onExport?: () => void
  onEditPlan?: (plan: ReplantingPlan) => void
}) {
  return (
    <div className="space-y-4">
      <div className="kpi-grid">
        <KpiCard icon={Trees} label={t(locale, 'plant.kpiPalms')} value={fmtNum(summary.totalPalms, locale, 0)} />
        <KpiCard icon={Wheat} label={t(locale, 'plant.kpiArea')} value={`${fmtNum(summary.totalAreaHa, locale, 2)} ha`} />
        <KpiCard icon={Sprout} label={t(locale, 'plant.kpiSeedlings')} value={fmtNum(summary.liveSeedlings, locale, 0)} />
        <KpiCard icon={CalendarClock} label={t(locale, 'plant.kpiTarget')} value={fmtNum(summary.totalTargetSeedlings, locale, 0)} />
      </div>

      {canViewCost && summary.costIncomplete && (
        <Notice tone="warn">{t(locale, 'plant.incompleteWarn', { count: summary.unpricedPlanCount })}</Notice>
      )}

      {onExport && (
        <div className="flex justify-end">
          <Button onClick={onExport}>{t(locale, 'plant.exportCsv')}</Button>
        </div>
      )}

      {subTab === 'stands' && (
        <>
          <SectionHeader title={t(locale, 'plant.ageGroupsTitle')} />
          <TableCard>
            <thead>
              <tr>
                <th>{t(locale, 'plant.ageGroup')}</th>
                <th>{t(locale, 'plant.stands')}</th>
                <th>{t(locale, 'plant.areaHa')}</th>
                <th>{t(locale, 'plant.palms')}</th>
              </tr>
            </thead>
            <tbody>
              {summary.ageGroups.map((g) => (
                <tr key={g.ageGroup}>
                  <td>{t(locale, `plant.age.${g.ageGroup}`)}</td>
                  <td>{g.standCount}</td>
                  <td>{fmtNum(g.totalAreaHa, locale, 2)}</td>
                  <td>{fmtNum(g.totalPalms, locale, 0)}</td>
                </tr>
              ))}
            </tbody>
          </TableCard>

          <SectionHeader title={t(locale, 'plant.standsTitle')} />
          {stands.length === 0 ? <EmptyState icon={Trees}>{t(locale, 'plant.standsEmpty')}</EmptyState> : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'plant.block')}</th>
                  <th>{t(locale, 'plant.standCode')}</th>
                  <th>{t(locale, 'plant.plantingYear')}</th>
                  <th>{t(locale, 'plant.ageGroup')}</th>
                  <th>{t(locale, 'plant.areaHa')}</th>
                  <th>{t(locale, 'plant.palms')}</th>
                  <th>{t(locale, 'plant.density')}</th>
                  <th>{t(locale, 'plant.status')}</th>
                </tr>
              </thead>
              <tbody>
                {stands.map((s) => (
                  <tr key={s.id}>
                    <td>{s.blockCode}</td>
                    <td><strong>{s.standCode}</strong>{s.cropVariety && <div className="muted text-xs">{s.cropVariety}</div>}</td>
                    <td>{s.plantingYear} ({s.ageYears}y)</td>
                    <td>{t(locale, `plant.age.${s.ageGroup}`)}</td>
                    <td>{s.areaHa == null ? '—' : fmtNum(s.areaHa, locale, 2)}</td>
                    <td>{fmtNum(s.currentPalmCount, locale, 0)}</td>
                    <td>{s.densityPerHa == null ? '—' : fmtNum(s.densityPerHa, locale, 1)}</td>
                    <td><Badge tone={s.status === 'mature' ? 'ok' : 'warn'}>{t(locale, `plant.status.${s.status}`)}</Badge></td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}
        </>
      )}

      {subTab === 'nursery' && (batches.length === 0 ? <EmptyState icon={Sprout}>{t(locale, 'plant.nurseryEmpty')}</EmptyState> : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'plant.batchCode')}</th>
              <th>{t(locale, 'plant.variety')}</th>
              <th>{t(locale, 'plant.stage')}</th>
              <th>{t(locale, 'plant.sownOn')}</th>
              <th>{t(locale, 'plant.live')}</th>
              <th>{t(locale, 'plant.transplanted')}</th>
              <th>{t(locale, 'plant.survival')}</th>
              {canViewCost && <th>{t(locale, 'plant.unitCost')}</th>}
            </tr>
          </thead>
          <tbody>
            {batches.map((b) => (
              <tr key={b.id}>
                <td><strong>{b.batchCode}</strong></td>
                <td>{b.variety}</td>
                <td><Badge tone={b.stage === 'depleted' ? 'warn' : 'ok'}>{t(locale, `plant.stage.${b.stage}`)}</Badge></td>
                <td>{fmtDate(b.sownOn, locale)}</td>
                <td>{fmtNum(b.liveSeedlings, locale, 0)} / {fmtNum(b.initialSeedlings, locale, 0)}</td>
                <td>{fmtNum(b.transplantedCount, locale, 0)}</td>
                <td>{b.survivalPct == null ? '—' : `${fmtNum(b.survivalPct, locale, 1)}%`}</td>
                {canViewCost && <td>{b.unitCostIdr == null ? '—' : `${fmtNum(b.unitCostIdr, locale)} ${b.currency ?? 'IDR'}`}</td>}
              </tr>
            ))}
          </tbody>
        </TableCard>
      ))}

      {subTab === 'replanting' && (plans.length === 0 ? <EmptyState icon={CalendarClock}>{t(locale, 'plant.plansEmpty')}</EmptyState> : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'plant.planCode')}</th>
              <th>{t(locale, 'plant.block')}</th>
              <th>{t(locale, 'plant.plannedYear')}</th>
              <th>{t(locale, 'plant.targetSeedlings')}</th>
              <th>{t(locale, 'plant.nurseryBatch')}</th>
              <th>{t(locale, 'plant.shortfall')}</th>
              <th>{t(locale, 'plant.status')}</th>
              {canViewCost && <th>{t(locale, 'plant.estCost')}</th>}
              {onEditPlan && <th>{t(locale, 'plant.actions')}</th>}
            </tr>
          </thead>
          <tbody>
            {plans.map((p) => (
              <tr key={p.id}>
                <td><strong>{p.planCode}</strong></td>
                <td>{p.blockCode}{p.standCode && ` / ${p.standCode}`}</td>
                <td>{p.plannedYear}</td>
                <td>{fmtNum(p.targetSeedlings, locale, 0)}</td>
                <td>{p.nurseryBatchCode ?? '—'}</td>
                <td>{p.seedlingShortfall == null ? '—' : p.seedlingShortfall > 0
                  ? <Badge tone="warn">{fmtNum(p.seedlingShortfall, locale, 0)}</Badge>
                  : fmtNum(0, locale, 0)}</td>
                <td><Badge tone={p.status === 'approved' || p.status === 'completed' ? 'ok' : 'warn'}>{t(locale, `plant.planStatus.${p.status}`)}</Badge></td>
                {canViewCost && (
                  <td>{p.estimatedCostIdr == null
                    ? <Badge tone="warn">{t(locale, 'plant.incomplete')}</Badge>
                    : `${fmtNum(p.estimatedCostIdr, locale)} ${p.currency ?? 'IDR'}`}</td>
                )}
                {onEditPlan && (
                  <td>
                    <Button type="button" variant="secondary" onClick={() => onEditPlan(p)}>
                      {t(locale, 'plant.editPlan')}
                    </Button>
                  </td>
                )}
              </tr>
            ))}
          </tbody>
        </TableCard>
      ))}
    </div>
  )
}

export default function PlantationSection({
  farm,
  blocks,
  locale,
}: {
  farm: Farm
  blocks: PalmBlockSummary[]
  locale: Locale
}) {
  const [subTab, setSubTab] = useState<SubTab>('stands')
  const [summary, setSummary] = useState<PlantationSummary | null>(null)
  const [stands, setStands] = useState<PlantationStand[]>([])
  const [batches, setBatches] = useState<NurseryBatch[]>([])
  const [plans, setPlans] = useState<ReplantingPlan[]>([])
  const [err, setErr] = useState('')
  const [busy, setBusy] = useState(false)

  const [blockId, setBlockId] = useState(blocks[0]?.blockId ?? '')
  const [standCode, setStandCode] = useState('')
  const [plantingYear, setPlantingYear] = useState(String(new Date().getFullYear()))
  const [cropVariety, setCropVariety] = useState('')
  const [areaHa, setAreaHa] = useState('')
  const [initialPalmCount, setInitialPalmCount] = useState('')

  const [batchCode, setBatchCode] = useState('')
  const [variety, setVariety] = useState('')
  const [sownOn, setSownOn] = useState(farmTodayIso(farm.timezone))
  const [initialSeedlings, setInitialSeedlings] = useState('')
  const [unitCostIdr, setUnitCostIdr] = useState('')

  const [planCode, setPlanCode] = useState('')
  const [plannedYear, setPlannedYear] = useState(String(new Date().getFullYear() + 1))
  const [targetSeedlings, setTargetSeedlings] = useState('')
  const [planBatchId, setPlanBatchId] = useState('')
  const [estimatedCostIdr, setEstimatedCostIdr] = useState('')

  const [countStandId, setCountStandId] = useState('')
  const [countedOn, setCountedOn] = useState(farmTodayIso(farm.timezone))
  const [countEventType, setCountEventType] = useState<string>('census')
  const [countValue, setCountValue] = useState('')
  const [countReason, setCountReason] = useState('')

  const [editingPlan, setEditingPlan] = useState<ReplantingPlan | null>(null)
  const [editPlanStatus, setEditPlanStatus] = useState('')
  const [editPlanBatchId, setEditPlanBatchId] = useState('')
  const [editPlanCost, setEditPlanCost] = useState('')
  const [editPlanNotes, setEditPlanNotes] = useState('')

  const canSupervise = atLeast(farm.role, 'supervisor')
  const canManage = atLeast(farm.role, 'manager')

  const load = useCallback(async () => {
    const [sum, s, b, p] = await Promise.all([
      api.plantationSummary(farm.id),
      api.plantationStands(farm.id),
      api.nurseryBatches(farm.id),
      api.replantingPlans(farm.id),
    ])
    setSummary(sum); setStands(s); setBatches(b); setPlans(p)
  }, [farm.id])

  useEffect(() => {
    setErr('')
    load().catch((e) => setErr(message(e)))
  }, [load])

  const addStand = async (e: FormEvent) => {
    e.preventDefault()
    if (!blockId || !standCode.trim()) return
    setBusy(true); setErr('')
    try {
      await api.createPlantationStand(farm.id, {
        blockId,
        standCode: standCode.trim(),
        plantingYear: Number(plantingYear),
        cropVariety: cropVariety.trim() || null,
        areaHa: areaHa.trim() ? Number(areaHa) : null,
        initialPalmCount: Number(initialPalmCount || 0),
        status: 'immature',
      }, makeIdempotencyKey())
      setStandCode(''); setCropVariety(''); setAreaHa(''); setInitialPalmCount('')
      await load()
    } catch (ex) { setErr(message(ex)) } finally { setBusy(false) }
  }

  const addBatch = async (e: FormEvent) => {
    e.preventDefault()
    if (!batchCode.trim() || !variety.trim() || !initialSeedlings.trim()) return
    setBusy(true); setErr('')
    try {
      await api.createNurseryBatch(farm.id, {
        batchCode: batchCode.trim(),
        variety: variety.trim(),
        sownOn,
        initialSeedlings: Number(initialSeedlings),
        unitCostIdr: unitCostIdr.trim() ? Number(unitCostIdr) : null,
      }, makeIdempotencyKey())
      setBatchCode(''); setVariety(''); setInitialSeedlings(''); setUnitCostIdr('')
      await load()
    } catch (ex) { setErr(message(ex)) } finally { setBusy(false) }
  }

  const addPlan = async (e: FormEvent) => {
    e.preventDefault()
    if (!blockId || !planCode.trim() || !targetSeedlings.trim()) return
    setBusy(true); setErr('')
    try {
      await api.createReplantingPlan(farm.id, {
        blockId,
        planCode: planCode.trim(),
        plannedYear: Number(plannedYear),
        targetSeedlings: Number(targetSeedlings),
        nurseryBatchId: planBatchId || null,
        estimatedCostIdr: estimatedCostIdr.trim() ? Number(estimatedCostIdr) : null,
      }, makeIdempotencyKey())
      setPlanCode(''); setTargetSeedlings(''); setEstimatedCostIdr('')
      await load()
    } catch (ex) { setErr(message(ex)) } finally { setBusy(false) }
  }

  const recordCount = async (e: FormEvent) => {
    e.preventDefault()
    const targetStandId = countStandId || stands[0]?.id || ''
    const countNum = Number(countValue)
    if (!targetStandId || !Number.isInteger(countNum)) return
    if (countEventType === 'census' ? countNum < 0 : countNum <= 0) return
    setBusy(true); setErr('')
    try {
      await api.recordPalmCount(farm.id, targetStandId, {
        id: uid(),
        countedOn,
        eventType: countEventType,
        count: countNum,
        reason: countReason.trim() || null,
      }, makeIdempotencyKey())
      setCountValue(''); setCountReason('')
      await load()
    } catch (ex) { setErr(message(ex)) } finally { setBusy(false) }
  }

  const startEditPlan = (plan: ReplantingPlan) => {
    setEditingPlan(plan)
    setEditPlanStatus(plan.status)
    setEditPlanBatchId(plan.nurseryBatchId ?? '')
    setEditPlanCost(plan.estimatedCostIdr == null ? '' : String(plan.estimatedCostIdr))
    setEditPlanNotes(plan.notes ?? '')
  }

  const saveEditPlan = async (e: FormEvent) => {
    e.preventDefault()
    if (!editingPlan) return
    setBusy(true); setErr('')
    try {
      const body: Record<string, unknown> = { status: editPlanStatus, notes: editPlanNotes.trim() }
      if (editPlanBatchId && editPlanBatchId !== (editingPlan.nurseryBatchId ?? '')) {
        body.nurseryBatchId = editPlanBatchId
      }
      if (editPlanCost.trim() !== '') {
        const parsed = Number(editPlanCost)
        if (Number.isFinite(parsed) && parsed >= 0) body.estimatedCostIdr = parsed
      }
      await api.updateReplantingPlan(farm.id, editingPlan.id, body)
      setEditingPlan(null)
      await load()
    } catch (ex) { setErr(message(ex)) } finally { setBusy(false) }
  }

  const exportCsv = () => {
    if (subTab === 'stands') {
      downloadCsv('plantation-stands.csv', stands.map((s) => ({
        blockCode: s.blockCode, standCode: s.standCode, plantingYear: s.plantingYear,
        ageGroup: s.ageGroup, areaHa: s.areaHa, currentPalmCount: s.currentPalmCount,
        densityPerHa: s.densityPerHa, status: s.status,
      })))
    } else if (subTab === 'nursery') {
      downloadCsv('nursery-batches.csv', batches.map((b) => ({
        batchCode: b.batchCode, variety: b.variety, stage: b.stage, sownOn: b.sownOn,
        initialSeedlings: b.initialSeedlings, liveSeedlings: b.liveSeedlings,
        transplantedCount: b.transplantedCount, survivalPct: b.survivalPct, unitCostIdr: b.unitCostIdr,
      })))
    } else {
      downloadCsv('replanting-plans.csv', plans.map((p) => ({
        planCode: p.planCode, blockCode: p.blockCode, plannedYear: p.plannedYear,
        targetSeedlings: p.targetSeedlings, nurseryBatchCode: p.nurseryBatchCode,
        seedlingShortfall: p.seedlingShortfall, status: p.status, estimatedCostIdr: p.estimatedCostIdr,
        incomplete: p.estimatedCostIdr === null ? 'yes' : 'no',
      })))
    }
  }

  const quickTransplant = async (batchId: string) => {
    if (stands.length === 0) return
    setBusy(true); setErr('')
    try {
      await api.recordNurseryMovement(farm.id, batchId, {
        id: uid(), movedOn: farmTodayIso(farm.timezone), movementType: 'transplant_out',
        quantity: 1, destBlockId: stands[0].blockId, destStandId: stands[0].id,
      }, makeIdempotencyKey())
      await load()
    } catch (ex) { setErr(message(ex)) } finally { setBusy(false) }
  }
  void quickTransplant

  return (
    <div className="space-y-4">
      <SegmentedTabs<SubTab>
        label={t(locale, 'palm.tabPlantation')}
        value={subTab}
        onChange={setSubTab}
        tabs={[
          { id: 'stands', label: t(locale, 'plant.tabStands') },
          { id: 'nursery', label: t(locale, 'plant.tabNursery') },
          { id: 'replanting', label: t(locale, 'plant.tabReplanting') },
        ]}
      />

      {subTab === 'stands' && canSupervise && (
        <Card>
          <SectionHeader title={t(locale, 'plant.newStand')} />
          <form className="form-grid" onSubmit={(e) => void addStand(e)}>
            <label>{t(locale, 'plant.block')}
              <select required value={blockId} onChange={(e) => setBlockId(e.target.value)}>
                {blocks.map((b) => <option key={b.blockId} value={b.blockId}>{b.blockCode} · {b.blockName}</option>)}
              </select>
            </label>
            <label>{t(locale, 'plant.standCode')}<input required maxLength={40} value={standCode} onChange={(e) => setStandCode(e.target.value)} /></label>
            <label>{t(locale, 'plant.plantingYear')}<input type="number" min="1950" max="2100" required value={plantingYear} onChange={(e) => setPlantingYear(e.target.value)} /></label>
            <label>{t(locale, 'plant.variety')}<input maxLength={120} value={cropVariety} onChange={(e) => setCropVariety(e.target.value)} /></label>
            <label>{t(locale, 'plant.areaHa')}<input type="number" min="0.001" step="any" value={areaHa} onChange={(e) => setAreaHa(e.target.value)} /></label>
            <label>{t(locale, 'plant.palms')}<input type="number" min="0" required value={initialPalmCount} onChange={(e) => setInitialPalmCount(e.target.value)} /></label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>
        </Card>
      )}

      {subTab === 'stands' && canSupervise && stands.length > 0 && (
        <Card>
          <SectionHeader title={t(locale, 'plant.recordCount')} />
          <form className="form-grid" onSubmit={(e) => void recordCount(e)}>
            <label>{t(locale, 'plant.stand')}
              <select required value={countStandId || stands[0]?.id || ''} onChange={(e) => setCountStandId(e.target.value)}>
                {stands.map((s) => (
                  <option key={s.id} value={s.id}>{s.blockCode} · {s.standCode} ({fmtNum(s.currentPalmCount, locale, 0)})</option>
                ))}
              </select>
            </label>
            <label>{t(locale, 'plant.countedOn')}<input type="date" required value={countedOn} onChange={(e) => setCountedOn(e.target.value)} /></label>
            <label>{t(locale, 'plant.countEvent')}
              <select value={countEventType} onChange={(e) => setCountEventType(e.target.value)}>
                {COUNT_EVENTS.map((ev) => <option key={ev} value={ev}>{t(locale, `plant.countEvent.${ev}`)}</option>)}
              </select>
            </label>
            <label>{t(locale, 'plant.count')}
              <input
                type="number"
                min={countEventType === 'census' ? '0' : '1'}
                step="1"
                required
                value={countValue}
                onChange={(e) => setCountValue(e.target.value)}
              />
              <span className="muted text-xs">{t(locale, countEventType === 'census' ? 'plant.countCensusHint' : 'plant.countDeltaHint')}</span>
            </label>
            <label>{t(locale, 'plant.reason')}<input maxLength={500} value={countReason} onChange={(e) => setCountReason(e.target.value)} /></label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>
        </Card>
      )}

      {subTab === 'nursery' && canSupervise && (
        <Card>
          <SectionHeader title={t(locale, 'plant.newBatch')} />
          <form className="form-grid" onSubmit={(e) => void addBatch(e)}>
            <label>{t(locale, 'plant.batchCode')}<input required maxLength={40} value={batchCode} onChange={(e) => setBatchCode(e.target.value)} /></label>
            <label>{t(locale, 'plant.variety')}<input required maxLength={120} value={variety} onChange={(e) => setVariety(e.target.value)} /></label>
            <label>{t(locale, 'plant.sownOn')}<input type="date" required value={sownOn} onChange={(e) => setSownOn(e.target.value)} /></label>
            <label>{t(locale, 'plant.initialSeedlings')}<input type="number" min="1" required value={initialSeedlings} onChange={(e) => setInitialSeedlings(e.target.value)} /></label>
            <label>{t(locale, 'plant.unitCost')}<input type="number" min="0" step="any" value={unitCostIdr} onChange={(e) => setUnitCostIdr(e.target.value)} /></label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>
        </Card>
      )}

      {subTab === 'replanting' && canManage && (
        <Card>
          <SectionHeader title={t(locale, 'plant.newPlan')} />
          <form className="form-grid" onSubmit={(e) => void addPlan(e)}>
            <label>{t(locale, 'plant.block')}
              <select required value={blockId} onChange={(e) => setBlockId(e.target.value)}>
                {blocks.map((b) => <option key={b.blockId} value={b.blockId}>{b.blockCode} · {b.blockName}</option>)}
              </select>
            </label>
            <label>{t(locale, 'plant.planCode')}<input required maxLength={40} value={planCode} onChange={(e) => setPlanCode(e.target.value)} /></label>
            <label>{t(locale, 'plant.plannedYear')}<input type="number" min="2000" max="2100" required value={plannedYear} onChange={(e) => setPlannedYear(e.target.value)} /></label>
            <label>{t(locale, 'plant.targetSeedlings')}<input type="number" min="1" required value={targetSeedlings} onChange={(e) => setTargetSeedlings(e.target.value)} /></label>
            <label>{t(locale, 'plant.nurseryBatch')}
              <select value={planBatchId} onChange={(e) => setPlanBatchId(e.target.value)}>
                <option value="">{t(locale, 'common.none')}</option>
                {batches.map((b) => <option key={b.id} value={b.id}>{b.batchCode} ({b.liveSeedlings})</option>)}
              </select>
            </label>
            <label>{t(locale, 'plant.estCost')}<input type="number" min="0" step="any" value={estimatedCostIdr} onChange={(e) => setEstimatedCostIdr(e.target.value)} /></label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>
        </Card>
      )}

      {subTab === 'replanting' && canManage && editingPlan && (
        <Card>
          <SectionHeader title={t(locale, 'plant.editPlanTitle', { code: `${editingPlan.planCode} (${editingPlan.blockCode})` })} />
          <form className="form-grid" onSubmit={(e) => void saveEditPlan(e)}>
            <label>{t(locale, 'plant.status')}
              <select value={editPlanStatus} onChange={(e) => setEditPlanStatus(e.target.value)}>
                {PLAN_STATUSES.map((s) => <option key={s} value={s}>{t(locale, `plant.planStatus.${s}`)}</option>)}
              </select>
            </label>
            <label>{t(locale, 'plant.nurseryBatch')}
              <select value={editPlanBatchId} onChange={(e) => setEditPlanBatchId(e.target.value)}>
                {!editingPlan.nurseryBatchId && <option value="">{t(locale, 'common.none')}</option>}
                {batches.map((b) => <option key={b.id} value={b.id}>{b.batchCode} ({b.liveSeedlings})</option>)}
              </select>
            </label>
            <label>{t(locale, 'plant.estCost')}<input type="number" min="0" step="any" value={editPlanCost} onChange={(e) => setEditPlanCost(e.target.value)} /></label>
            <label>{t(locale, 'plant.notes')}<input maxLength={1000} value={editPlanNotes} onChange={(e) => setEditPlanNotes(e.target.value)} /></label>
            <div className="flex gap-2">
              <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
              <Button type="button" variant="secondary" disabled={busy} onClick={() => setEditingPlan(null)}>{t(locale, 'ui.cancel')}</Button>
            </div>
          </form>
        </Card>
      )}

      {err && <Notice tone="error">{err}</Notice>}
      {summary && (
        <PlantationView
          locale={locale}
          subTab={subTab}
          summary={summary}
          stands={stands}
          batches={batches}
          plans={plans}
          canViewCost={canSupervise}
          onExport={exportCsv}
          onEditPlan={canManage ? startEditPlan : undefined}
        />
      )}
    </div>
  )
}
