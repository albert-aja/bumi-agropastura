import { afterEach, describe, expect, it, vi } from 'vitest'
import { mergeFarm, watchDeviceHealth, type FarmDevices } from './deviceHealth'
import type { DeviceHealth } from '../types/api'

const rows = (serial: string) => [{ serial } as DeviceHealth]

afterEach(() => { vi.useRealTimers() })

describe('watchDeviceHealth', () => {
  it('reports each farm on its own, so one failure does not blank the others', async () => {
    vi.useFakeTimers()
    const got: Record<string, FarmDevices> = {}
    const stop = watchDeviceHealth(
      ['ok', 'bad'],
      (id) => (id === 'bad' ? Promise.reject(new Error('boom')) : Promise.resolve([])),
      (id, state) => { got[id] = state },
      1000,
    )
    await vi.advanceTimersByTimeAsync(0)
    stop()
    expect(got).toEqual({ ok: { devices: [] }, bad: { error: 'boom' } })
  })

  it('reloads on the interval until stopped', async () => {
    vi.useFakeTimers()
    const fetch = vi.fn(() => Promise.resolve([]))
    const stop = watchDeviceHealth(['f'], fetch, () => {}, 1000)
    await vi.advanceTimersByTimeAsync(2000)
    expect(fetch).toHaveBeenCalledTimes(3)
    stop()
    await vi.advanceTimersByTimeAsync(5000)
    expect(fetch).toHaveBeenCalledTimes(3)
  })

  it('drops a response that arrives after it was stopped', async () => {
    vi.useFakeTimers()
    let answer: (d: DeviceHealth[]) => void = () => {}
    const report = vi.fn()
    const stop = watchDeviceHealth(['f'], () => new Promise<DeviceHealth[]>((r) => { answer = r }), report, 1000)
    stop()
    answer(rows('late'))
    await vi.advanceTimersByTimeAsync(5000)
    expect(report).not.toHaveBeenCalled()
  })
})

describe('mergeFarm', () => {
  it('keeps the previous rows when a reload fails and clears the error when one succeeds', () => {
    const failed = mergeFarm({ devices: rows('a') }, { error: 'boom' })
    expect(failed).toEqual({ devices: rows('a'), error: 'boom' })
    expect(mergeFarm(failed, { devices: rows('b') })).toEqual({ devices: rows('b') })
    expect(mergeFarm(undefined, { error: 'boom' })).toEqual({ devices: undefined, error: 'boom' })
  })
})
