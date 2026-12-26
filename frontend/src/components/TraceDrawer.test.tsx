import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import TraceDrawer, { TraceBody } from './TraceDrawer'
import type { RunDetail } from '../types/api'

const run: RunDetail = {
  runId: 'r1', moduleKey: 'water_balance', moduleVersion: 2, subjectType: 'zone', subjectId: 'z1',
  calcDate: '2026-03-03', status: 'incomplete',
  outputs: { closingMm: 141.5, openingMm: null, waterStatus: 'OK', hours: [{ a: 1 }] },
  activeFlags: { openingStale: true, alertCodes: ['DATA_INCOMPLETE'] },
  completeness: { complete: false, missing: ['rainfall_mm'] },
  traceVersion: 2,
  traceSteps: [{ seq: 1, step: 'crop_et', formula: 'ETc = Kc * ET0', inputs: {}, outputValue: 5.75, unit: 'mm', flagsApplied: [], note: '' }],
  inputRefs: [{ refType: 'field_reading', refId: 'f1', detail: {} }],
}

describe('TraceDrawer', () => {
  it('shows the module, values, flags, what is missing, the steps and the inputs', () => {
    const html = renderToString(<TraceBody run={run} locale="en" />)
    for (const text of ['Water Balance', '2026-03-03', '141.5', 'Opening Stale', 'rainfall_mm', 'Crop Et', 'Field Reading'])
      expect(html).toContain(text)
    for (const bad of ['NaN', 'undefined', '>null<', '[object Object]', 'Hours']) expect(html).not.toContain(bad)
  })

  it('labels itself in Bahasa Indonesia too', () => {
    const html = renderToString(<TraceBody run={run} locale="id" />)
    expect(html).toContain('Data masukan')
    expect(html).toContain('Hasil')
  })

  it('opens as a drawer that says it is loading', () => {
    const html = renderToString(<TraceDrawer farmId="f1" runId="r1" locale="en" onClose={() => {}} />)
    expect(html).toContain('overlay-side')
    expect(html).toContain('role="dialog"')
    expect(html).toContain('Calculation trace')
  })
})
