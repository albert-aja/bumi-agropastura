import { describe, expect, it } from 'vitest'
import { buildForm } from '../lib/forms'
import { locationReady, SETUP } from '../lib/setup'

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
})
