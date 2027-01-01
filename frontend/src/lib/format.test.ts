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

describe('alert codes', () => {
  it('shows every alert code that has wording in the reader\'s language', async () => {
    const { en } = await import('../i18n/en')
    const split = (code: string) => code.toLowerCase().split('_').map((w) => w.charAt(0).toUpperCase() + w.slice(1)).join(' ')
    const untranslated = Object.keys(en).filter((k) => k.startsWith('alertCode.')).map((k) => k.slice('alertCode.'.length))
      .filter((code) => formatEnumLabel(code, 'id') === split(code))
    expect(untranslated).toEqual([])
    expect(formatEnumLabel('PARASITE_CONTROL_DUE', 'id')).toBe('Jadwal tinjauan antiparasit')
  })
})
