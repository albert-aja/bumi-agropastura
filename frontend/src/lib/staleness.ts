import type { Alert } from '../types/api'

const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/

function isValidIsoDate(value: unknown): value is string {
  if (typeof value !== 'string' || !ISO_DATE.test(value)) return false
  const [y, m, d] = value.split('-').map(Number)
  const dt = new Date(Date.UTC(y, m - 1, d))
  return dt.getUTCFullYear() === y && dt.getUTCMonth() === m - 1 && dt.getUTCDate() === d
}

export function waterStaleFrom(alerts: Alert[], zoneId: string): string | null {
  let earliest: string | null = null
  for (const a of alerts) {
    if (a.zoneId !== zoneId || a.code !== 'RECALC_WINDOW_EXCEEDED' || a.status === 'RESOLVED') continue
    const details = a.details && typeof a.details === 'object' && !Array.isArray(a.details) ? a.details : null
    if (!details) continue
    const mod = details.moduleKey
    if (mod !== undefined && mod !== null && mod !== '' && mod !== 'water_balance') continue
    const from = details.staleFrom
    if (!isValidIsoDate(from)) continue
    if (earliest === null || from < earliest) earliest = from
  }
  return earliest
}

export function isStale(date: string | null, staleFrom: string | null): boolean {
  return Boolean(date && staleFrom && date >= staleFrom)
}
