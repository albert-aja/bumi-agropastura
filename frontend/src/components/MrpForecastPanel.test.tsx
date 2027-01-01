import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { toCsv } from '../lib/csv'
import type { MrpForecast, NutrientItemMappingsResponse } from '../types/api'
import { buildMrpCsvRows, MrpForecastView, NutrientMappingSection } from './MrpForecastPanel'

const SAMPLE_FORECAST: MrpForecast = {
  horizonDays: 90,
  asOfDate: '2026-12-30',
  totalItemsEvaluated: 3,
  shortfallCount: 1,
  unlinkedCount: 1,
  estimatedTotalShortfallCost: 14000000,
  lines: [
    {
      category: 'feed',
      itemId: 'feed-1',
      itemName: 'Dairy Concentrate',
      unit: 'kg',
      projectedDemandQty: 4500,
      availableStockQty: 1000,
      heldStockQty: 250,
      shortfallQty: 3500,
      daysOfSupply: 20,
      earliestNeedDate: '2027-01-19',
      estimatedShortfallCost: 14000000,
      status: 'shortfall',
      isPlaceholder: false,
      sources: ['Dairy A'],
    },
    {
      category: 'fertilizer',
      itemId: null,
      itemName: 'Nitrogen (N) — unlinked nutrient plan',
      unit: 'kg N',
      projectedDemandQty: 150,
      availableStockQty: null,
      heldStockQty: 0,
      shortfallQty: null,
      daysOfSupply: null,
      earliestNeedDate: '2027-01-05',
      estimatedShortfallCost: null,
      status: 'unlinked',
      isPlaceholder: false,
      sources: ['=SUM(A1:A2)'],
    },
    {
      category: 'feed',
      itemId: null,
      itemName: 'Lele feed (unlinked SKU)',
      unit: 'kg',
      projectedDemandQty: 240,
      availableStockQty: null,
      heldStockQty: 0,
      shortfallQty: null,
      daysOfSupply: null,
      earliestNeedDate: '2026-12-30',
      estimatedShortfallCost: null,
      status: 'unlinked',
      isPlaceholder: true,
      sources: ['POND-1'],
    },
  ],
}

