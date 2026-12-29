import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import type { PaddockRest, ProductionCurve, TargetWeightPlan } from '../types/api'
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
    const html = renderToString(<PaddockRestTable paddocks={paddocks} locale="en" />).replace(/<!-- -->/g, '')
    expect(html).toContain('Ready')
    expect(html).toContain('Resting')
    expect(html).toContain('—')
  })
})
