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

  it('includes Tier 2 Part 2 fruits, spices, hydroponic greens, bees, eels, and oyster', () => {
    const codes = CARE_ENCYCLOPEDIA.map((e) => e.code)
    for (const c of [
      'CITRUS', 'DURIAN', 'AVOCADO', 'PINEAPPLE', 'MANGO',
      'GINGER', 'TURMERIC', 'BLACK_PEPPER', 'GRAPES', 'STRAWBERRY',
      'LETTUCE', 'PAK_CHOI', 'KALE', 'SPINACH_BAYAM', 'KANGKUNG',
      'BEE_TRIGONA', 'BEE_HONEY', 'EEL_SIDAT', 'EEL_BELUT', 'OYSTER',
    ]) {
      expect(codes).toContain(c)
    }
    expect(CARE_ENCYCLOPEDIA.find((e) => e.code === 'BEE_TRIGONA')?.traits.en).toContain('uses_feed = false')
    expect(CARE_ENCYCLOPEDIA.find((e) => e.code === 'OYSTER')?.traits.en).toContain('uses_feed = false')
  })

  it('includes Phase 3 bioconversion substrate entries (BSF, Jamur Tiram, Jamur Merang)', () => {
    const bio = filterCareEntries(CARE_ENCYCLOPEDIA, '', 'bioconversion')
    expect(bio.map((e) => e.code)).toEqual(['BSF_MAGGOT', 'JAMUR_TIRAM', 'JAMUR_MERANG'])
    for (const entry of bio) {
      expect(entry.traits.en).toContain('PLACEHOLDER')
      expect(entry.traits.id).toContain('PLACEHOLDER')
    }
  })
})
