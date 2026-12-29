import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../lib/auth', () => ({ getSession: async () => ({ accessToken: 'tok', userId: 'u' }) }))

import { api, resetRequestCache } from './client'

const json = (body: unknown) => new Response(JSON.stringify(body), { status: 200 })

describe('api client read coalescing', () => {
  beforeEach(() => resetRequestCache())

  it('coalesces concurrent identical GETs into one fetch', async () => {
    const fetchMock = vi.fn(async () => json({ ok: 1 }))
    vi.stubGlobal('fetch', fetchMock)
    const [a, b, c] = await Promise.all([api.farmOverview('f1'), api.farmOverview('f1'), api.farmOverview('f1')])
    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(a).toEqual(b)
    expect(a).not.toBe(c) // each caller gets its own parsed copy
  })

  it('does not coalesce different URLs and refetches after settle', async () => {
    const fetchMock = vi.fn(async () => json([]))
    vi.stubGlobal('fetch', fetchMock)
    await Promise.all([api.deviceHealth('f1'), api.deviceHealth('f2')])
    expect(fetchMock).toHaveBeenCalledTimes(2)
    await api.deviceHealth('f1')
    expect(fetchMock).toHaveBeenCalledTimes(3)
  })

  it('caches bootstrap/farms briefly, then a mutation clears the cache', async () => {
    const fetchMock = vi.fn(async () => json([]))
    vi.stubGlobal('fetch', fetchMock)
    await api.farms()
    await api.farms()
    expect(fetchMock).toHaveBeenCalledTimes(1)
    await api.bootstrap()
    await api.bootstrap()
    expect(fetchMock).toHaveBeenCalledTimes(2)
    await api.createFarm('o1', {} as never)
    expect(fetchMock).toHaveBeenCalledTimes(3)
    await api.farms()
    await api.bootstrap()
    expect(fetchMock).toHaveBeenCalledTimes(5)
  })

  it('expires the metadata cache after the TTL', async () => {
    vi.useFakeTimers()
    const fetchMock = vi.fn(async () => json([]))
    vi.stubGlobal('fetch', fetchMock)
    await api.farms()
    vi.advanceTimersByTime(3000)
    await api.farms()
    expect(fetchMock).toHaveBeenCalledTimes(2)
    vi.useRealTimers()
  })

  it('does not cache failures', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response('{}', { status: 500 }))
      .mockResolvedValueOnce(json([]))
    vi.stubGlobal('fetch', fetchMock)
    await expect(api.farms()).rejects.toThrow()
    await expect(api.farms()).resolves.toEqual([])
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })
})
