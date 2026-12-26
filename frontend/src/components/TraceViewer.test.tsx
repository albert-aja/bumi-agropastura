import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import TraceViewer from './TraceViewer'
import type { Snapshot, TraceStepV2 } from '../types/api'

const skipped = (seq: number, step: string) => ({
  seq, step, formula: 'skipped', inputs: {}, outputs: {}, note: 'skipped: incomplete inputs: rainfall_mm',
})

/** What the backend sends for a run that could not be calculated: nulls, partial outputs, skipped steps. */
const incomplete: Snapshot = {
  id: 's1', runId: 'r1', zoneId: 'z1', snapshotDate: '2026-03-03', acceptanceStatus: 'incomplete',
  latestAccepted: false, openingMm: 147.275, closingMm: null, waterStatus: null,
  moduleVersion: 1, surfaceDepletionCloseMm: null,
  plannedIrrigationMm: null, actualIrrigationMm: null, effectiveIrrigationMm: null,
  outputs: {}, inputs: { rainfallMm: null, et0Mm: 5 },
  completeness: { complete: false, missing: ['rainfall_mm'], optionalMissing: [], nonMeasured: {} },
  activeFlags: { incomplete: true, missingInputs: ['rainfall_mm'], alertCodes: ['DATA_INCOMPLETE'], stage: 'growing' },
  trace: [
    { seq: 1, step: 'input_completeness', formula: 'every required input present', inputs: { rainfall_mm: false },
      outputs: { missing: ['rainfall_mm'] }, note: 'run incomplete' },
    skipped(2, 'irrigation_three_way'), skipped(3, 'effective_rain'), skipped(4, 'crop_et'),
  ],
}

const accepted: Snapshot = {
  ...incomplete, id: 's2', acceptanceStatus: 'accepted', latestAccepted: true, closingMm: 141.525, waterStatus: 'OK',
  plannedIrrigationMm: 10, actualIrrigationMm: 3.6, effectiveIrrigationMm: 3.6,
  outputs: { etcMm: 5.75, effectiveRainMm: 0, drainageMm: 0, recommendedIrrigationMm: 0 },
  completeness: { complete: true, missing: [], optionalMissing: ['temp_max_c'], nonMeasured: { et0_mm: 'imported' } },
  activeFlags: { openingStale: true, alertCodes: [] },
}

describe('TraceViewer', () => {
  it('renders an incomplete run without NaN / undefined / null leaking into the page', () => {
    const html = renderToString(<TraceViewer snapshot={incomplete} />)
    for (const bad of ['NaN', 'undefined', 'null', 'Infinity']) expect(html).not.toContain(bad)
    expect(html).toContain('Not calculated')
    expect(html).toContain('rainfall_mm')
    expect(html).toContain('incomplete')
    expect(html).toContain('—') // unknown numbers are shown as an em dash, never as 0
    expect(html).not.toMatch(/Closing<br\/?><strong>0 mm/)
  })

  it('shows planned / actual / effective irrigation separately for an accepted run', () => {
    const html = renderToString(<TraceViewer snapshot={accepted} />)
    expect(html).toContain('Planned irrigation')
    expect(html).toContain('10 mm')
    expect(html).toContain('3.6 mm')
    expect(html).toContain('141.525 mm')
    expect(html).toContain('temp_max_c')
    expect(html).toContain('imported')
    expect(html).not.toContain('NaN')
  })

  const v2Step = (seq: number, over: Partial<TraceStepV2> = {}): TraceStepV2 => ({
    seq, step: 'crop_et', formula: 'ETc = Kc * ET0',
    inputs: { et0_mm: { value: 5.1, unit: 'mm', source: 'weather_api', quality: 'imported' } },
    flagsApplied: [], outputValue: 6.202, unit: 'mm', note: '', ...over,
  })

  it('renders a v2 trace step with value, unit and applied flags', () => {
    const snap = { ...accepted, trace: [v2Step(1, { flagsApplied: ['HEAT_STRESS'] })] }
    const html = renderToString(<TraceViewer snapshot={snap} />)
    expect(html).toContain('6.202 mm')
    expect(html).toContain('Heat Stress')
    for (const bad of ['NaN', 'undefined', 'null']) expect(html).not.toContain(bad)
  })

  it('renders a skipped v2 step with an em dash, never null/NaN/undefined', () => {
    const snap = {
      ...accepted,
      trace: [v2Step(1, { outputValue: null, unit: null, formula: 'skipped', inputs: {
        a: { value: null, unit: null, source: null, quality: 'missing' } }, note: 'skipped: incomplete inputs' })],
    }
    const html = renderToString(<TraceViewer snapshot={snap} />)
    expect(html).toContain('—')
    for (const bad of ['NaN', 'undefined', 'null']) expect(html).not.toContain(bad)
  })

  it('renders a mixed list (old snapshot v1 + v2) without crashing', () => {
    const snap = { ...incomplete, trace: [...incomplete.trace, v2Step(5)] }
    const html = renderToString(<TraceViewer snapshot={snap} />)
    expect(html).toContain('input_completeness')
    expect(html).toContain('6.202 mm')
    for (const bad of ['NaN', 'undefined', 'null']) expect(html).not.toContain(bad)
  })

  it('does not show the incomplete banner for accepted runs', () => {
    expect(renderToString(<TraceViewer snapshot={accepted} />)).not.toContain('Not calculated')
  })

  it('renders Bahasa Indonesia labels when locale=id', () => {
    const h = renderToString(<TraceViewer snapshot={incomplete} locale="id" />)
    expect(h).toContain('Tidak dihitung')
    expect(h).toContain('Irigasi terencana')
    expect(h).toContain('Jejak perhitungan')
  })
})
