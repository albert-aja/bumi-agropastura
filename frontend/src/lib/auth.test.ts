import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { getSession, onAuthStateChange, signInWithPassword, signOut } from './auth'

function mockStorage() {
  const store = new Map<string, string>()
  return {
    getItem: (k: string) => store.get(k) ?? null,
    setItem: (k: string, v: string) => { store.set(k, v) },
    removeItem: (k: string) => { store.delete(k) },
  }
}

beforeEach(() => {
  vi.stubGlobal('localStorage', mockStorage())
})

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('backend auth proxy client', () => {
  it('signs in through /api/v1/auth/login and stores session', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify({
      accessToken: 'jwt-1',
      refreshToken: 'ref-1',
      expiresIn: 3600,
      userId: 'user-1',
    }), { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)

    const events: Array<string | null> = []
    const unsub = onAuthStateChange((s) => events.push(s?.userId ?? null))

    const res = await signInWithPassword('user@example.com', 'secret')
    expect(res.error).toBeNull()
    expect(fetchMock).toHaveBeenCalledWith(
      'http://localhost:8080/api/v1/auth/login',
      expect.objectContaining({ method: 'POST' }),
    )
    const session = await getSession()
    expect(session?.accessToken).toBe('jwt-1')
    expect(session?.email).toBe('user@example.com')
    expect(events).toEqual(['user-1'])

    await signOut()
    expect(await getSession()).toBeNull()
    expect(events).toEqual(['user-1', null])
    unsub()
  })

  it('refreshes near-expiry session through /api/v1/auth/refresh', async () => {
    localStorage.setItem('bumi.auth.session', JSON.stringify({
      accessToken: 'old-jwt',
      refreshToken: 'ref-1',
      expiresAtMs: Date.now() + 10_000,
      userId: 'user-1',
      email: 'user@example.com',
    }))

    const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify({
      accessToken: 'new-jwt',
      refreshToken: 'ref-2',
      expiresIn: 3600,
      userId: 'user-1',
    }), { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)

    const session = await getSession()
    expect(fetchMock).toHaveBeenCalledWith(
      'http://localhost:8080/api/v1/auth/refresh',
      expect.objectContaining({ method: 'POST' }),
    )
    expect(session?.accessToken).toBe('new-jwt')
    expect(session?.refreshToken).toBe('ref-2')
  })
})
