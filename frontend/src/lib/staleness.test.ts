import { describe, expect, it } from 'vitest'
import type { Alert } from '../types/api'
import { isStale, waterStaleFrom } from './staleness'

const stale = (moduleKey: string | undefined, staleFrom: string): Alert => ({
  id: `${moduleKey}-${staleFrom}`,
  zoneId: 'z',
  code: 'RECALC_WINDOW_EXCEEDED',
  severity: 'WARNING',
  status: 'OPEN',
  message: 'stale',
  details: moduleKey === undefined ? { staleFrom } : { moduleKey, staleFrom },
  firstSeenDate: staleFrom,
  lastSeenDate: staleFrom,
  occurrenceCount: 1,
  resolvedAt: null, lastRunId: null,
})

describe('staleness', () => {
  it('ignores another module on the same zone', () => {
    expect(waterStaleFrom([stale('flora.salinity', '2026-03-01')], 'z')).toBeNull()
  })

  it('takes the earliest open date', () => {
    expect(waterStaleFrom([stale('water_balance', '2026-03-09'), stale('water_balance', '2026-03-04')], 'z')).toBe('2026-03-04')
  })

  it('accepts missing moduleKey', () => {
    expect(waterStaleFrom([stale(undefined, '2026-03-06')], 'z')).toBe('2026-03-06')
  })

  it('ignores resolved alerts, other zones and broken dates', () => {
    expect(waterStaleFrom([
      { ...stale('water_balance', '2026-03-01'), status: 'RESOLVED' },
      { ...stale('water_balance', '2026-03-01'), zoneId: 'other' },
      stale('water_balance', 'soon'),
      stale('water_balance', '2026-02-31'),
    ], 'z')).toBeNull()
  })

  it('marks the first stale day itself', () => {
    expect(isStale('2026-03-04', '2026-03-04')).toBe(true)
    expect(isStale('2026-03-03', '2026-03-04')).toBe(false)
    expect(isStale(null, '2026-03-04')).toBe(false)
  })
})
