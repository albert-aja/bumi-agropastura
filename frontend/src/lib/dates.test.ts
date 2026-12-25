import { describe, expect, it } from 'vitest'
import { farmLocalDate } from './dates'

describe('farmLocalDate', () => {
  it('uses farm timezone around UTC midnight', () => {
    const instant = new Date('2026-12-31T17:30:00.000Z')
    expect(farmLocalDate('Asia/Jakarta', instant)).toBe('2027-01-01')
    expect(farmLocalDate('America/Los_Angeles', instant)).toBe('2026-12-31')
  })
})
