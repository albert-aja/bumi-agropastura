import { describe, expect, it } from 'vitest'
import { formatEnumLabel } from './format'

describe('formatEnumLabel', () => {
  it('turns backend enums into words', () => {
    expect(formatEnumLabel('FLOW_METER')).toBe('Flow Meter')
    expect(formatEnumLabel('SOIL_PROBE')).toBe('Soil Probe')
    expect(formatEnumLabel('DATA_INCOMPLETE')).toBe('Incomplete Data')
    expect(formatEnumLabel('TELEMETRY_STALE', 'id')).toBe('Telemetri Basi')
    expect(formatEnumLabel(null)).toBe('—')
  })
})