describe('MrpForecastPanel', () => {
  it('renders KPIs, held hint, placeholder tag, em-dash for nulls, and cost for managers', () => {
    const html = renderToStaticMarkup(
      <MrpForecastView
        data={SAMPLE_FORECAST}
        horizon={90}
        category="all"
        shortfallsOnly={false}
        loading={false}
        err=""
        canViewCost={true}
        locale="en"
        onHorizon={() => {}}
        onCategory={() => {}}
        onShortfallsOnly={() => {}}
      />
    )
    expect(html).toContain('Dairy Concentrate')
    expect(html).toContain('Est. procurement need')
    expect(html).toContain('Est. cost (IDR)')
    expect(html).toContain('Held: 250 kg')
    expect(html).toContain('Placeholder rate')
    expect(html).toContain('—')
  })

  it('hides cost KPI and column when user is below manager', () => {
    const masked: MrpForecast = {
      ...SAMPLE_FORECAST,
      estimatedTotalShortfallCost: null,
      lines: SAMPLE_FORECAST.lines.map((l) => ({ ...l, estimatedShortfallCost: null })),
    }
    const html = renderToStaticMarkup(
      <MrpForecastView
        data={masked}
        horizon={90}
        category="all"
        shortfallsOnly={false}
        loading={false}
        err=""
        canViewCost={false}
        locale="en"
        onHorizon={() => {}}
        onCategory={() => {}}
        onShortfallsOnly={() => {}}
      />
    )
    expect(html).toContain('Dairy Concentrate')
    expect(html).not.toContain('Est. procurement need')
    expect(html).not.toContain('Est. cost (IDR)')
  })

  it('filters by category and shortfalls-only with Indonesian labels', () => {
    const fertHtml = renderToStaticMarkup(
      <MrpForecastView
        data={SAMPLE_FORECAST}
        horizon={180}
        category="fertilizer"
        shortfallsOnly={false}
        loading={false}
        err=""
        canViewCost={true}
        locale="id"
        onHorizon={() => {}}
        onCategory={() => {}}
        onShortfallsOnly={() => {}}
      />
    )
    expect(fertHtml).toContain('Nitrogen (N) — unlinked nutrient plan')
    expect(fertHtml).not.toContain('Dairy Concentrate')
    expect(fertHtml).toContain('180 hr')
    expect(fertHtml).toContain('Pupuk')

    const shortHtml = renderToStaticMarkup(
      <MrpForecastView
        data={SAMPLE_FORECAST}
        horizon={90}
        category="all"
        shortfallsOnly={true}
        loading={false}
        err=""
        canViewCost={true}
        locale="id"
        onHorizon={() => {}}
        onCategory={() => {}}
        onShortfallsOnly={() => {}}
      />
    )
    expect(shortHtml).toContain('Dairy Concentrate')
    expect(shortHtml).not.toContain('Nitrogen (N) — unlinked nutrient plan')
    expect(shortHtml).toContain('Kekurangan saja')
  })

  it('escapes formula injection in CSV export rows', () => {
    const rows = buildMrpCsvRows(SAMPLE_FORECAST.lines, 'en', true)
    const csv = toCsv(rows)
    expect(csv).toContain("\"'=SUM(A1:A2)\"")
    expect(csv).toContain('Est. cost (IDR)')
  })

  it('renders upcoming harvest and milestone dates section when present', () => {
    const withMilestones: MrpForecast = {
      ...SAMPLE_FORECAST,
      milestones: [
        {
          domain: 'oil_palm',
          milestoneCode: 'oil_palm_next_round',
          subjectType: 'block',
          subjectId: 'b1',
          subjectCode: 'B-01',
          subjectName: 'North Block',
          detailLabel: null,
          estimatedDate: '2027-01-04',
          daysRemaining: 5,
          status: 'upcoming',
          missingReason: null,
          isPlaceholder: true,
          basisSummary: '10d rotation',
        },
      ],
    }
    const html = renderToStaticMarkup(
      <MrpForecastView
        data={withMilestones}
        horizon={90}
        category="all"
        shortfallsOnly={false}
        loading={false}
        err=""
        canViewCost={true}
        locale="en"
        onHorizon={() => {}}
        onCategory={() => {}}
        onShortfallsOnly={() => {}}
      />
    )
    expect(html).toContain('Upcoming Harvest &amp; Milestone Dates')
    expect(html).toContain('Next oil palm round')
    expect(html).toContain('B-01')
  })

  it('renders mapped fertilizer kg/sacks, em-dash for unmapped/null sack weight, and manager+ mapping gating', () => {
    const mappedForecast: MrpForecast = {
      ...SAMPLE_FORECAST,
      lines: [
        {
          category: 'fertilizer',
          itemId: 'urea-1',
          itemName: 'Urea 46% (N)',
          unit: 'kg',
          projectedDemandQty: 100,
          availableStockQty: 20,
          heldStockQty: 0,
          shortfallQty: 80,
          daysOfSupply: null,
          earliestNeedDate: '2027-01-05',
          estimatedShortfallCost: 240000,
          status: 'shortfall',
          isPlaceholder: false,
          sources: ['Block A'],
          nutrientCode: 'N',
          sackWeightKg: 50,
          projectedSacks: 2,
          availableSacks: 0.4,
          shortfallSacks: 2,
        },
        {
          category: 'fertilizer',
          itemId: 'sp36-1',
          itemName: 'SP-36 (P)',
          unit: 'kg',
          projectedDemandQty: 120,
          availableStockQty: 0,
          heldStockQty: 0,
          shortfallQty: 120,
          daysOfSupply: null,
          earliestNeedDate: '2027-01-05',
          estimatedShortfallCost: null,
          status: 'shortfall',
          isPlaceholder: false,
          sources: ['Block A'],
          nutrientCode: 'P',
          sackWeightKg: null,
          projectedSacks: null,
          availableSacks: null,
          shortfallSacks: null,
        },
      ],
    }

    const html = renderToStaticMarkup(
      <MrpForecastView
        data={mappedForecast}
        horizon={90}
        category="fertilizer"
        shortfallsOnly={false}
        loading={false}
        err=""
        canViewCost={true}
        locale="en"
        onHorizon={() => {}}
        onCategory={() => {}}
        onShortfallsOnly={() => {}}
      />
    )
    expect(html).toContain('Urea 46% (N)')
    expect(html).toContain('2 sacks')
    expect(html).toContain('SP-36 (P)')
    expect(html).toContain('—')

    const rows = buildMrpCsvRows(mappedForecast.lines, 'en', true)
    expect(rows[0].Sacks).toBe(2)
    expect(rows[0].shortfall_sacks).toBe(2)
    expect(rows[1].Sacks).toBeNull()

    const mappingData: NutrientItemMappingsResponse = {
      mappings: [
        {
          nutrientCode: 'N',
          invItemId: 'urea-1',
          itemCode: 'UREA',
          itemName: 'Urea 46%',
          uomCode: 'kg',
          nutrientPct: 46,
          pkUnit: 'element',
          sackWeightKg: 50,
          updatedAt: null,
        },
      ],
      eligibleItems: [
        { id: 'urea-1', code: 'UREA', name: 'Urea 46%', uomCode: 'kg', nPct: 46, pPct: null, kPct: null, pkUnit: 'element' },
      ],
    }

    const mgrHtml = renderToStaticMarkup(
      <NutrientMappingSection data={mappingData} canEdit={true} locale="en" onSave={() => {}} onClear={() => {}} />
    )
    expect(mgrHtml).toContain('<select')
    expect(mgrHtml).toContain('Save')
    expect(mgrHtml).toContain('Clear')

    const supHtml = renderToStaticMarkup(
      <NutrientMappingSection data={mappingData} canEdit={false} locale="en" onSave={() => {}} onClear={() => {}} />
    )
    expect(supHtml).not.toContain('<select')
    expect(supHtml).toContain('Read-only')
    expect(supHtml).toContain('Urea 46% (UREA)')
  })
})
