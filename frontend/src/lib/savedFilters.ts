import type { WaterStatus } from '../types/api'
import type { ZoneFilter } from './zoneFilter'

export interface SavedZoneFilter {
  id: string
  name: string
  filter: ZoneFilter
}

const STORAGE_KEY = 'bumi.saved_zone_filters.v1'
const QUERY_PARAM = 'zf'
const VALID_STATUSES = new Set<string>(['', 'OK', 'STRESS', 'CRITICAL', 'none'])

function normalizeFilter(raw: unknown): ZoneFilter {
  if (!raw || typeof raw !== 'object') {
    return { query: '', status: '', alertsOnly: false }
  }
  const obj = raw as Record<string, unknown>
  const statusStr = typeof obj.status === 'string' && VALID_STATUSES.has(obj.status)
    ? (obj.status as '' | WaterStatus | 'none')
    : ''
  return {
    query: typeof obj.query === 'string' ? obj.query.slice(0, 120) : '',
    status: statusStr,
    alertsOnly: obj.alertsOnly === true,
  }
}

export function loadSavedZoneFilters(): SavedZoneFilter[] {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY)
    if (!raw) return []
    const parsed = JSON.parse(raw)
    if (!Array.isArray(parsed)) return []
    return parsed
      .filter((item): item is Record<string, unknown> => Boolean(item && typeof item === 'object'))
      .map((item) => ({
        id: typeof item.id === 'string' ? item.id : String(Date.now()),
        name: typeof item.name === 'string' ? item.name.trim().slice(0, 48) : '',
        filter: normalizeFilter(item.filter),
      }))
      .filter((item) => item.name.length > 0)
  } catch {
    return []
  }
}

export function persistSavedZoneFilters(filters: SavedZoneFilter[]): void {
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(filters.slice(0, 20)))
  } catch {
    // Ignore storage quota or private browsing failures.
  }
}

export function encodeZoneFilter(filter: ZoneFilter): string {
  const params = new URLSearchParams()
  if (filter.query.trim()) params.set('q', filter.query.trim())
  if (filter.status) params.set('s', filter.status)
  if (filter.alertsOnly) params.set('a', '1')
  return params.toString()
}

export function decodeZoneFilter(encoded: string | null | undefined): ZoneFilter | null {
  if (!encoded || !encoded.trim()) return null
  const params = new URLSearchParams(encoded)
  const rawStatus = params.get('s') ?? ''
  const status = VALID_STATUSES.has(rawStatus) ? (rawStatus as ZoneFilter['status']) : ''
  const query = (params.get('q') ?? '').slice(0, 120)
  const alertsOnly = params.get('a') === '1'
  if (!query && !status && !alertsOnly) return null
  return { query, status, alertsOnly }
}

export function readZoneFilterFromUrl(search?: string): ZoneFilter | null {
  try {
    const raw = search ?? window.location.search
    const params = new URLSearchParams(raw)
    return decodeZoneFilter(params.get(QUERY_PARAM))
  } catch {
    return null
  }
}

export function buildZoneFilterShareUrl(filter: ZoneFilter, href?: string): string {
  const base = href ?? window.location.href
  const url = new URL(base)
  const encoded = encodeZoneFilter(filter)
  if (encoded) {
    url.searchParams.set(QUERY_PARAM, encoded)
  } else {
    url.searchParams.delete(QUERY_PARAM)
  }
  return url.toString()
}
