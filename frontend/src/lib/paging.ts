import type { PageResponse } from '../types/api'

export const PAGE_LIMIT = 200
export const DEFAULT_PAGE_SIZE = 25
export const PAGE_SIZE_OPTIONS = [10, 25, 50, 100] as const

/** Backward-safe parser accepting either a typed PageResponse envelope or a raw array. */
export function toPage<T>(data: PageResponse<T> | T[], fallbackLimit = DEFAULT_PAGE_SIZE, fallbackOffset = 0): PageResponse<T> {
  if (Array.isArray(data)) {
    return {
      items: data,
      limit: fallbackLimit,
      offset: fallbackOffset,
      totalCount: data.length,
      hasMore: false,
    }
  }
  const items = Array.isArray(data?.items) ? data.items : []
  const limit = typeof data?.limit === 'number' && data.limit > 0 ? data.limit : fallbackLimit
  const offset = typeof data?.offset === 'number' && data.offset >= 0 ? data.offset : fallbackOffset
  const totalCount = typeof data?.totalCount === 'number' && data.totalCount >= 0 ? data.totalCount : items.length
  const hasMore = typeof data?.hasMore === 'boolean' ? data.hasMore : offset + items.length < totalCount
  return { items, limit, offset, totalCount, hasMore }
}

export function mergePage<T extends { id: string }>(current: T[], next: T[]): T[] {
  const seen = new Set(current.map((r) => r.id))
  const out = [...current]
  for (const row of next) {
    if (!seen.has(row.id)) {
      seen.add(row.id)
      out.push(row)
    }
  }
  return out
}

export async function fetchAll<T extends { id: string }>(
  page: (offset: number) => Promise<T[]>,
  limit = PAGE_LIMIT,
  maxPages = 25,
): Promise<{ rows: T[]; complete: boolean }> {
  let rows: T[] = []
  for (let i = 0; i < maxPages; i++) {
    const batch = await page(i * limit)
    rows = mergePage(rows, batch)
    if (batch.length < limit) return { rows, complete: true }
  }
  return { rows, complete: false }
}
