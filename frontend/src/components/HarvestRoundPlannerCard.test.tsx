import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import type { HarvestPlan } from '../types/api'
import { HarvestRoundPlannerView } from './HarvestRoundPlannerCard'

const samplePlan: HarvestPlan = {
  asOf: '2026-12-29',
  configSource: 'global_default',
  isPlaceholder: true,
  defaultTargetRotationDays: 10,
  kgPerHarvesterDay: 1500,
  truckCapacityKg: 8000,
  totals: {
    overdueCount: 1,
    dueSoonCount: 1,
    onTrackCount: 0,
    noHistoryCount: 1,
    totalEstimatedFfbKg: 9000,
    totalSuggestedCrewCount: 6,
    totalSuggestedTruckTrips: 2,
  },
  blocks: [
    {
      blockId: 'b1',
      blockCode: 'B-01',
      blockName: 'North Block',
      lastHarvestDate: '2026-12-15',
      nextHarvestDate: '2026-12-25',
      daysSinceLastHarvest: 14,
      targetRotationDays: 10,
      overdueDays: 4,
      status: 'OVERDUE',
      yieldBasis: 'yield_per_ha',
      estimatedFfbKg: 9000,
      suggestedCrewCount: 6,
      suggestedTruckTrips: 2,
    },
    {
      blockId: 'b2',
      blockCode: 'B-02',
      blockName: 'East Block',
      lastHarvestDate: '2026-12-20',
      daysSinceLastHarvest: 9,
      targetRotationDays: 10,
      overdueDays: -1,
      status: 'DUE_SOON',
      yieldBasis: null,
      estimatedFfbKg: null,
      suggestedCrewCount: null,
      suggestedTruckTrips: null,
    },
    {
      blockId: 'b3',
      blockCode: 'B-03',
      blockName: 'New Block',
      lastHarvestDate: null,
      daysSinceLastHarvest: null,
      targetRotationDays: 10,
      overdueDays: null,
      status: 'NO_HISTORY',
      yieldBasis: null,
      estimatedFfbKg: null,
      suggestedCrewCount: null,
      suggestedTruckTrips: null,
    },
  ],
}

describe('HarvestRoundPlannerCard', () => {
  it('renders placeholder badge, status pills, and em dashes for missing estimates in EN and ID', () => {
    const enHtml = renderToString(<HarvestRoundPlannerView plan={samplePlan} locale="en" />).replace(/<!-- -->/g, '')
    expect(enHtml).toContain('Placeholder defaults')
    expect(enHtml).toContain('Overdue')
    expect(enHtml).toContain('Due soon')
    expect(enHtml).toContain('No history')
    expect(enHtml).toContain('B-01')
    expect(enHtml).toContain('Recent kg/ha')
    expect(enHtml).toContain('—')

    const idHtml = renderToString(<HarvestRoundPlannerView plan={samplePlan} locale="id" />).replace(/<!-- -->/g, '')
    expect(idHtml).toContain('Parameter sementara')
    expect(idHtml).toContain('Terlambat')
    expect(idHtml).toContain('Segera')
    expect(idHtml).toContain('Belum ada riwayat')
  })

  it('hides placeholder notice when config is confirmed and shows em dashes for null totals', () => {
    const emptyPlan: HarvestPlan = {
      ...samplePlan,
      isPlaceholder: false,
      totals: {
        overdueCount: 0,
        dueSoonCount: 0,
        onTrackCount: 0,
        noHistoryCount: 0,
        totalEstimatedFfbKg: null,
        totalSuggestedCrewCount: null,
        totalSuggestedTruckTrips: null,
      },
      blocks: [],
    }
    const html = renderToString(<HarvestRoundPlannerView plan={emptyPlan} locale="en" />).replace(/<!-- -->/g, '')
    expect(html).not.toContain('Placeholder defaults')
    expect(html).toContain('No active oil palm blocks found.')
    expect(html).toContain('—')
  })
})
