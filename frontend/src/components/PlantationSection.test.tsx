import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { NurseryBatch, PlantationStand, PlantationSummary, ReplantingPlan } from '../types/api'
import { PlantationView } from './PlantationSection'

const stands: PlantationStand[] = [
  {
    id: 's1', blockId: 'b1', blockCode: 'B1', blockName: 'Block 1', standCode: 'S1',
    plantingYear: 2016, ageYears: 10, ageGroup: 'prime', cropVariety: 'DxP',
    areaHa: 2.5, initialPalmCount: 300, currentPalmCount: 380, densityPerHa: 152, status: 'mature', notes: null,
  },
]

const batches: NurseryBatch[] = [
  {
    id: 'nb1', batchCode: 'NB-1', variety: 'DxP', seedSource: null, stage: 'main_nursery',
    sownOn: '2026-06-01', expectedReadyOn: null, initialSeedlings: 100, liveSeedlings: 90,
    culledCount: 10, transplantedCount: 0, survivalPct: 90, unitCostIdr: 45000, currency: 'IDR', notes: null,
  },
]

const plans: ReplantingPlan[] = [
  {
    id: 'rp1', blockId: 'b1', blockCode: 'B1', standId: 's1', standCode: 'S1',
    planCode: 'RP-1', plannedYear: 2028, areaHa: 1.5, targetSeedlings: 200,
    nurseryBatchId: 'nb1', nurseryBatchCode: 'NB-1', nurseryLiveSeedlings: 90,
    seedlingShortfall: 110, status: 'planned', estimatedCostIdr: null, currency: 'IDR', notes: null,
  },
]

const summary: PlantationSummary = {
  standCount: 1, totalAreaHa: 2.5, totalPalms: 380, activeNurseryBatches: 1, liveSeedlings: 90,
  replantingPlanCount: 1, totalTargetSeedlings: 200, knownEstimatedCostIdr: 0,
  unpricedPlanCount: 1, costIncomplete: true, currency: 'IDR',
  ageGroups: [{ ageGroup: 'prime', standCount: 1, totalAreaHa: 2.5, totalPalms: 380 }],
}

describe('PlantationView', () => {
  it('renders stands, nursery, and replanting shortfall/incomplete cost in EN and ID', () => {
    for (const locale of ['en', 'id'] as const) {
      const sHtml = renderToStaticMarkup(<PlantationView locale={locale} subTab="stands" summary={summary} stands={stands} batches={batches} plans={plans} canViewCost />)
      expect(sHtml).toContain('S1')
      expect(sHtml).not.toMatch(/plant\.(age\.|status\.)/)

      const nHtml = renderToStaticMarkup(<PlantationView locale={locale} subTab="nursery" summary={summary} stands={stands} batches={batches} plans={plans} canViewCost />)
      expect(nHtml).toContain('NB-1')
      expect(nHtml).not.toMatch(/plant\.stage\./)

      const rHtml = renderToStaticMarkup(<PlantationView locale={locale} subTab="replanting" summary={summary} stands={stands} batches={batches} plans={plans} canViewCost />)
      expect(rHtml).toContain('RP-1')
      expect(rHtml).toContain(locale === 'id' ? 'Belum lengkap' : 'Incomplete')
      expect(rHtml).not.toMatch(/plant\.(incomplete|planStatus\.)/)

      const rEditHtml = renderToStaticMarkup(<PlantationView locale={locale} subTab="replanting" summary={summary} stands={stands} batches={batches} plans={plans} canViewCost onEditPlan={() => {}} />)
      expect(rEditHtml).toContain(locale === 'id' ? 'Ubah' : 'Edit')
      expect(rEditHtml).not.toMatch(/plant\.(editPlan|actions)/)
    }
  })
})
