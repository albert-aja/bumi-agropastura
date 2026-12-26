import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { ForecastRiskView } from './ForecastRiskSection'
import type { ForecastRiskSummary } from '../types/api'

const sample: ForecastRiskSummary = {
  farmId: 'f1',
  asOf: '2026-12-26',
  lookbackDays: 180,
  horizonDays: 30,
  forecasts: [
    {
      stream: 'milk', unit: 'L', lookbackDays: 180, horizonDays: 30,
      sampleCount: 10, spanDays: 63, sufficientData: true, reason: null,
      lowEstimate: 420, midEstimate: 540, highEstimate: 660, recentWeeklyAvg: 126, trendPct: 8.5,
    },
    {
      stream: 'forage', unit: 'kg', lookbackDays: 180, horizonDays: 30,
      sampleCount: 1, spanDays: 0, sufficientData: false, reason: 'insufficient_history',
      lowEstimate: null, midEstimate: null, highEstimate: null, recentWeeklyAvg: null, trendPct: null,
    },
  ],
  criticalFlagCount: 1,
  warningFlagCount: 0,
  flags: [{
    flagId: 'rej:1', category: 'quality', code: 'HIGH_REJECT_RATE', severity: 'CRITICAL',
    observedOn: '2026-12-24', entityLabel: 'LOT-99', observedValue: 40, expectedRange: '<= 15%', unit: '%',
  }],
}

describe('ForecastRiskView', () => {
  it('renders ready range, insufficient history badge, and critical flag in English', () => {
    const html = renderToStaticMarkup(<ForecastRiskView locale="en" summary={sample} />)
    expect(html).toContain('420–660 L (540)')
    expect(html).toContain('Insufficient history')
    expect(html).toContain('High reject rate')
    expect(html).toContain('LOT-99')
  })

  it('renders Indonesian labels cleanly', () => {
    const html = renderToStaticMarkup(<ForecastRiskView locale="id" summary={sample} />)
    expect(html).toContain('Data belum cukup')
    expect(html).toContain('Tingkat afkir tinggi')
    expect(html).toContain('Saran saja')
  })
})
