export const PAGE_LIMIT = 200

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
