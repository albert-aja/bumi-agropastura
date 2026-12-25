import { describe, expect, it } from 'vitest'
import { fmtDate, fmtFixed, fmtNum } from './locale'

describe('number and date formats', () => {
  it('uses Indonesian separators', () => {
    expect(fmtNum(1234.5, 'id')).toBe('1.234,5')
    expect(fmtNum(1234.5, 'en')).toBe('1,234.5')
    expect(fmtNum('12.25', 'id')).toBe('12,25')
    expect(fmtFixed(0.5, 'id', 2)).toBe('0,50')
  })
  it('keeps missing values missing', () => {
    expect(fmtNum(null, 'id')).toBe('—')
    expect(fmtDate(undefined, 'id')).toBe('—')
    expect(fmtNum('n/a', 'id')).toBe('n/a')
  })
  it('writes dates with Indonesian month names', () => {
    expect(fmtDate('2026-12-25', 'id')).toBe('25 Des 2026')
    expect(fmtDate('2026-12-25', 'en')).toBe('25 Dec 2026')
    expect(fmtDate('soon', 'id')).toBe('soon')
  })
})
