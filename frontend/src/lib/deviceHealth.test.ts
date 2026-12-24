import { describe, expect, it } from 'vitest'
import { loadDeviceHealth, type FarmDevices } from './deviceHealth'

describe('loadDeviceHealth', () => {
  it('reports each farm on its own, so one failure does not blank the others', async () => {
    const got: Record<string, FarmDevices> = {}
    await loadDeviceHealth(
      ['ok', 'bad'],
      (id) => (id === 'bad' ? Promise.reject(new Error('boom')) : Promise.resolve([])),
      (id, state) => { got[id] = state },
    )
    expect(got).toEqual({ ok: { devices: [] }, bad: { error: 'boom' } })
  })
})
