import { useCallback, useEffect, useMemo, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { createLatest } from '../lib/loads'
import { downloadCsv } from '../lib/csv'
import { fmtDate, fmtNum } from '../lib/locale'
import { makeIdempotencyKey } from '../lib/wizard'
import type {
  AllocationPolicy,
  BudgetVariance,
  ContractorJob,
  CostingBatchAnalysis,
  Farm,
  FarmBudget,
  FarmExpense,
  FarmIncome,
  FinanceMarginSummary,
  UnitMargin,
  ZoneSummary,
} from '../types/api'
import { AlertTriangle, Coins, TrendingDown, TrendingUp, Wallet } from 'lucide-react'
import { Badge, Button, Card, EmptyState, KpiCard, Notice, PageHeader, SectionHeader, SegmentedTabs, TableCard, useConfirm } from './ui'
import { BatchCostingCard } from './BatchCostingCard'
import { ReferencePriceCard } from './ReferencePriceCard'
import { farmTodayIso } from '../lib/farmDate'

export type FinanceTab = 'margin' | 'costing' | 'expenses' | 'income' | 'budgets' | 'policy'

const EXPENSE_CATEGORIES = [
  'seed', 'fertilizer', 'chemical', 'feed', 'vet_health', 'labour',
  'fuel_energy', 'repairs', 'land_rent', 'utilities', 'transport', 'overhead', 'other',
] as const
const BUDGET_CATEGORIES = [...EXPENSE_CATEGORIES, 'all'] as const
const INCOME_SOURCES = ['crop_sale', 'palm_ffb', 'livestock_sale', 'milk_egg_wool', 'byproduct', 'other'] as const

const message = (e: unknown) => (e instanceof Error ? e.message : String(e))
const defaultRange = (timeZone?: string) => {
  const to = farmTodayIso(timeZone)
  return { from: `${to.slice(0, 7)}-01`, to }
}

function fmtMoney(v: number | null, currency: string, locale: Locale): string {
  return v === null ? '—' : `${fmtNum(v, locale, 0)} ${currency}`
}

function UnitMarginTable({ rows, currency, locale }: { rows: UnitMargin[]; currency: string; locale: Locale }) {
  return (
    <TableCard>
      <thead>
        <tr>
          <th>{t(locale, 'fin.unit')}</th>
          <th>{t(locale, 'fin.basis')}</th>
          <th>{t(locale, 'fin.income')}</th>
          <th>{t(locale, 'fin.directCost')}</th>
          <th>{t(locale, 'fin.transferCost')}</th>
          <th>{t(locale, 'fin.overhead')}</th>
          <th>{t(locale, 'fin.totalCost')}</th>
          <th>{t(locale, 'fin.margin')}</th>
          <th>{t(locale, 'fin.costPerUnit')}</th>
        </tr>
      </thead>
      <tbody>
        {rows.map((u) => (
          <tr key={u.unitId}>
            <td><strong>{u.label}</strong></td>
            <td>{fmtNum(u.basisValue, locale, 2)} {u.basisUnit}</td>
            <td>{fmtMoney(u.incomeIdr, currency, locale)}</td>
            <td>{fmtMoney(u.directCostIdr, currency, locale)}</td>
            <td>{fmtMoney(u.transferCostIdr, currency, locale)}</td>
            <td>{fmtMoney(u.allocatedOverheadIdr, currency, locale)}</td>
            <td>{u.incomplete ? <Badge tone="warn">{t(locale, 'fin.incomplete')}</Badge> : fmtMoney(u.totalCostIdr, currency, locale)}</td>
            <td>{u.incomplete ? <Badge tone="warn">{t(locale, 'fin.incomplete')}</Badge> : fmtMoney(u.marginIdr, currency, locale)}</td>
            <td>{u.incomplete ? '—' : fmtMoney(u.costPerUnitIdr, currency, locale)}</td>
          </tr>
        ))}
      </tbody>
    </TableCard>
  )
}

/** Pure presentational view exported for SSR tests. */
export function FinanceView({
  locale,
  tab,
  margin,
  expenses,
  incomes,
  variances,
  policy,
  onVoidExpense,
  onVoidIncome,
  onArchiveBudget,
  onExport,
}: {
  locale: Locale
  tab: FinanceTab
  margin: FinanceMarginSummary | null
  expenses: FarmExpense[]
  incomes: FarmIncome[]
  variances: BudgetVariance[]
  policy: AllocationPolicy | null
  onVoidExpense?: (e: FarmExpense) => void
  onVoidIncome?: (i: FarmIncome) => void
  onArchiveBudget?: (budgetId: string) => void
  onExport?: () => void
}) {
  const currency = margin?.currency ?? policy?.currency ?? 'IDR'
  const money = (v: number | null) => fmtMoney(v, currency, locale)
  const reasonText = (reasons: string[]) => reasons.map((r) => t(locale, `fin.reason.${r}` as never)).join(', ')

  return (
    <div className="space-y-4">
      <Notice tone="warn">{t(locale, 'fin.disclaimer')}</Notice>

      {onExport && (
        <div className="flex justify-end">
          <Button onClick={onExport}>{t(locale, 'fin.exportCsv')}</Button>
        </div>
      )}

      {tab === 'margin' && margin && (
        <div className="space-y-4">
          {margin.incomplete && (
            <Notice tone="warn">{t(locale, 'fin.incompleteWarn', { reasons: reasonText(margin.missingReasons) })}</Notice>
          )}
          <div className="kpi-grid">
            <KpiCard icon={TrendingUp} tone="ok" label={t(locale, 'fin.kpiIncome')} value={money(margin.totalIncomeIdr)} />
            <KpiCard icon={Wallet} label={t(locale, 'fin.kpiKnownCost')} value={money(margin.knownTotalCostIdr)} />
            <KpiCard
              icon={margin.incomplete ? AlertTriangle : TrendingDown}
              tone={margin.incomplete ? 'warn' : undefined}
              label={t(locale, 'fin.kpiTotalCost')}
              value={margin.incomplete ? t(locale, 'fin.incomplete') : money(margin.totalCostIdr)}
            />
            <KpiCard
              icon={Coins}
              tone={margin.incomplete ? 'warn' : (margin.marginIdr ?? 0) >= 0 ? 'ok' : 'bad'}
              label={t(locale, 'fin.kpiMargin')}
              value={margin.incomplete ? t(locale, 'fin.incomplete') : money(margin.marginIdr)}
            />
          </div>

          <SectionHeader title={t(locale, 'fin.breakdownTitle')} />
          <TableCard>
            <thead>
              <tr>
                <th>{t(locale, 'fin.costExpenses')}</th>
                <th>{t(locale, 'fin.costStock')}</th>
                <th>{t(locale, 'fin.costLabour')}</th>
                <th>{t(locale, 'fin.costEquipment')}</th>
              </tr>
            </thead>
            <tbody>
              <tr>
                <td>{money(margin.expenseCostIdr)}</td>
                <td>{money(margin.stockIssueCostIdr)}</td>
                <td>{money(margin.labourCostIdr)}</td>
                <td>{money(margin.equipmentCostIdr)}</td>
              </tr>
            </tbody>
          </TableCard>

          <SectionHeader title={t(locale, 'fin.batchMarginTitle')} />
          {margin.batches.length === 0 ? <EmptyState>{t(locale, 'fin.noBatches')}</EmptyState> : (
            <UnitMarginTable rows={margin.batches} currency={currency} locale={locale} />
          )}

          <SectionHeader title={t(locale, 'fin.herdMarginTitle')} />
          {margin.herds.length === 0 ? <EmptyState>{t(locale, 'fin.noHerds')}</EmptyState> : (
            <UnitMarginTable rows={margin.herds} currency={currency} locale={locale} />
          )}
        </div>
      )}

      {tab === 'expenses' && (expenses.length === 0 ? <EmptyState>{t(locale, 'fin.expensesEmpty')}</EmptyState> : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'fin.date')}</th>
              <th>{t(locale, 'fin.category')}</th>
              <th>{t(locale, 'fin.target')}</th>
              <th>{t(locale, 'fin.description')}</th>
              <th>{t(locale, 'fin.vendor')}</th>
              <th>{t(locale, 'fin.amountIdr')}</th>
              {onVoidExpense && <th>{t(locale, 'fin.actions')}</th>}
            </tr>
          </thead>
          <tbody>
            {expenses.map((e) => (
              <tr key={e.id}>
                <td>{fmtDate(e.expenseDate, locale)}</td>
                <td>{t(locale, `fin.cat.${e.category}`)}</td>
                <td>{e.targetLabel}</td>
                <td>
                  {e.description}
                  {e.contractorJobCode && (
                    <div className="mt-1"><Badge tone="flag">{t(locale, 'fin.contractorJobBadge', { code: e.contractorJobCode })}</Badge></div>
                  )}
                </td>
                <td>{e.vendorName ?? '—'}</td>
                <td>{money(e.amountIdr)}</td>
                {onVoidExpense && <td><Button onClick={() => onVoidExpense(e)}>{t(locale, 'fin.void')}</Button></td>}
              </tr>
            ))}
          </tbody>
        </TableCard>
      ))}

      {tab === 'income' && (incomes.length === 0 ? <EmptyState>{t(locale, 'fin.incomeEmpty')}</EmptyState> : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'fin.date')}</th>
              <th>{t(locale, 'fin.sourceType')}</th>
              <th>{t(locale, 'fin.target')}</th>
              <th>{t(locale, 'fin.product')}</th>
              <th>{t(locale, 'fin.buyer')}</th>
              <th>{t(locale, 'fin.amountIdr')}</th>
              {onVoidIncome && <th>{t(locale, 'fin.actions')}</th>}
            </tr>
          </thead>
          <tbody>
            {incomes.map((i) => (
              <tr key={i.id}>
                <td>{fmtDate(i.incomeDate, locale)}</td>
                <td>{t(locale, `fin.src.${i.sourceType}`)}</td>
                <td>{i.targetLabel}</td>
                <td>{i.productLabel}</td>
                <td>{i.buyerName ?? '—'}</td>
                <td>{money(i.amountIdr)}</td>
                {onVoidIncome && <td><Button onClick={() => onVoidIncome(i)}>{t(locale, 'fin.void')}</Button></td>}
              </tr>
            ))}
          </tbody>
        </TableCard>
      ))}

      {tab === 'budgets' && (variances.length === 0 ? <EmptyState>{t(locale, 'fin.budgetsEmpty')}</EmptyState> : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'fin.budgetCode')}</th>
              <th>{t(locale, 'fin.budgetName')}</th>
              <th>{t(locale, 'fin.category')}</th>
              <th>{t(locale, 'fin.planned')}</th>
              <th>{t(locale, 'fin.actual')}</th>
              <th>{t(locale, 'fin.variance')}</th>
              <th>{t(locale, 'fin.utilization')}</th>
              <th>{t(locale, 'fin.actions')}</th>
            </tr>
          </thead>
          <tbody>
            {variances.map((v) => (
              <tr key={v.budgetId}>
                <td><strong>{v.budgetCode}</strong></td>
                <td>{v.name}<div className="muted text-xs">{fmtDate(v.periodStart, locale)} – {fmtDate(v.periodEnd, locale)}</div></td>
                <td>{t(locale, `fin.cat.${v.category}`)}</td>
                <td>{money(v.plannedAmountIdr)}</td>
                <td>{v.incomplete ? <Badge tone="warn">{t(locale, 'fin.incomplete')}</Badge> : money(v.actualAmountIdr)}</td>
                <td>{v.incomplete ? '—' : money(v.varianceIdr)}</td>
                <td>
                  {v.incomplete ? (
                    <Badge tone="warn">{t(locale, 'fin.incomplete')}</Badge>
                  ) : (
                    <span>
                      {v.utilizationPct == null ? '—' : `${fmtNum(v.utilizationPct, locale, 1)}%`}{' '}
                      <Badge tone={v.overBudget ? 'bad' : 'ok'}>{t(locale, v.overBudget ? 'fin.overBudget' : 'fin.onTrack')}</Badge>
                    </span>
                  )}
                </td>
                <td>{onArchiveBudget && <Button onClick={() => onArchiveBudget(v.budgetId)}>{t(locale, 'fin.archive')}</Button>}</td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      ))}
    </div>
  )
}

