import { describe, expect, it } from 'vitest'
import { buildForm } from '../lib/forms'
import { locationReady, planReady, soilTestReady, SETUP } from '../lib/setup'

describe('setup forms', () => {
  const event = { zoneId: 'z', irrigationLineId: 'l', eventDate: '2026-04-01', durationMin: '0', source: 'manual', quality: 'measured' }

  it('keeps a real zero and leaves a blank optional volume out', () => {
    expect(buildForm(SETUP.event.fields, { ...event, volumeL: '' })).toEqual({ ...event, durationMin: 0 })
  })
  it('never turns a blank required number into zero', () => {
    for (const durationMin of ['', '-1', 'abc']) {
      expect(buildForm(SETUP.event.fields, { ...event, durationMin })).toBeNull()
    }
  })
  it('sends actual start time separately from the farm-local date', () => {
    expect(buildForm(SETUP.event.fields, { ...event, startTime: '00:15' }))
      .toEqual({ ...event, startTime: '00:15', durationMin: 0 })
  })
  it('accepts measured zero salinity and rejects an out-of-range lab result', () => {
    const test = { zoneId: 'z', sampleDate: '2027-01-03', source: 'manual', quality: 'measured' }
    expect(buildForm(SETUP.soilTest.fields, { ...test, ecEDsM: '0' })).toEqual({ ...test, ecEDsM: 0 })
    expect(buildForm(SETUP.soilTest.fields, { ...test, ecEDsM: '1000' })).toBeNull()
    expect(soilTestReady({ ...test, ecEDsM: 0 })).toBe(true)
    expect(soilTestReady(test)).toBe(false)
    expect(soilTestReady({ ...test, availableN: 50 })).toBe(true)
    expect(soilTestReady({ ...test, availableP: 10 })).toBe(false)
    expect(soilTestReady({ ...test, availableP: 10, pkBasis: 'oxide' })).toBe(true)
    expect(soilTestReady({ ...test, availableN: 10, inputUnit: 'mg_kg' })).toBe(false)
    expect(soilTestReady({ ...test, availableN: 10, inputUnit: 'mg_kg', sampleDepthCm: 20, bulkDensityGCm3: 1.3 })).toBe(true)
  })
  it('keeps omitted line measurements out but retains zero water EC', () => {
    const line = { irrigationLineId: 'l', effectiveFrom: '2027-01-03', method: 'drip' }
    expect(buildForm(SETUP.lineAttributes.fields, { ...line, waterEcDsM: '0' })).toEqual({ ...line, waterEcDsM: 0 })
    expect(buildForm(SETUP.lineAttributes.fields, { ...line, wettedFraction: '0' })).toBeNull()
  })
  it('requires a pump for a power load and rejects a zero limit', () => {
    const start = { supplyId: 's', effectiveFrom: '2027-01-03' }
    expect(buildForm(SETUP.powerLoad.fields, { ...start, ratedPowerW: '2500' })).toBeNull()
    expect(buildForm(SETUP.powerLimit.fields, { ...start, maxPowerW: '0' })).toBeNull()
  })
  it('keeps crop cover between 0 and 1', () => {
    const v = { zoneId: 'z', effectiveFrom: '2026-04-01', exposureIndex: '1', fCover: '1.2' }
    expect(buildForm(SETUP.attributes.fields, v)).toBeNull()
  })
  it('asks for latitude and longitude together', () => {
    expect(locationReady({})).toBe(false)
    expect(locationReady({ latitude: -6 })).toBe(false)
    expect(locationReady({ elevationM: 12 })).toBe(true)
    expect(locationReady({ latitude: -6, longitude: 107 })).toBe(true)
  })
  it('keeps the farm-local time and requires both duration and line for a scheduled plan', () => {
    const plan = { zoneId: 'z', planDate: '2027-01-03', plannedDepthMm: '5' }
    const scheduled = { ...plan, startTime: '08:15', durationMin: '30', irrigationLineId: 'l' }
    expect(planReady(buildForm(SETUP.plan.fields, plan)!)).toBe(true)
    expect(planReady({ startTime: '08:15', durationMin: 30 })).toBe(false)
    expect(planReady({ startTime: '08:15', irrigationLineId: 'l' })).toBe(false)
    expect(planReady({ durationMin: 30, irrigationLineId: 'l' })).toBe(false)
    const body = buildForm(SETUP.plan.fields, scheduled)!
    expect(body).toEqual({ ...scheduled, plannedDepthMm: 5, durationMin: 30 })
    expect(planReady(body)).toBe(true)
    expect(buildForm(SETUP.plan.fields, { ...scheduled, durationMin: '1441' })).toBeNull()
  })
})
