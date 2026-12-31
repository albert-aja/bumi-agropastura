import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { toCsv } from '../lib/csv'
import type { MrpForecast } from '../types/api'
import { buildMrpCsvRows, MrpForecastView } from './MrpForecastPanel'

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
})
