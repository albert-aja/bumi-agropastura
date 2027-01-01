import { describe, expect, it } from 'vitest'
import { renderToStaticMarkup } from 'react-dom/server'
import { BatchCostingCard } from './BatchCostingCard'

describe('BatchCostingCard', () => {
  it('renders total cost, breakeven, separate by-product, and guardrail flags', () => {
    const html = renderToStaticMarkup(
      <BatchCostingCard
        farmId="f1"
        locale="en"
        analysis={{
          subjectType: 'lot',
          subjectId: 'l1',
          from: '2026-12-01',
          to: '2026-12-28',
          runId: 'run-cb',
          stockCost: 1000000,
          laborCost: 500000,
          equipmentCost: 200000,
          internalTransfersCost: 100000,
          coldStorageCost: 150000,
          directExpensesCost: 50000,
          overheadCost: 0,
          totalCost: 2000000,
          outputKg: 200,
          unitCostPerKg: 10000,
          breakevenPricePerKg: 11000,
          primaryRevenue: 1800000,
          byProductRevenue: 300000,
          marginAmount: -200000,
          marginPct: -11.11,
          currency: 'IDR',
          flags: ['QUOTE_BELOW_BREAKEVEN', 'NEGATIVE_MARGIN'],
          incomplete: false,
          missing: [],
          placeholder: true,
        }}
      />
    )
    expect(html).toContain('Batch costing &amp; break-even')
    expect(html).toContain('Quote below break-even price')
    expect(html).toContain('Negative margin')
    expect(html).toContain('By-product revenue (separate)')
    expect(html).toContain('11,000 IDR')
  })

  it('shows incomplete badge in Indonesian when costs are missing', () => {
    const html = renderToStaticMarkup(
      <BatchCostingCard
        farmId="f1"
        locale="id"
        analysis={{
          subjectType: 'batch',
          subjectId: 'b1',
          from: '2026-12-01',
          to: '2026-12-28',
          runId: null,
          stockCost: null,
          laborCost: 0,
          equipmentCost: 0,
          internalTransfersCost: 0,
          coldStorageCost: 0,
          directExpensesCost: 0,
          overheadCost: 0,
          totalCost: null,
          outputKg: null,
          unitCostPerKg: null,
          breakevenPricePerKg: null,
          primaryRevenue: null,
          byProductRevenue: null,
          marginAmount: null,
          marginPct: null,
          currency: 'IDR',
          flags: [],
          incomplete: true,
          missing: ['stock_cost'],
          placeholder: false,
        }}
      />
    )
    expect(html).toContain('Belum lengkap')
    expect(html).toContain('stock_cost')
  })

  it('renders shared-space polyculture split breakdown and missing basis badges', () => {
    const html = renderToStaticMarkup(
      <BatchCostingCard
        farmId="f1"
        locale="en"
        analysis={{
          subjectType: 'aqua_cohort',
          subjectId: 'c1',
          from: '2026-12-01',
          to: '2026-12-28',
          runId: 'run-sp',
          stockCost: 500000,
          laborCost: 0,
          equipmentCost: 0,
          internalTransfersCost: 0,
          coldStorageCost: 0,
          directExpensesCost: 0,
          overheadCost: 0,
          totalCost: 500000,
          outputKg: 100,
          unitCostPerKg: 5000,
          breakevenPricePerKg: 5000,
          primaryRevenue: 700000,
          byProductRevenue: 0,
          marginAmount: 200000,
          marginPct: 28.57,
          currency: 'IDR',
          flags: [],
          incomplete: false,
          missing: [],
          placeholder: false,
          allocationBasis: 'biomass_share',
          isEstimated: true,
          sharedSpaceSplits: [
            {
              ruleId: 'r1',
              ruleName: 'Pond A Polyculture',
              spaceType: 'polyculture_pond',
              spaceRefType: 'water_unit',
              spaceRefId: 'wu1',
              allocationBasis: 'biomass_share',
              from: '2026-12-01',
              to: '2026-12-28',
              currency: 'IDR',
              poolCostIdr: 500000,
              allocatedTotalIdr: 500000,
              isEstimated: true,
              incomplete: false,
              missing: [],
              runId: 'run-sp',
              layers: [
                {
                  id: 'l1',
                  layerLabel: 'Tilapia',
                  subjectType: 'aqua_cohort',
                  subjectId: 'c1',
                  subjectLabel: 'TIL-01',
                  weightPct: null,
                  basisValue: 120,
                  basisUnit: 'kg',
                  sharePct: 60,
                  allocatedCostIdr: 300000,
                  missingBasis: false,
                },
                {
                  id: 'l2',
                  layerLabel: 'Shrimp',
                  subjectType: 'aqua_cohort',
                  subjectId: 'c2',
                  subjectLabel: 'SHR-01',
                  weightPct: null,
                  basisValue: null,
                  basisUnit: 'kg',
                  sharePct: null,
                  allocatedCostIdr: null,
                  missingBasis: true,
                },
              ],
            },
          ],
        }}
      />,
    )
    expect(html).toContain('Shared-space / polyculture cost split')
    expect(html).toContain('Biomass share')
    expect(html).toContain('Polyculture pond')
    expect(html).toContain('Estimated basis')
    expect(html).toContain('Missing basis')
    expect(html).toContain('300,000 IDR')
  })
})
