import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import type { Farm, ForageBudget, PaddockRest, ProductionCurve, TargetWeightPlan } from '../types/api'
import { ForageForms } from './ForageForms'
import { PaddockRestTable, ProductionCurveView, TargetWeightPlanView } from './LivestockInsightsCard'

const dropCurve: ProductionCurve = {
  groupId: 'g1',
  groupCode: 'DAIRY-A',
  product: 'milk',
  unit: 'L/head',
  baselineRate: 10,
  latestRate: 7,
  dropPct: 30,
  alertCode: 'PRODUCTION_CURVE_DROP',
  alertAction: 'OPEN',
  alertTriggered: true,
  dedupKey: 'f1:g1:PRODUCTION_CURVE_DROP',
  points: [
    { date: '2026-12-26', totalQuantity: 100, ratePerHead: 10, missing: false },
    { date: '2026-12-27', totalQuantity: null, ratePerHead: null, missing: true },
    { date: '2026-12-28', totalQuantity: 100, ratePerHead: 10, missing: false },
    { date: '2026-12-29', totalQuantity: 70, ratePerHead: 7, missing: false },
  ],
}

const stalePlan: TargetWeightPlan = {
  groupId: 'g1',
  groupCode: 'GOAT-1',
  species: 'goat',
  firstWeighedOn: '2026-10-01',
  lastWeighedOn: '2026-11-01',
  firstAvgKg: 20,
  lastAvgKg: 25,
  adgKgDay: 0.1613,
  targetWeightKg: 35,
  daysToTarget: null,
  projectedSaleDate: null,
  status: 'no_recent_sample',
}

const paddocks: PaddockRest[] = [
  {
    blockId: 'b1',
    blockCode: 'P-01',
    blockName: 'North',
    lastExitedOn: '2026-12-01',
    daysRested: 28,
    restTargetDays: 21,
    status: 'READY',
    residualForageKgDmHa: 1850,
    occupied: false,
  },
  {
    blockId: 'b2',
    blockCode: 'P-02',
    blockName: 'South',
    lastExitedOn: '2026-12-20',
    daysRested: 9,
    restTargetDays: 21,
    status: 'RESTING',
    residualForageKgDmHa: null,
    occupied: false,
  },
]

describe('LivestockInsightsCard', () => {
  it('renders production curve drop alert in EN and ID', () => {
    const en = renderToString(<ProductionCurveView curve={dropCurve} locale="en" />).replace(/<!-- -->/g, '')
    expect(en).toContain('Production curve drop')
    expect(en).toContain('30%')
    const id = renderToString(<ProductionCurveView curve={dropCurve} locale="id" />).replace(/<!-- -->/g, '')
    expect(id).toContain('Penurunan kurva produksi')
  })

  it('renders stale weighing badge and em dashes for null sale projection', () => {
    const html = renderToString(<TargetWeightPlanView plan={stalePlan} locale="en" />).replace(/<!-- -->/g, '')
    expect(html).toContain('No recent sample (&gt;30d)')
    expect(html).toContain('—')
  })

  it('renders paddock rest statuses and em dash for missing residual forage', () => {
    const html = renderToString(<PaddockRestTable paddocks={paddocks} budgets={[]} locale="en" />).replace(/<!-- -->/g, '')
    expect(html).toContain('Ready')
    expect(html).toContain('Resting')
    expect(html).toContain('—')
  })

  const budgets: ForageBudget[] = [
    {
      blockId: 'b1',
      blockCode: 'P-01',
      measuredOn: '2026-12-29',
      measurementAgeDays: 3,
      usableKgDm: 450,
      dailyNeedKgDm: 24,
      daysLeft: 18.7,
      missing: null,
    },
    {
      blockId: 'b2',
      blockCode: 'P-02',
      measuredOn: null,
      measurementAgeDays: null,
      usableKgDm: null,
      dailyNeedKgDm: null,
      daysLeft: null,
      missing: 'NO_MEASUREMENT',
    },
  ]
  const table = (rows: ForageBudget[], locale: 'en' | 'id') =>
    renderToString(<PaddockRestTable paddocks={paddocks} budgets={rows} locale={locale} />).replace(/<!-- -->/g, '')

  it('shows the days of grazing left and says growth is not counted', () => {
    const en = table(budgets, 'en')
    expect(en).toContain('18.7')
    expect(en).toContain('Grass growth is not counted')
    const id = table(budgets, 'id')
    expect(id).toContain('18,7')
    expect(id).toContain('Pertumbuhan rumput tidak dihitung')
  })

  it('shows a dash and the reason for every missing input, in both languages', () => {
    const reasons: [NonNullable<ForageBudget['missing']>, string, string][] = [
      ['NO_MEASUREMENT', 'No current grass measurement', 'Belum ada pengukuran rumput terkini'],
      ['NO_MIN_RESIDUAL', 'Minimum grass to leave is not set', 'Batas minimum rumput tersisa belum diatur'],
      ['NO_AREA', 'Paddock area is not set', 'Luas padok belum diisi'],
      ['NO_HERD', 'No herd in this paddock', 'Tidak ada ternak di padok ini'],
      ['NO_NEED', 'Daily need of a herd is not set', 'Kebutuhan harian ternak belum diisi'],
    ]
    for (const [missing, en, id] of reasons) {
      const rows = [{ ...budgets[1], missing }]
      expect(table(rows, 'en')).toContain(`—<br/><span class="muted">${en}</span>`)
      expect(table(rows, 'id')).toContain(`—<br/><span class="muted">${id}</span>`)
    }
  })

  it('shows zero days as 0, not as a dash', () => {
    expect(table([{ ...budgets[0], usableKgDm: 0, daysLeft: 0 }], 'en')).toContain('<strong>0</strong>')
  })

  it('offers the forage forms by role', () => {
    const forms = (role: 'field_operator' | 'supervisor' | 'manager', locale: 'en' | 'id') =>
      renderToString(<ForageForms farm={{ id: 'f1', role, timezone: 'Asia/Jakarta' } as Farm} paddocks={paddocks} groups={[]} locale={locale} onSaved={() => {}} />)
    expect(forms('field_operator', 'en')).toBe('')
    expect(forms('supervisor', 'en')).toContain('Record a grass measurement')
    expect(forms('supervisor', 'en')).not.toContain('Set the daily need of a herd')
    expect(forms('manager', 'en')).toContain('Set the daily need of a herd')
    expect(forms('manager', 'en')).toContain('Set the minimum grass to leave')
    expect(forms('manager', 'id')).toContain('Catat pengukuran rumput')
    expect(forms('manager', 'id')).toContain('Atur kebutuhan harian ternak')
  })
})
