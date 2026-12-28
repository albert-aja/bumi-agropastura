import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import CohortPerformanceCard from './CohortPerformance'

describe('CohortPerformanceCard', () => {
  it('shows old sample badge and plain-language missing reasons with zero money fields', () => {
    const html = renderToStaticMarkup(
      <CohortPerformanceCard
        cohortCode="C-01"
        usesFeed
        locale="en"
        data={{
          cohortId: 'c1',
          stockedKg: 10,
          feedKg: 50,
          harvestedKg: 0,
          aliveCount: 950,
          survivalPct: 95,
          standingKg: 95,
          sampledOn: '2026-12-01',
          fcr: 0.59,
          targetFcr: 1.4,
          missing: ['old_sample'],
        }}
      />,
    )
    expect(html).toContain('C-01')
    expect(html).toContain('Old sample')
    expect(html).toContain('95%')
    expect(html).not.toContain('IDR')
  })

  it('hides FCR completely for non-fed seaweed cohorts', () => {
    const html = renderToStaticMarkup(
      <CohortPerformanceCard
        cohortCode="SW-01"
        usesFeed={false}
        locale="en"
        data={{
          cohortId: 'c2',
          stockedKg: 100,
          feedKg: null,
          harvestedKg: 150,
          aliveCount: null,
          survivalPct: null,
          standingKg: 0,
          sampledOn: null,
          fcr: null,
          targetFcr: null,
          missing: [],
        }}
      />,
    )
    expect(html).not.toContain('FCR')
    expect(html).not.toContain('Feed given')
  })

  it('shows estimate, placeholder warning, and check-water reason for growth advice', () => {
    const html = renderToStaticMarkup(
      <CohortPerformanceCard
        cohortCode="C-02"
        usesFeed
        locale="en"
        data={{
          cohortId: 'c3',
          stockedKg: 10,
          feedKg: 5,
          harvestedKg: 0,
          aliveCount: 1000,
          survivalPct: 100,
          standingKg: 100,
          sampledOn: '2026-12-28',
          fcr: null,
          targetFcr: null,
          missing: [],
        }}
        growth={{
          cohortId: 'c3',
          asOfDate: '2026-12-28',
          sampledOn: '2026-12-28',
          estimatedAvgWeightG: 100,
          estimatedBiomassKg: 100,
          feedAdviceKg: null,
          feedStockDays: null,
          estimate: true,
          placeholderConfig: true,
          configNotes: 'PLACEHOLDER pending aquaculture technician review',
          missing: ['check_water_first'],
        }}
      />,
    )
    expect(html).toContain('Estimate')
    expect(html).toContain('Placeholder')
    expect(html).toContain('Check the water first')
  })
})
