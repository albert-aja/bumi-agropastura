import { describe, expect, it } from 'vitest'
import type { Alert, Tracker } from '../../types/api'
import { mappable, trackerState, trailGeoJson } from './trackers'
import { alertText } from '../../lib/alertText'

const fix = { ts: '2026-12-25T03:00:00Z', lat: -6.9, lon: 107.6, accuracyM: 4 }
const tracker = (over: Partial<Tracker> = {}): Tracker => ({
  deviceId: 'd1', kind: 'animal', subjectId: 'a1', label: 'COW-01', latest: fix, batteryV: 4.1,
  stale: false, outside: false, ...over,
})

describe('trackers', () => {
  it('ranks outside over stale', () => {
    expect(trackerState(tracker())).toBe('ok')
    expect(trackerState(tracker({ stale: true }))).toBe('stale')
    expect(trackerState(tracker({ stale: true, outside: true }))).toBe('outside')
  })
  it('puts no marker for a tracker that never sent a fix', () => {
    expect(mappable([tracker({ latest: null }), tracker({ deviceId: 'd2' })]).map((x) => x.deviceId)).toEqual(['d2'])
  })
  it('draws a line only from two fixes on', () => {
    expect(trailGeoJson([]).features).toHaveLength(0)
    expect(trailGeoJson([fix]).features).toHaveLength(0)
    const line = trailGeoJson([fix, { ...fix, lon: 107.7 }]).features[0]
    expect(line.geometry).toEqual({ type: 'LineString', coordinates: [[107.6, -6.9], [107.7, -6.9]] })
  })
})

describe('alert text', () => {
  const alert = (over: Partial<Alert>) => ({ code: 'PADDOCK_EXIT', message: 'server text',
    details: { animalTag: 'COW-01', paddockName: 'North' }, ...over }) as Alert
  it('words a paddock exit in the user\'s language', () => {
    expect(alertText(alert({}), 'en')).toBe('Animal COW-01 has left paddock North')
    expect(alertText(alert({}), 'id')).toBe('Hewan COW-01 keluar dari padang North')
  })
  it('keeps the server message for every other alert', () => {
    expect(alertText(alert({ code: 'WATER_STRESS' }), 'id')).toBe('server text')
  })
})
