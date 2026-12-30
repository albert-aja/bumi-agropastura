import type { FarmBenchmarkRow, FarmTrendBucket } from '../types/api'

const FORMULA_PREFIX = /^[=+\-@\t\r]/

/** RFC 4180 CSV cell escaping with formula-injection neutralization (OWASP). */
export function escapeCsvCell(value: string | number | null | undefined): string {
  if (value === null || value === undefined) return ''
  let str = String(value)
  if (FORMULA_PREFIX.test(str)) str = `'${str}`
  if (/[",\r\n]/.test(str)) return `"${str.replace(/"/g, '""')}"`
  return str
}

export function buildBenchmarkCsv(
  benchmarkRows: FarmBenchmarkRow[],
  trendBuckets: FarmTrendBucket[],
  granularity: 'weekly' | 'seasonal',
): string {
  const lines: string[] = []
  lines.push([
    'section', 'period', 'farmCode', 'farmName', 'zones', 'mappedAreaHa',
    'activeAlerts', 'alertsPer100Ha', 'waterStressPct', 'sensorStalenessPct', 'completenessPct',
  ].map(escapeCsvCell).join(','))

  for (const r of benchmarkRows) {
    lines.push([
      'benchmark', 'current', r.farmCode, r.farmName, r.zones, r.mappedAreaHa,
      r.activeAlerts, r.alertsPer100Ha, r.waterStressPct, r.sensorStalenessPct, r.completenessPct,
    ].map(escapeCsvCell).join(','))
  }

  for (const b of trendBuckets) {
    lines.push([
      `trend_${granularity}`, b.bucketLabel, b.farmCode, b.farmName, '', '',
      '', b.alertsPer100Ha, b.waterStressPct, b.sensorStalenessPct, b.completenessPct,
    ].map(escapeCsvCell).join(','))
  }

  return lines.join('\r\n') + '\r\n'
}
