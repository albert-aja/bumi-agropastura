import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { NutrientBadges } from '../HerdIntelligence'
import { FeedMillRunsView, MixPreviewLine } from './FeedMill'
import { FeedNutrientsView, figureOf } from './FeedNutrients'
import { mixPreview } from './feedMix'
import type { FeedMillRun, FeedNutrientSpec, GroupAnalytics } from '../../types/api'

const spec = (dryMatterPct: number | null, crudeProteinPct: number | null, meMjKg: number | null) =>
  ({ dryMatterPct, crudeProteinPct, meMjKg })

describe('mixPreview', () => {
  it('weights dry matter by wet kg and protein and energy by dry matter', () => {
    const p = mixPreview([
      { kg: 30, spec: spec(20, 10, 8), costPerKg: 1000 },
      { kg: 10, spec: spec(90, 15, 12), costPerKg: 4000 },
    ])
    expect(p).toEqual({ totalKg: 40, dryMatterPct: 37.5, crudeProteinPct: 13, meMjKg: 10.4, costPerKg: 1750 })
  })

  it('keeps a missing figure null, never zero', () => {
    const p = mixPreview([
      { kg: 1, spec: spec(20, null, 8), costPerKg: null },
      { kg: 1, spec: undefined, costPerKg: 4000 },
    ])
    expect(p.dryMatterPct).toBeNull()
    expect(p.crudeProteinPct).toBeNull()
    expect(p.costPerKg).toBeNull()
    expect(figureOf('')).toBeNull()
    expect(renderToStaticMarkup(<MixPreviewLine locale="en" preview={p} />)).toContain('DM —%')
  })
})

describe('feed phase 2 views', () => {
  it('lists specs and mixing runs', () => {
    const row: FeedNutrientSpec = {
      id: 's1', itemId: 'i1', itemCode: 'BRAN', itemName: 'Rice bran', effectiveFrom: '2026-12-01',
      dryMatterPct: 90, moisturePct: null, crudeProteinPct: 12.5, meMjKg: null, tdnPct: null,
      source: 'lab_assay', notes: null, createdAt: '2026-12-01T00:00:00Z',
    }
    expect(renderToStaticMarkup(<FeedNutrientsView locale="id" specs={[row]} />)).toContain('Uji laboratorium')
    const run: FeedMillRun = {
      id: 'r1', runCode: 'MIX-1', mixedOn: '2026-12-02', outputItemId: 'i2', outputItemCode: 'TMR',
      outputLotId: 'l2', outputLotCode: 'MIX-1', totalKg: 40, dryMatterPct: null, crudeProteinPct: null,
      meMjKg: null, unitCostIdrPerKg: 1750, expiresOn: '2026-12-09', specRecorded: false,
      inputs: [{ itemId: 'i1', itemCode: 'BRAN', lotId: 'l1', lotCode: 'B1', quantityKg: 10 }],
    }
    expect(renderToStaticMarkup(<FeedMillRunsView locale="en" runs={[run]} />)).toContain('BRAN B1: 10')
  })

  it('shows which ration model judged the herd', () => {
    const row = {
      groupId: 'g', runId: 'run', moduleVersion: 2, activeCodes: ['DMI_DEFICIT'], dmiKg: 4, targetDmiKg: 5,
      cpKg: null, targetCpKg: null, energyBasis: null, energy: null, targetEnergy: null,
    } as unknown as GroupAnalytics
    const html = renderToStaticMarkup(<NutrientBadges row={row} locale="en" onTrace={() => {}} />)
    expect(html).toContain('v2 Dry matter')
    expect(html).toContain('DMI 4 / 5 kg')
    expect(renderToStaticMarkup(<NutrientBadges row={{ ...row, moduleVersion: 1, targetDmiKg: null }} locale="en" onTrace={() => {}} />))
      .toContain('v1 Wet-kg fallback')
  })
})