export default function FinancePanel({ farm, zones, locale }: {
  farm: Farm
  zones: ZoneSummary[]
  locale: Locale
}) {
  const [ask, confirmDialog] = useConfirm(locale)
  const latestLoad = useMemo(() => createLatest(), [])
  const init = defaultRange(farm.timezone)
  const [tab, setTab] = useState<FinanceTab>('margin')
  const [from, setFrom] = useState(init.from)
  const [to, setTo] = useState(init.to)
  const [margin, setMargin] = useState<FinanceMarginSummary | null>(null)
  const [expenses, setExpenses] = useState<FarmExpense[]>([])
  const [incomes, setIncomes] = useState<FarmIncome[]>([])
  const [variances, setVariances] = useState<BudgetVariance[]>([])
  const [policy, setPolicy] = useState<AllocationPolicy | null>(null)
  const [, setBudgets] = useState<FarmBudget[]>([])
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  const [expForm, setExpForm] = useState({
    expenseDate: init.to, category: 'fertilizer', targetType: 'farm', blockId: '', zoneId: '', description: '', vendorName: '', amountIdr: '', receiptRef: '', contractorJobId: '',
  })
  const [signedOffJobs, setSignedOffJobs] = useState<ContractorJob[]>([])
  const [incForm, setIncForm] = useState({
    incomeDate: init.to, sourceType: 'crop_sale', targetType: 'farm', zoneId: '', productLabel: '', buyerName: '', amountIdr: '',
  })
  const [budForm, setBudForm] = useState({
    budgetCode: '', name: '', periodStart: init.from, periodEnd: init.to, category: 'all', plannedAmountIdr: '',
  })
  const [polForm, setPolForm] = useState({ cropBasis: 'area_ha', livestockBasis: 'head_days', overheadSplit: 'direct_cost' })
  const [costSubjectType, setCostSubjectType] = useState<'lot' | 'batch' | 'herd' | 'aqua_cohort'>('lot')
  const [costSubjectId, setCostSubjectId] = useState('')
  const [costAnalysis, setCostAnalysis] = useState<CostingBatchAnalysis | null>(null)

  const loadCosting = async (e: FormEvent) => {
    e.preventDefault()
    if (!costSubjectId.trim()) return
    setBusy(true); setError('')
    try {
      setCostAnalysis(await api.costingBatchAnalysis(farm.id, costSubjectType, costSubjectId.trim(), from, to))
    } catch (err) {
      setCostAnalysis(null)
      setError(message(err))
    } finally {
      setBusy(false)
    }
  }

  const load = useCallback(async () => {
    const isLatest = latestLoad.next()
    setError('')
    try {
      const [m, e, i, v, b, p] = await Promise.all([
        api.financeMargin(farm.id, from, to),
        api.expenses(farm.id, from, to),
        api.incomes(farm.id, from, to),
        api.budgetVariance(farm.id, from, to),
        api.budgets(farm.id),
        api.allocationPolicy(farm.id),
      ])
      if (!isLatest()) return
      setMargin(m); setExpenses(e); setIncomes(i); setVariances(v); setBudgets(b); setPolicy(p)
      setPolForm({ cropBasis: p.cropBasis, livestockBasis: p.livestockBasis, overheadSplit: p.overheadSplit })
      api.contractorJobs(farm.id, { status: 'signed_off', unbookedOnly: true })
        .then((rows) => { if (isLatest()) setSignedOffJobs(rows) })
        .catch(() => { if (isLatest()) setSignedOffJobs([]) })
    } catch (err) {
      if (!isLatest()) return
      setError(message(err))
    }
  }, [farm.id, from, to, latestLoad])

  useEffect(() => { void load() }, [load])

  const submitExpense = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true); setError('')
    try {
      await api.createExpense(farm.id, {
        expenseDate: expForm.expenseDate,
        category: expForm.category,
        targetType: expForm.targetType,
        blockId: expForm.targetType === 'block' ? expForm.blockId || null : null,
        zoneId: expForm.targetType === 'zone' ? expForm.zoneId || null : null,
        description: expForm.description.trim(),
        vendorName: expForm.vendorName.trim() || null,
        amountIdr: Number(expForm.amountIdr),
        receiptRef: expForm.receiptRef.trim() || null,
        contractorJobId: expForm.category === 'labour' ? expForm.contractorJobId || null : null,
      }, makeIdempotencyKey())
      setExpForm((cur) => ({ ...cur, targetType: 'farm', blockId: '', zoneId: '', description: '', vendorName: '', amountIdr: '', receiptRef: '', contractorJobId: '' }))
      await load()
    } catch (err) { setError(message(err)) } finally { setBusy(false) }
  }

  const voidExpense = async (row: FarmExpense) => {
    setBusy(true); setError('')
    try {
      await api.createExpense(farm.id, {
        expenseDate: row.expenseDate,
        category: row.category,
        targetType: row.targetType,
        blockId: row.blockId,
        zoneId: row.zoneId,
        batchId: row.batchId,
        groupId: row.groupId,
        description: `Void: ${row.description}`,
        amountIdr: 0,
        correctsId: row.id,
        voided: true,
      }, makeIdempotencyKey())
      await load()
    } catch (err) { setError(message(err)) } finally { setBusy(false) }
  }

  const submitIncome = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true); setError('')
    try {
      await api.createIncome(farm.id, {
        incomeDate: incForm.incomeDate,
        sourceType: incForm.sourceType,
        targetType: incForm.targetType,
        zoneId: incForm.targetType === 'zone' ? incForm.zoneId || null : null,
        productLabel: incForm.productLabel.trim(),
        buyerName: incForm.buyerName.trim() || null,
        amountIdr: Number(incForm.amountIdr),
      }, makeIdempotencyKey())
      setIncForm((cur) => ({ ...cur, productLabel: '', buyerName: '', amountIdr: '' }))
      await load()
    } catch (err) { setError(message(err)) } finally { setBusy(false) }
  }

  const voidIncome = async (row: FarmIncome) => {
    setBusy(true); setError('')
    try {
      await api.createIncome(farm.id, {
        incomeDate: row.incomeDate,
        sourceType: row.sourceType,
        targetType: row.targetType,
        blockId: row.blockId,
        zoneId: row.zoneId,
        batchId: row.batchId,
        groupId: row.groupId,
        productLabel: `Void: ${row.productLabel}`,
        amountIdr: 0,
        correctsId: row.id,
        voided: true,
      }, makeIdempotencyKey())
      await load()
    } catch (err) { setError(message(err)) } finally { setBusy(false) }
  }

  const submitBudget = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true); setError('')
    try {
      await api.createBudget(farm.id, {
        budgetCode: budForm.budgetCode.trim(),
        name: budForm.name.trim(),
        periodStart: budForm.periodStart,
        periodEnd: budForm.periodEnd,
        category: budForm.category,
        targetType: 'farm',
        plannedAmountIdr: Number(budForm.plannedAmountIdr),
      }, makeIdempotencyKey())
      setBudForm((cur) => ({ ...cur, budgetCode: '', name: '', plannedAmountIdr: '' }))
      await load()
    } catch (err) { setError(message(err)) } finally { setBusy(false) }
  }

  const archiveBudget = async (budgetId: string) => {
    setBusy(true); setError('')
    try {
      await api.updateBudget(farm.id, budgetId, { status: 'archived' })
      await load()
    } catch (err) { setError(message(err)) } finally { setBusy(false) }
  }

  const savePolicy = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true); setError('')
    try {
      const next = await api.updateAllocationPolicy(farm.id, polForm)
      setPolicy(next)
      await load()
    } catch (err) { setError(message(err)) } finally { setBusy(false) }
  }

  const exportCsv = () => {
    if (tab === 'margin' && margin) {
      downloadCsv(`margin-${farm.code}-${from}-${to}.csv`, [...margin.batches, ...margin.herds].map((u) => ({
        unitType: u.unitType,
        label: u.label,
        basisValue: u.basisValue,
        basisUnit: u.basisUnit,
        incomeIdr: u.incomeIdr,
        directCostIdr: u.directCostIdr,
        transferCostIdr: u.transferCostIdr,
        allocatedOverheadIdr: u.allocatedOverheadIdr,
        knownTotalCostIdr: u.knownTotalCostIdr,
        totalCostIdr: u.totalCostIdr,
        marginIdr: u.marginIdr,
        incomplete: u.incomplete ? 'yes' : 'no',
      })))
    } else if (tab === 'expenses') {
      downloadCsv(`expenses-${farm.code}-${from}-${to}.csv`, expenses.map((e) => ({
        expenseDate: e.expenseDate, category: e.category, target: e.targetLabel, description: e.description,
        vendorName: e.vendorName, amountIdr: e.amountIdr, receiptRef: e.receiptRef,
      })))
    } else if (tab === 'income') {
      downloadCsv(`income-${farm.code}-${from}-${to}.csv`, incomes.map((i) => ({
        incomeDate: i.incomeDate, sourceType: i.sourceType, target: i.targetLabel, productLabel: i.productLabel,
        buyerName: i.buyerName, amountIdr: i.amountIdr,
      })))
    } else if (tab === 'budgets') {
      downloadCsv(`budget-variance-${farm.code}-${from}-${to}.csv`, variances.map((v) => ({
        budgetCode: v.budgetCode, name: v.name, category: v.category, plannedAmountIdr: v.plannedAmountIdr,
        actualAmountIdr: v.actualAmountIdr, varianceIdr: v.varianceIdr,
        overBudget: v.overBudget ? 'yes' : 'no', incomplete: v.incomplete ? 'yes' : 'no',
      })))
    }
  }

  return (
    <section className="page space-y-4">
      <PageHeader title={t(locale, 'fin.heading')} />
      {error && <Notice tone="error">{error}</Notice>}

      <div className="filter-row">
        <label>{t(locale, 'fin.from')}<input type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></label>
        <label>{t(locale, 'fin.to')}<input type="date" value={to} onChange={(e) => setTo(e.target.value)} /></label>
        <SegmentedTabs<FinanceTab> label={t(locale, 'fin.heading')} value={tab} onChange={setTab} tabs={[
          { id: 'margin', label: t(locale, 'fin.tabMargin') },
          { id: 'costing', label: t(locale, 'fin.tabCosting') },
          { id: 'expenses', label: t(locale, 'fin.tabExpenses') },
          { id: 'income', label: t(locale, 'fin.tabIncome') },
          { id: 'budgets', label: t(locale, 'fin.tabBudgets') },
          { id: 'policy', label: t(locale, 'fin.tabPolicy') },
        ]} />
      </div>

      {tab === 'costing' && (
        <div className="space-y-4">
          <Card>
            <SectionHeader title={t(locale, 'costing.heading')} description={t(locale, 'costing.subtitle')} />
            <form className="form-grid" onSubmit={(e) => void loadCosting(e)}>
              <label>{t(locale, 'costing.subjectType')}
                <select value={costSubjectType} onChange={(e) => setCostSubjectType(e.target.value as 'lot' | 'batch' | 'herd' | 'aqua_cohort')}>
                  <option value="lot">{t(locale, 'costing.subject.lot')}</option>
                  <option value="batch">{t(locale, 'costing.subject.batch')}</option>
                  <option value="herd">{t(locale, 'costing.subject.herd')}</option>
                  <option value="aqua_cohort">{t(locale, 'costing.subject.aqua_cohort')}</option>
                </select>
              </label>
              <label>{t(locale, 'costing.subjectId')}
                <input type="text" required value={costSubjectId} onChange={(e) => setCostSubjectId(e.target.value)} />
              </label>
              <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'costing.analyze')}</Button>
            </form>
          </Card>
          {costAnalysis && <BatchCostingCard farmId={farm.id} analysis={costAnalysis} locale={locale} />}
          <ReferencePriceCard farmId={farm.id} locale={locale} />
        </div>
      )}

      {tab !== 'costing' && (
        <FinanceView
          locale={locale}
          tab={tab}
          margin={margin}
          expenses={expenses}
          incomes={incomes}
          variances={variances}
          policy={policy}
          onVoidExpense={async (r) => {
            if (await ask(t(locale, 'fin.confirmVoidExpense', { label: r.description }))) {
              void voidExpense(r)
            }
          }}
          onVoidIncome={async (r) => {
            if (await ask(t(locale, 'fin.confirmVoidIncome', { label: r.productLabel }))) {
              void voidIncome(r)
            }
          }}
          onArchiveBudget={(id) => void archiveBudget(id)}
          onExport={tab === 'policy' ? undefined : exportCsv}
        />
      )}

      {tab === 'expenses' && (
        <Card>
          <SectionHeader title={t(locale, 'fin.addExpense')} />
          <form className="form-grid" onSubmit={(e) => void submitExpense(e)}>
            <label>{t(locale, 'fin.date')}<input type="date" required value={expForm.expenseDate} onChange={(e) => setExpForm((v) => ({ ...v, expenseDate: e.target.value }))} /></label>
            <label>{t(locale, 'fin.category')}<select value={expForm.category} onChange={(e) => setExpForm((v) => ({ ...v, category: e.target.value, contractorJobId: e.target.value === 'labour' ? v.contractorJobId : '' }))}>
              {EXPENSE_CATEGORIES.map((c) => <option key={c} value={c}>{t(locale, `fin.cat.${c}`)}</option>)}
            </select></label>
            {expForm.category === 'labour' && signedOffJobs.length > 0 && (
              <label>{t(locale, 'fin.contractorJob')}
                <select
                  value={expForm.contractorJobId}
                  onChange={(e) => {
                    const jobId = e.target.value
                    const job = signedOffJobs.find((j) => j.id === jobId)
                    if (!job) {
                      setExpForm((v) => ({ ...v, contractorJobId: '' }))
                      return
                    }
                    setExpForm((v) => ({
                      ...v,
                      contractorJobId: job.id,
                      targetType: job.targetType === 'block' ? 'block' : job.targetType === 'zone' ? 'zone' : 'farm',
                      blockId: job.targetType === 'block' ? job.blockId ?? '' : '',
                      zoneId: job.targetType === 'zone' ? job.zoneId ?? '' : '',
                      description: `${job.jobCode}: ${job.title}`,
                      vendorName: job.contractorCompany ?? job.contractorName,
                      amountIdr: job.agreedAmountIdr != null ? String(job.agreedAmountIdr) : v.amountIdr,
                    }))
                  }}
                >
                  <option value="">{t(locale, 'common.none')}</option>
                  {signedOffJobs.map((j) => (
                    <option key={j.id} value={j.id}>{j.jobCode} · {j.title}</option>
                  ))}
                </select>
              </label>
            )}
            <label>{t(locale, 'fin.targetType')}<select value={expForm.targetType} onChange={(e) => setExpForm((v) => ({ ...v, targetType: e.target.value }))}>
              <option value="farm">{t(locale, 'fin.target.farm')}</option>
              <option value="zone">{t(locale, 'fin.target.zone')}</option>
            </select></label>
            {expForm.targetType === 'zone' && (
              <label>{t(locale, 'fin.target')}<select required value={expForm.zoneId} onChange={(e) => setExpForm((v) => ({ ...v, zoneId: e.target.value }))}>
                <option value="">—</option>
                {zones.map((z) => <option key={z.id} value={z.id}>{z.code} · {z.name}</option>)}
              </select></label>
            )}
            <label>{t(locale, 'fin.description')}<input required maxLength={240} value={expForm.description} onChange={(e) => setExpForm((v) => ({ ...v, description: e.target.value }))} /></label>
            <label>{t(locale, 'fin.vendor')}<input maxLength={120} value={expForm.vendorName} onChange={(e) => setExpForm((v) => ({ ...v, vendorName: e.target.value }))} /></label>
            <label>{t(locale, 'fin.amountIdr')}<input type="number" min="0" step="any" required value={expForm.amountIdr} onChange={(e) => setExpForm((v) => ({ ...v, amountIdr: e.target.value }))} /></label>
            <label>{t(locale, 'fin.receiptRef')}<input maxLength={80} value={expForm.receiptRef} onChange={(e) => setExpForm((v) => ({ ...v, receiptRef: e.target.value }))} /></label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>
        </Card>
      )}

      {tab === 'income' && (
        <Card>
          <SectionHeader title={t(locale, 'fin.addIncome')} />
          <form className="form-grid" onSubmit={(e) => void submitIncome(e)}>
            <label>{t(locale, 'fin.date')}<input type="date" required value={incForm.incomeDate} onChange={(e) => setIncForm((v) => ({ ...v, incomeDate: e.target.value }))} /></label>
            <label>{t(locale, 'fin.sourceType')}<select value={incForm.sourceType} onChange={(e) => setIncForm((v) => ({ ...v, sourceType: e.target.value }))}>
              {INCOME_SOURCES.map((s) => <option key={s} value={s}>{t(locale, `fin.src.${s}`)}</option>)}
            </select></label>
            <label>{t(locale, 'fin.targetType')}<select value={incForm.targetType} onChange={(e) => setIncForm((v) => ({ ...v, targetType: e.target.value }))}>
              <option value="farm">{t(locale, 'fin.target.farm')}</option>
              <option value="zone">{t(locale, 'fin.target.zone')}</option>
            </select></label>
            {incForm.targetType === 'zone' && (
              <label>{t(locale, 'fin.target')}<select required value={incForm.zoneId} onChange={(e) => setIncForm((v) => ({ ...v, zoneId: e.target.value }))}>
                <option value="">—</option>
                {zones.map((z) => <option key={z.id} value={z.id}>{z.code} · {z.name}</option>)}
              </select></label>
            )}
            <label>{t(locale, 'fin.product')}<input required maxLength={160} value={incForm.productLabel} onChange={(e) => setIncForm((v) => ({ ...v, productLabel: e.target.value }))} /></label>
            <label>{t(locale, 'fin.buyer')}<input maxLength={120} value={incForm.buyerName} onChange={(e) => setIncForm((v) => ({ ...v, buyerName: e.target.value }))} /></label>
            <label>{t(locale, 'fin.amountIdr')}<input type="number" min="0" step="any" required value={incForm.amountIdr} onChange={(e) => setIncForm((v) => ({ ...v, amountIdr: e.target.value }))} /></label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>
        </Card>
      )}

      {tab === 'budgets' && (
        <Card>
          <SectionHeader title={t(locale, 'fin.addBudget')} />
          <form className="form-grid" onSubmit={(e) => void submitBudget(e)}>
            <label>{t(locale, 'fin.budgetCode')}<input required maxLength={40} value={budForm.budgetCode} onChange={(e) => setBudForm((v) => ({ ...v, budgetCode: e.target.value }))} /></label>
            <label>{t(locale, 'fin.budgetName')}<input required maxLength={120} value={budForm.name} onChange={(e) => setBudForm((v) => ({ ...v, name: e.target.value }))} /></label>
            <label>{t(locale, 'fin.periodStart')}<input type="date" required value={budForm.periodStart} onChange={(e) => setBudForm((v) => ({ ...v, periodStart: e.target.value }))} /></label>
            <label>{t(locale, 'fin.periodEnd')}<input type="date" required value={budForm.periodEnd} onChange={(e) => setBudForm((v) => ({ ...v, periodEnd: e.target.value }))} /></label>
            <label>{t(locale, 'fin.category')}<select value={budForm.category} onChange={(e) => setBudForm((v) => ({ ...v, category: e.target.value }))}>
              {BUDGET_CATEGORIES.map((c) => <option key={c} value={c}>{t(locale, `fin.cat.${c}`)}</option>)}
            </select></label>
            <label>{t(locale, 'fin.planned')}<input type="number" min="0" step="any" required value={budForm.plannedAmountIdr} onChange={(e) => setBudForm((v) => ({ ...v, plannedAmountIdr: e.target.value }))} /></label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>
        </Card>
      )}

      {tab === 'policy' && (
        <Card>
          <SectionHeader title={t(locale, 'fin.policyTitle')} />
          <form className="form-grid" onSubmit={(e) => void savePolicy(e)}>
            <label>{t(locale, 'fin.cropBasis')}<select value={polForm.cropBasis} onChange={(e) => setPolForm((v) => ({ ...v, cropBasis: e.target.value }))}>
              <option value="area_ha">{t(locale, 'fin.basis.area_ha')}</option>
              <option value="output_kg">{t(locale, 'fin.basis.output_kg')}</option>
            </select></label>
            <label>{t(locale, 'fin.livestockBasis')}<select value={polForm.livestockBasis} onChange={(e) => setPolForm((v) => ({ ...v, livestockBasis: e.target.value }))}>
              <option value="head_days">{t(locale, 'fin.basis.head_days')}</option>
              <option value="output_kg">{t(locale, 'fin.basis.output_kg')}</option>
            </select></label>
            <label>{t(locale, 'fin.overheadSplit')}<select value={polForm.overheadSplit} onChange={(e) => setPolForm((v) => ({ ...v, overheadSplit: e.target.value }))}>
              <option value="direct_cost">{t(locale, 'fin.split.direct_cost')}</option>
              <option value="equal">{t(locale, 'fin.split.equal')}</option>
            </select></label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>
        </Card>
      )}
      {confirmDialog}
    </section>
  )
}
