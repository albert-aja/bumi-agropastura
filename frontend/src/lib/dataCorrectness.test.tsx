import { renderToString } from 'react-dom/server'
import { afterEach, describe, expect, it, vi } from 'vitest'

vi.mock('./supabase', () => ({ supabase: { auth: { getSession: async () => ({ data: { session: null } }) } } }))

import { api, ApiError } from '../api/client'
import LoadBanner from '../components/LoadBanner'
import { t } from '../i18n'
import { farmTodayIso } from './farmDate'
import { newKey, sendHeld } from './idempotency'
import { createLatest, isNetworkError, loadErrorText, loadPerFarm } from './loads'

afterEach(() => vi.unstubAllGlobals())

describe('farm-local dates', () => {
  const lateEvening = new Date('2026-12-28T20:30:00Z')
  const browserDay = new Intl.DateTimeFormat('en-CA', { year: 'numeric', month: '2-digit', day: '2-digit' }).format(lateEvening)

  it('uses the calendar of the farm', () => {
    expect(farmTodayIso('Asia/Jakarta', lateEvening)).toBe('2026-12-29')
    expect(farmTodayIso('UTC', lateEvening)).toBe('2026-12-28')
  })

  it('falls back to the browser day without a usable time zone', () => {
    expect(farmTodayIso(null, lateEvening)).toBe(browserDay)
    expect(farmTodayIso(undefined, lateEvening)).toBe(browserDay)
    expect(farmTodayIso('Not/AZone', lateEvening)).toBe(browserDay)
  })
})

type Reply = 'lost' | number | { status: number; code: string }

/** Stubs `fetch` with one reply per call and returns the Idempotency-Key each call carried. */
function server(...replies: Reply[]) {
  const keys: string[] = []
  vi.stubGlobal('fetch', async (_url: string, init: RequestInit) => {
    keys.push((init.headers as Record<string, string>)['Idempotency-Key'])
    const reply = replies.shift() ?? 200
    if (reply === 'lost') throw new TypeError('Failed to fetch')
    const { status, code } = typeof reply === 'number' ? { status: reply, code: undefined } : reply
    return new Response(JSON.stringify(status < 300 ? { id: 'x' } : { detail: 'no', code }), { status })
  })
  return keys
}

describe('retry of a keyed write', () => {
  const crew = (farm: string, name: string, at = '2026-12-28T01:00:00.000Z') =>
    api.createCrew(farm, { id: newKey(), code: 'C1', name, at } as { code: string; name: string }, newKey())

  it.each([['no reply', 'lost' as const], ['a server error', 500]])('keeps the key after %s', async (_, first) => {
    const keys = server(first)
    await expect(crew(`f-${first}`, 'A')).rejects.toBeTruthy()
    await crew(`f-${first}`, 'A', '2026-12-28T01:00:09.000Z')
    await crew(`f-${first}`, 'A')
    expect(keys[1]).toBe(keys[0])
    expect(keys[2]).not.toBe(keys[0]) // confirmed: the next entry is a new one
  })

  it('takes a new key for a changed entry or another path, and keeps the unanswered one', async () => {
    const keys = server('lost')
    await expect(crew('f2', 'A')).rejects.toBeTruthy()
    await crew('f2', 'B')
    await crew('f3', 'A')
    await crew('f2', 'A')
    expect(new Set(keys.slice(0, 3)).size).toBe(3)
    expect(keys[3]).toBe(keys[0])
  })

  it('keeps the key through a refusal that says nothing about the first send', async () => {
    const keys = server('lost', 401)
    await expect(crew('f4', 'A')).rejects.toBeTruthy()
    await expect(crew('f4', 'A')).rejects.toBeInstanceOf(ApiError)
    await crew('f4', 'A')
    expect(new Set(keys).size).toBe(1)
  })

  it('says the first send was recorded, then starts over', async () => {
    const keys = server('lost', { status: 409, code: 'IDEMPOTENCY_KEY_REUSED' })
    await expect(crew('f5', 'A')).rejects.toBeTruthy()
    await expect(crew('f5', 'A')).rejects.toMatchObject({ code: 'IDEMPOTENCY_KEY_REUSED', message: t('en', 'ui.alreadyRecorded') })
    await crew('f5', 'A')
    expect(keys[2]).not.toBe(keys[0])
  })

  it('returns the reply of the server', async () => {
    await expect(sendHeld('/p', '{}', 'k', async (key) => `${key}!`)).resolves.toBe('k!')
  })
})

describe('switching zones', () => {
  it('ignores the late reply of the zone that was left', async () => {
    const request = createLatest()
    let shown = ''
    const reply: Record<string, (rows: string) => void> = {}
    const load = (zone: string) => {
      const isLatest = request.next()
      return new Promise<string>((resolve) => { reply[zone] = resolve }).then((rows) => { if (isLatest()) shown = rows })
    }
    const a = load('A')
    const olderA = request.current()
    const b = load('B')
    reply.B('rows of B')
    reply.A('rows of A')
    await Promise.all([a, b])
    expect(shown).toBe('rows of B')
    expect(olderA()).toBe(false)
  })
})

describe('loading several farms', () => {
  const farms = [{ id: '1', name: 'North' }, { id: '2', name: 'South' }]

  it('keeps the farms that loaded and names the one that did not, with Retry', async () => {
    const { loaded, failed } = await loadPerFarm(farms, async (farm) => {
      if (farm.id === '2') throw new ApiError(500, 'boom')
      return farm.name
    })
    expect(loaded).toEqual(['North'])
    const html = renderToString(<LoadBanner error={null} failed={failed} onRetry={() => {}} locale="en" />)
    expect(html).toContain('South')
    expect(html).not.toContain('North')
    expect(html).toContain(t('en', 'common.retry'))
    expect(html).not.toContain(t('en', 'ui.offline'))
  })

  it.each(['en', 'id'] as const)('calls only a missing reply unreachable (%s)', (locale) => {
    const http = new ApiError(500, 'boom')
    expect(isNetworkError(http)).toBe(false)
    expect(loadErrorText(http, locale)).toBe(`${t(locale, 'ui.serverError', { status: 500 })} boom`)
    expect(loadErrorText(http, locale)).not.toContain(t(locale, 'ui.offline'))
    expect(isNetworkError(new TypeError("Cannot read properties of undefined"))).toBe(false)
    expect(loadErrorText(new TypeError('Failed to fetch'), locale)).toBe(t(locale, 'ui.unreachable'))
  })

  it('shows nothing when everything loaded', () => {
    expect(renderToString(<LoadBanner error={null} onRetry={() => {}} locale="en" />)).toBe('')
  })
})
