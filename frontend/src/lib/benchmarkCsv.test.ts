import { describe, expect, it } from 'vitest'
import { buildBenchmarkCsv, escapeCsvCell } from './benchmarkCsv'
import type { FarmBenchmarkRow, FarmTrendBucket } from '../types/api'

describe('benchmarkCsv', () => {
  it('escapes commas, quotes, newlines, and neutralizes spreadsheet formulas', () => {
    expect(escapeCsvCell('Estate, North')).toBe('"Estate, North"')
    expect(escapeCsvCell('Say "hi"')).toBe('"Say ""hi"""')
    expect(escapeCsvCell('=SUM(A1:A2)')).toBe("'=SUM(A1:A2)")
    expect(escapeCsvCell('+1+2')).toBe("'+1+2")
    expect(escapeCsvCell('-cmd')).toBe("'-cmd")
    expect(escapeCsvCell('@alert')).toBe("'@alert")
    expect(escapeCsvCell(null)).toBe('')
    expect(escapeCsvCell(undefined)).toBe('')
    expect(escapeCsvCell(42.5)).toBe('42.5')
  })

  it('exports benchmark rows and weekly/seasonal trend series in RFC 4180 CRLF format', () => {
    const rows: FarmBenchmarkRow[] = [{
      farmId: 'f1',
      farmCode: 'EST-01',
      farmName: 'North, Block',
      zones: 4,
      mappedAreaHa: 12.5,
      activeAlerts: 1,
      alertsPer100Ha: 8,
      waterStressPct: 25,
      sensorStalenessPct: null,
      completenessPct: 100,
    }]
    const trends: FarmTrendBucket[] = [{
      farmId: 'f1',
      farmCode: 'EST-01',
      farmName: '=Injected',
      bucketStart: '2026-12-21',
      bucketEnd: '2026-12-27',
      bucketLabel: '2026-12-21',
      alertsPer100Ha: 8,
      waterStressPct: null,
      sensorStalenessPct: 0,
      completenessPct: 75,
    }]

    const csv = buildBenchmarkCsv(rows, trends, 'weekly')
    const lines = csv.trimEnd().split('\r\n')
    expect(lines).toHaveLength(3)
    expect(lines[0]).toContain('section,period,farmCode,farmName')
    expect(lines[1]).toBe('benchmark,current,EST-01,"North, Block",4,12.5,1,8,25,,100')
    expect(lines[2]).toBe("trend_weekly,2026-12-21,EST-01,'=Injected,,,,8,,0,75")
  })
})
