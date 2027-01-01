import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import TraceDrawer, { TraceBody } from './TraceDrawer'
import type { RunDetail } from '../types/api'
import { t } from '../i18n'
import type { MenuAccessContext } from '../lib/menuRegistry'
import { PassportAccessContext } from '../lib/passportAccess'

const run: RunDetail = {
  runId: 'r1', moduleKey: 'water_balance', moduleVersion: 2, subjectType: 'zone', subjectId: 'z1',
  calcDate: '2026-03-03', status: 'incomplete',
  outputs: { closingMm: 141.5, openingMm: null, waterStatus: 'OK', hours: [{ a: 1 }] },
  activeFlags: { openingStale: true, alertCodes: ['DATA_INCOMPLETE'] },
  completeness: { complete: false, missing: ['rainfall_mm'] },
  traceVersion: 2,
  traceSteps: [{ seq: 1, step: 'crop_et', formula: 'ETc = Kc * ET0', inputs: {}, outputValue: 5.75, unit: 'mm', flagsApplied: [], note: '' }],
  inputRefs: [{ refType: 'field_reading', refId: 'f1', detail: {} }],
  unconfirmedValues: true,
}

describe('TraceDrawer', () => {
  it('shows the module, values, flags, what is missing, the steps and the inputs', () => {
    const html = renderToString(<TraceBody run={run} locale="en" />)
    for (const text of ['Water Balance', '2026-03-03', '141.5', 'Opening value is old', 'rainfall_mm', 'Crop evapotranspiration', 'Field Reading'])
      expect(html).toContain(text)
    for (const bad of ['NaN', 'undefined', '>null<', '[object Object]', 'Hours']) expect(html).not.toContain(bad)
  })

  it('labels itself in Bahasa Indonesia too', () => {
    const html = renderToString(<TraceBody run={run} locale="id" />)
    expect(html).toContain('Data masukan')
    expect(html).toContain('Hasil')
  })

  it('shows unconfirmed notice only when unconfirmedValues is true', () => {
    const enTrue = renderToString(<TraceBody run={run} locale="en" />)
    expect(enTrue).toContain('This result uses example values that an expert has not confirmed yet.')
    const idTrue = renderToString(<TraceBody run={run} locale="id" />)
    expect(idTrue).toContain('Hasil ini memakai nilai contoh yang belum dipastikan ahli.')

    const confirmed = { ...run, unconfirmedValues: false }
    expect(renderToString(<TraceBody run={confirmed} locale="en" />))
      .not.toContain('This result uses example values that an expert has not confirmed yet.')
    expect(renderToString(<TraceBody run={confirmed} locale="id" />))
      .not.toContain('Hasil ini memakai nilai contoh yang belum dipastikan ahli.')
  })

  it('opens as a drawer that says it is loading', () => {
    const html = renderToString(<TraceDrawer farmId="f1" runId="r1" locale="en" onClose={() => {}} />)
    expect(html).toContain('overlay-side')
    expect(html).toContain('role="dialog"')
    expect(html).toContain('Calculation trace')
  })
})

describe('TraceBody passport link', () => {
  const run: RunDetail = {
    runId: 'r1', moduleKey: 'water.balance', moduleVersion: 1, subjectType: 'zone', subjectId: 'z1', calcDate: '2027-01-01',
    status: 'ok', outputs: {}, activeFlags: {}, completeness: {}, traceVersion: 1, traceSteps: [], inputRefs: [], unconfirmedValues: false,
  }
  const access: MenuAccessContext = { role: 'owner', scopes: ['all'], modules: { crop_plantation: true }, activeFarmId: 'f1' }
  const render = (over: Partial<RunDetail>, ctx: MenuAccessContext = access) => renderToString(
    <PassportAccessContext.Provider value={() => ctx}>
      <TraceBody run={{ ...run, ...over }} farmId="f1" locale="en" />
    </PassportAccessContext.Provider>,
  )

  it('links a supported subject', () => {
    expect(render({})).toContain(t('en', 'passport.open'))
  })
  it('omits the link for a farm-wide subject, a missing id, or a switched-off module', () => {
    expect(render({ subjectType: 'farm' })).not.toContain(t('en', 'passport.open'))
    expect(render({ subjectId: '' })).not.toContain(t('en', 'passport.open'))
    expect(render({}, { ...access, modules: {} })).not.toContain(t('en', 'passport.open'))
  })
})

describe('TraceDrawer labels', () => {
  const water: RunDetail = { ...run, outputs: { etcMm: 5.75, drainageMm: 0, effectiveIrrigationMm: 0 }, activeFlags: { irrigationAssumedNone: true } }

  it('names water balance values in plain words, not code keys', () => {
    const en = renderToString(<TraceBody run={water} locale="en" />)
    for (const text of ['Crop water use, ETc (mm)', 'Drainage (mm)', 'Effective irrigation (mm)', 'No irrigation assumed']) expect(en).toContain(text)
    const id = renderToString(<TraceBody run={water} locale="id" />)
    for (const text of ['Pemakaian air tanaman, ETc (mm)', 'Drainase (mm)', 'Irigasi efektif (mm)', 'Dianggap tanpa irigasi']) expect(id).toContain(text)
    for (const bad of ['Etc Mm', 'Drainage Mm', 'Irrigation Assumed None']) expect(en + id).not.toContain(bad)
  })
})
