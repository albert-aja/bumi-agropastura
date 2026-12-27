import { describe, expect, it } from 'vitest'
import { CARE_ENCYCLOPEDIA, filterCareEntries } from './careEncyclopedia'

describe('careEncyclopedia', () => {
  it('contains bilingual EN/ID entries with zero excluded species and explicit Halal note on PIG', () => {
    const codes = CARE_ENCYCLOPEDIA.map((e) => e.code)
    expect(codes.length).toBeGreaterThanOrEqual(20)
    expect(codes).not.toContain('LUWAK')
    expect(codes).not.toContain('CROCODILE')
    expect(codes).not.toContain('WHEAT')

    const pig = CARE_ENCYCLOPEDIA.find((e) => e.code === 'PIG')
    expect(pig?.halalNote?.en.toLowerCase()).toContain('halal')
    expect(pig?.halalNote?.id.toLowerCase()).toContain('halal')

    for (const e of CARE_ENCYCLOPEDIA) {
      expect(e.title.en.length).toBeGreaterThan(0)
      expect(e.title.id.length).toBeGreaterThan(0)
      expect(e.warningSigns.en.length).toBeGreaterThan(0)
      expect(e.warningSigns.id.length).toBeGreaterThan(0)
    }
  })

  it('filters by domain and query across code, EN, and ID', () => {
    expect(filterCareEntries(CARE_ENCYCLOPEDIA, '', 'aquaculture').every((e) => e.domain === 'aquaculture')).toBe(true)
    expect(filterCareEntries(CARE_ENCYCLOPEDIA, 'nila', 'all').map((e) => e.code)).toContain('TILAPIA')
    expect(filterCareEntries(CARE_ENCYCLOPEDIA, 'sawit', 'crop').map((e) => e.code)).toContain('OIL_PALM')
  })
})
