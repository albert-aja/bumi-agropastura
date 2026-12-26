import { describe, expect, it } from 'vitest'
import { fetchAll, mergePage } from './paging'

describe('paging', () => {
  it('drops rows that moved to the next page', () => {
    expect(mergePage([{ id: 'a' }, { id: 'b' }], [{ id: 'b' }, { id: 'c' }]).map((r) => r.id)).toEqual(['a', 'b', 'c'])
  })

  it('reads on until a short page', async () => {
    const all = Array.from({ length: 5 }, (_, i) => ({ id: String(i) }))
    const got = await fetchAll(async (offset) => all.slice(offset, offset + 2), 2)
    expect(got).toEqual({ rows: all, complete: true })
  })

  it('says when it stopped early', async () => {
    let n = 0
    const got = await fetchAll(async () => [{ id: String(n++) }], 1, 3)
    expect([got.rows.length, got.complete]).toEqual([3, false])
  })
})
