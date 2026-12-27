import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { CompanyAnalyticsView } from './CompanyAnalyticsPanel'
import type { MachineRiskReport, SeasonComparison, SustainabilityReport } from '../types/api'

const seasons: SeasonComparison = {
  organizationId: 'org-1',
  currency: 'IDR',
  orgSeasonA: { from: '2026-01-01', to: '2026-06-30', lotCount: 5, yieldKg: 1000, incomeIdr: 5000000, knownCostIdr: 3000000, totalCostIdr: 3000000, marginIdr: 2000000, costPerKgIdr: 3000, marginPerKgIdr: 2000, incomplete: false },
  orgSeasonB: { from: '2026-07-01', to: '2026-12-31', lotCount: 6, yieldKg: 1200, incomeIdr: 6000000, knownCostIdr: 3500000, totalCostIdr: null, marginIdr: null, costPerKgIdr: null, marginPerKgIdr: null, incomplete: true },
  orgYieldDeltaPct: 20,
  orgCostDeltaPct: null,
  orgMarginDeltaIdr: null,
  farms: [{
    farmId: 'f-1',
    farmCode: 'F1',
    farmName: 'Main Farm',
    seasonA: { from: '2026-01-01', to: '2026-06-30', lotCount: 5, yieldKg: 1000, incomeIdr: 5000000, knownCostIdr: 3000000, totalCostIdr: 3000000, marginIdr: 2000000, costPerKgIdr: 3000, marginPerKgIdr: 2000, incomplete: false },
    seasonB: { from: '2026-07-01', to: '2026-12-31', lotCount: 6, yieldKg: 1200, incomeIdr: 6000000, knownCostIdr: 3500000, totalCostIdr: null, marginIdr: null, costPerKgIdr: null, marginPerKgIdr: null, incomplete: true },
    yieldDeltaPct: 20,
    costDeltaPct: null,
    marginDeltaIdr: null,
  }],
}

const machines: MachineRiskReport = {
  farmId: 'f-1',
  asOf: '2026-12-27',
  lookbackDays: 365,
  totalMachines: 2,
  highRiskCount: 1,
  mediumRiskCount: 0,
  currentlyDownCount: 1,
  insufficientHistoryCount: 1,
  machines: [
    {
      equipmentId: 'e-1', code: 'TR-01', name: 'Tractor 1', category: 'tractor', location: 'Shed A',
      logCount: 10, spanDays: 180, sufficientHistory: true, latestHours: 900, hoursInWindow: 650,
      breakdownCount: 3, repairCount: 2, maintenanceCount: 0, currentlyDown: true,
      estimatedDowntimeHours: 50, daysSinceLastMaintenance: null, riskScore: 100, riskLevel: 'high',
      reasonCodes: ['CURRENTLY_DOWN', 'FREQUENT_BREAKDOWNS', 'HIGH_DOWNTIME', 'OVERDUE_MAINTENANCE', 'HIGH_USAGE_HOURS'],
    },
    {
      equipmentId: 'e-2', code: 'PM-02', name: 'Pump 2', category: 'pump', location: null,
      logCount: 1, spanDays: 0, sufficientHistory: false, latestHours: 20, hoursInWindow: 0,
      breakdownCount: 0, repairCount: 0, maintenanceCount: 0, currentlyDown: false,
      estimatedDowntimeHours: 0, daysSinceLastMaintenance: null, riskScore: 0, riskLevel: 'insufficient_data',
      reasonCodes: ['INSUFFICIENT_HISTORY'],
    },
  ],
}

const sustainability: SustainabilityReport = {
  organizationId: 'org-1', from: '2026-07-01', to: '2026-12-31', farmCount: 1,
  totalOutputTonnes: 10, totalWaterAppliedM3: 250, totalPurchasedNutrientKg: 300,
  totalReusedNutrientKg: 100, totalCircularReuseKg: 500, totalCircularTransfers: 3,
  orgWaterM3PerTonne: 25, orgPurchasedNutrientKgPerTonne: 30, orgReusedNutrientKgPerTonne: 10,
  orgCircularReuseKgPerTonne: 50, orgNutrientReuseSharePct: 25, incomplete: false,
  farms: [],
}

describe('CompanyAnalyticsView', () => {
  it('renders manager season comparison with Incomplete badge in EN and ID', () => {
    const enHtml = renderToStaticMarkup(
      <CompanyAnalyticsView
        locale="en" tab="seasons" isManager
        seasons={seasons} whatIf={null} machines={null} sustainability={null}
        onTab={() => {}}
      />,
    )
    expect(enHtml).toContain('Whole Company Analytics')
    expect(enHtml).toContain('What-If Planning')
    expect(enHtml).toContain('Incomplete')
    expect(enHtml).not.toContain('0 IDR')

    const idHtml = renderToStaticMarkup(
      <CompanyAnalyticsView
        locale="id" tab="seasons" isManager
        seasons={seasons} whatIf={null} machines={null} sustainability={null}
        onTab={() => {}}
      />,
    )
    expect(idHtml).toContain('Analitik Perusahaan')
    expect(idHtml).toContain('Tidak lengkap')
  })

  it('restricts supervisor view to Machine Risk only with advisory notice', () => {
    const html = renderToStaticMarkup(
      <CompanyAnalyticsView
        locale="en" tab="machines" isManager={false}
        seasons={null} whatIf={null} machines={machines} sustainability={null}
        onTab={() => {}}
      />,
    )
    expect(html).toContain('TR-01')
    expect(html).toContain('High (100)')
    expect(html).toContain('Insufficient data')
    expect(html).toContain('never controls equipment')
    expect(html).not.toContain('What-If Planning')
    expect(html).not.toContain('Season Comparison')
    expect(html).not.toContain('Sustainability')
  })

  it('renders sustainability KPIs accurately', () => {
    const html = renderToStaticMarkup(
      <CompanyAnalyticsView
        locale="en" tab="sustainability" isManager
        seasons={null} whatIf={null} machines={null} sustainability={sustainability}
        onTab={() => {}}
      />,
    )
    expect(html).toContain('25%')
    expect(html).toContain('50')
  })
})
