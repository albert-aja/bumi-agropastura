import { describe, expect, it } from 'vitest'
import { eventTypesFor, num } from './AquaculturePanel'

describe('aquaculture form rules', () => {
  it('offers no feeding where nothing is fed, and drying only for seaweed', () => {
    const seaweed = eventTypesFor({ usesFeed: false, commodityGroup: 'macroalgae' })
    expect(seaweed).not.toContain('feeding')
    expect(seaweed).toContain('drying_yield')
    const fish = eventTypesFor({ usesFeed: true, commodityGroup: 'finfish_marine' })
    expect(fish).toContain('feeding')
    expect(fish).not.toContain('drying_yield')
  })

  it('never turns a blank field into zero', () => {
    expect(num('')).toBeUndefined()
    expect(num('  ')).toBeUndefined()
    expect(num('0')).toBe(0)
  })
})
