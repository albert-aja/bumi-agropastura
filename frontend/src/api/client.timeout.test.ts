import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../lib/auth', () => ({ getSession: async () => ({ accessToken: 'tok', userId: 'u' }) }))

import { en } from '../i18n/en'
import { api, resetRequestCache } from './client'

/** A fetch that never answers and rejects the way browsers do when its signal aborts. */
const hanging = () => vi.fn((_url: string, init: RequestInit) => new Promise<Response>((_ok, no) => {
  const signal = init.signal!
  signal.addEventListener('abort', () => no(signal.reason))
}))

describe('api client timeouts', () => {
  beforeEach(() => resetRequestCache())
  afterEach(() => { vi.useRealTimers(); vi.unstubAllGlobals(); vi.restoreAllMocks() })

  it('says the request timed out when its own 30 second limit passes', async () => {
    vi.useFakeTimers()
    vi.stubGlobal('fetch', hanging())
    const call = expect(api.ownerDashboard('f1', 'a', 'b')).rejects.toMatchObject(
      { name: 'TimeoutError', message: en['ui.timeout'] })
    await vi.advanceTimersByTimeAsync(30_000)
    await call
  })

  it('says the same when the limit came from the caller signal', async () => {
    const limit = new AbortController()
    vi.spyOn(AbortSignal, 'timeout').mockReturnValue(limit.signal)
    vi.stubGlobal('fetch', hanging())
    const call = expect(api.sensors('f1')).rejects.toMatchObject({ name: 'TimeoutError', message: en['ui.timeout'] })
    await new Promise((r) => setTimeout(r, 0))
    limit.abort(new DOMException('signal timed out', 'TimeoutError'))
    await call
  })
})
