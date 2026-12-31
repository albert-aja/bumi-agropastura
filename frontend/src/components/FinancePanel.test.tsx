import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { FinanceView } from './FinancePanel'
import type { BudgetVariance, FarmExpense, FarmIncome, FinanceMarginSummary } from '../types/api'

const completeMargin: FinanceMarginSummary = {
  from: '2026-12-01',
  to: '2026-12-26',
  currency: 'IDR',
  policy: { organizationId: 'o1', cropBasis: 'area_ha', livestockBasis: 'head_days', overheadSplit: 'equal', currency: 'IDR' },
  totalIncomeIdr: 2500000,
  expenseCostIdr: 1400000,
  stockIssueCostIdr: 0,
  labourCostIdr: 0,
  equipmentCostIdr: 0,
  knownTotalCostIdr: 1400000,
  totalCostIdr: 1400000,
  marginIdr: 1100000,
  marginPct: 44,
  incomplete: false,
  missingReasons: [],
  batches: [{
    unitType: 'batch', unitId: 'b1', label: 'Z1 · b1', basisValue: 2, basisUnit: 'ha', outputKg: 500,
    incomeIdr: 2500000, directCostIdr: 1000000, transferCostIdr: 0, allocatedOverheadIdr: 200000,
    knownTotalCostIdr: 1200000, totalCostIdr: 1200000, marginIdr: 1300000, marginPct: 52, costPerUnitIdr: 600000,
    incomplete: false, missingReasons: [],
  }],
  herds: [],
  aquaCohorts: [],
}

const incompleteMargin: FinanceMarginSummary = {
  ...completeMargin,
  totalCostIdr: null,
  marginIdr: null,
  marginPct: null,
  incomplete: true,
  missingReasons: ['unpriced_equipment_logs'],
  batches: [{ ...completeMargin.batches[0], totalCostIdr: null, marginIdr: null, marginPct: null, costPerUnitIdr: null, incomplete: true, missingReasons: ['unpriced_equipment_logs'] }],
}

const variances: BudgetVariance[] = [{
  budgetId: 'bd1', budgetCode: 'B-FERT', name: 'Fertilizer Q4', periodStart: '2026-12-01', periodEnd: '2026-12-31',
  category: 'fertilizer', targetType: 'farm', targetLabel: 'Farm', plannedAmountIdr: 800000,
  knownActualAmountIdr: 1000000, actualAmountIdr: 1000000, varianceIdr: -200000, utilizationPct: 125,
  overBudget: true, incomplete: false, missingReasons: [],
}]

const expenses: FarmExpense[] = [{
  id: 'e1', farmId: 'f1', expenseDate: '2026-12-10', category: 'fertilizer', targetType: 'farm',
  blockId: null, zoneId: null, batchId: null, groupId: null, targetLabel: 'Farm',
  description: 'NPK Purchase', vendorName: 'Toko Tani', amountIdr: 1000000, currency: 'IDR',
  receiptRef: 'R-01', note: null, correctsId: null, voided: false,
  contractorJobId: null, contractorJobCode: null,
}]

const incomes: FarmIncome[] = [{
  id: 'i1', farmId: 'f1', incomeDate: '2026-12-12', sourceType: 'crop_sale', targetType: 'farm',
  blockId: null, zoneId: null, batchId: null, groupId: null, traceLotId: null, targetLabel: 'Farm',
  buyerName: 'Pasar Induk', productLabel: 'Fresh Greens', quantity: 500, uomCode: 'kg', unitPriceIdr: 5000,
  amountIdr: 2500000, currency: 'IDR', note: null, correctsId: null, voided: false,
}]

describe('FinanceView', () => {
  it('renders complete margin and disclaimer in English', () => {
    const html = renderToStaticMarkup(
      <FinanceView locale="en" tab="margin" margin={completeMargin} expenses={[]} incomes={[]} variances={[]} policy={null} />,
    )
    expect(html).toContain('does not process payments or banking transactions')
    expect(html).toContain('Z1 · b1')
    expect(html).toContain('1,100,000')
  })

  it('renders incomplete margin warning and badges without fake zero cost', () => {
    const html = renderToStaticMarkup(
      <FinanceView locale="en" tab="margin" margin={incompleteMargin} expenses={[]} incomes={[]} variances={[]} policy={null} />,
    )
    expect(html).toContain('unpriced equipment logs')
    expect(html).toContain('Incomplete')
  })

  it('renders budget variance, expenses, and income in Indonesian', () => {
    const budHtml = renderToStaticMarkup(
      <FinanceView locale="id" tab="budgets" margin={completeMargin} expenses={[]} incomes={[]} variances={variances} policy={null} />,
    )
    expect(budHtml).toContain('Melebihi anggaran')
    expect(budHtml).toContain('B-FERT')

    const expHtml = renderToStaticMarkup(
      <FinanceView locale="id" tab="expenses" margin={completeMargin} expenses={expenses} incomes={[]} variances={[]} policy={null} />,
    )
    expect(expHtml).toContain('NPK Purchase')

    const incHtml = renderToStaticMarkup(
      <FinanceView locale="id" tab="income" margin={completeMargin} expenses={[]} incomes={incomes} variances={[]} policy={null} />,
    )
    expect(incHtml).toContain('Fresh Greens')
  })
})
