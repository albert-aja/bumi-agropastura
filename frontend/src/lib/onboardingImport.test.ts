import { describe, expect, it } from 'vitest'
import { ONBOARDING_CSV_TEMPLATE, parseOnboardingCsv, splitCsvLine } from './onboardingImport'

describe('onboardingImport', () => {
  it('handles quoted CSV cells with escaped quotes', () => {
    expect(splitCsvLine('zone,Z1,"North ""Main"" Bed",1200,BLK-1,loam')).toEqual([
      'zone',
      'Z1',
      'North "Main" Bed',
      '1200',
      'BLK-1',
      'loam',
    ])
  })

  it('validates the built-in template cleanly with zero errors', () => {
    const res = parseOnboardingCsv(ONBOARDING_CSV_TEMPLATE, 'farm-1', new Set(['loam']))
    expect(res.rows).toHaveLength(3)
    expect(res.validCount).toBe(3)
    expect(res.errorCount).toBe(0)
  })

  it('flags duplicates, invalid area, and unknown soil while keeping blank area null', () => {
    const csv = [
      'kind,code,name,area_m2,block_code,soil_code',
      'block,B1,Block 1,,,',
      'block,B1,Block Dup,-5,,',
      'zone,Z1,Zone Bad,,,unknown_soil',
    ].join('\n')
    const res = parseOnboardingCsv(csv, 'farm-1', new Set(['loam']))
    expect(res.rows[0].areaM2).toBeNull()
    expect(res.rows[0].errors).toEqual([])
    expect(res.rows[1].errors).toContain('duplicate_in_file')
    expect(res.rows[1].errors).toContain('invalid_area')
    expect(res.rows[2].errors).toContain('unknown_soil')
    expect(res.validCount).toBe(1)
    expect(res.errorCount).toBe(2)
  })
})
