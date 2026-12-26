import { describe, expect, it } from 'vitest'
import { toCsv } from './csv'

describe('toCsv', () => {
  it('keeps negative numbers as numbers', () => {
    expect(toCsv([{ item: 'Urea', quantity: -5 }])).toBe('"item","quantity"\r\n"Urea",-5')
  })

  it('escapes text that a spreadsheet would run', () => {
    for (const text of ['=SUM(A1)', '+1', '-5 mm mesh', '@x', '\t=1', '\r=1']) {
      expect(toCsv([{ name: text }])).toContain(`"'${text}"`)
    }
  })

  it('doubles quotes and leaves null empty', () => {
    expect(toCsv([{ a: 'say "hi"', b: null }])).toBe('"a","b"\r\n"say ""hi""",""')
  })

  it('returns an empty string for no rows', () => {
    expect(toCsv([])).toBe('')
  })
})
