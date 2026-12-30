import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import { BatteryDischargeChart, CondensationRiskChart, ProbeBiasChart } from './DiagnosticCharts'
import type { BatteryHour } from '../../types/api'

function makeBatterySeries(count: number, startV = 4.1, step = -0.01): BatteryHour[] {
  const base = Date.UTC(2026, 11, 20, 0, 0, 0)
  return Array.from({ length: count }, (_, i) => ({
    at: new Date(base + i * 3600_000).toISOString(),
    volts: Number((startV + i * step).toFixed(3)),
  }))
}

describe('DiagnosticCharts', () => {
  it('renders BatteryDischargeChart runway when >= 24 samples and negative slope', () => {
    const html = renderToString(
      <BatteryDischargeChart
        series={makeBatterySeries(30)}
        vMin={3.3}
        runwayDays={12.4}
        slopeVPerDay={-0.05}
        batteryCurrent
        locale="en"
      />,
    )
    expect(html).toContain('12 days')
    expect(html).toContain('3.30 V')
    expect(html).not.toContain('Insufficient samples')
  })

  it('shows em-dash and insufficient samples notice for < 24 samples or non-negative slope', () => {
    const few = renderToString(
      <BatteryDischargeChart
        series={makeBatterySeries(10)}
        vMin={3.3}
        runwayDays={12}
        slopeVPerDay={-0.05}
        batteryCurrent
        locale="en"
      />,
    )
    expect(few).toContain('Insufficient samples')
    expect(few).toContain('—')

    const flat = renderToString(
      <BatteryDischargeChart
        series={makeBatterySeries(30, 3.9, 0.001)}
        vMin={3.3}
        runwayDays={99}
        slopeVPerDay={0.01}
        batteryCurrent
        locale="en"
      />,
    )
    expect(flat).toContain('Insufficient samples')

    const empty = renderToString(
      <BatteryDischargeChart
        series={[]}
        vMin={null}
        runwayDays={null}
        slopeVPerDay={null}
        batteryCurrent={false}
        locale="en"
      />,
    )
    expect(empty).toContain('No battery voltage readings')
    expect(empty).toContain('—')
  })

  it('renders CondensationRiskChart with valid data and empty fallback', () => {
    const valid = renderToString(
      <CondensationRiskChart
        data={{
          calcDate: '2026-12-28',
          acceptanceStatus: 'accepted',
          minDepressionC: 0.4,
          riskHours: 3,
          marginC: 1.0,
          hours: [
            { hourStart: '2026-12-28T00:00:00Z', tempC: 21, rhPct: 92, minTempC: 19.6, dewPointC: 19.2, depressionC: 0.4, risk: true, skipped: null },
            { hourStart: '2026-12-28T01:00:00Z', tempC: 22, rhPct: 80, minTempC: 21.0, dewPointC: 18.4, depressionC: 2.6, risk: false, skipped: null },
          ],
        }}
        locale="en"
      />,
    )
    expect(valid).toContain('id="diag-dewpoint"')
    expect(valid).toContain('0.40 °C')
    expect(valid).toContain('3')

    const empty = renderToString(
      <CondensationRiskChart
        data={{
          calcDate: '2026-12-28',
          acceptanceStatus: 'incomplete',
          minDepressionC: null,
          riskHours: null,
          marginC: 1.0,
          hours: [],
        }}
        locale="en"
      />,
    )
    expect(empty).toContain('No hourly dew-point diagnostic points')
    expect(empty).toContain('—')
  })

  it('renders ProbeBiasChart with valid data and empty fallback', () => {
    const valid = renderToString(
      <ProbeBiasChart
        data={{
          calcDate: '2026-12-28',
          acceptanceStatus: 'accepted',
          pairedDays: 10,
          windowDays: 14,
          biasMm: -18.5,
          noiseMm: 4.2,
          persistenceThresholdMm: 3.1,
          days: [
            { date: '2026-12-27', measuredMm: 42, predictedMm: 60.5, residualMm: -18.5 },
            { date: '2026-12-28', measuredMm: null, predictedMm: 59, residualMm: null },
          ],
        }}
        locale="en"
      />,
    )
    expect(valid).toContain('id="diag-residual"')
    expect(valid).toContain('-18.50 mm')
    expect(valid).toContain('10 / 14')

    const empty = renderToString(
      <ProbeBiasChart
        data={{
          calcDate: '2026-12-28',
          acceptanceStatus: 'incomplete',
          pairedDays: 0,
          windowDays: 14,
          biasMm: null,
          noiseMm: null,
          persistenceThresholdMm: null,
          days: [],
        }}
        locale="en"
      />,
    )
    expect(empty).toContain('No daily soil-probe residual points')
    expect(empty).toContain('—')
  })
})
