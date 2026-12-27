import { describe, expect, it } from 'vitest'
import { buildProfileVersionPayload } from './ProfileLimits'

describe('ProfileLimits payload builder', () => {
  it('empty limit is sent as null, not 0', () => {
    const payload = buildProfileVersionPayload(
      '2026-12-28',
      {
        tempMinC: '',
        tempMaxC: '   ',
        doMinMgL: '4.5',
        phMin: '',
        phMax: '8.5',
        nh3MaxMgL: '0',
      },
      '',
    )
    expect(payload.effectiveFrom).toBe('2026-12-28')
    expect(payload.tempMinC).toBeNull()
    expect(payload.tempMaxC).toBeNull()
    expect(payload.phMin).toBeNull()
    expect(payload.salinityMinPsu).toBeNull()
    expect(payload.maxStockingDensity).toBeNull()
    expect(payload.stockingUnit).toBeNull()
    expect(payload.doMinMgL).toBe(4.5)
    expect(payload.phMax).toBe(8.5)
    expect(payload.nh3MaxMgL).toBe(0)
  })
})
