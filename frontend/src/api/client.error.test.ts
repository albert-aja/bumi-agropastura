import { describe, expect, it, beforeEach } from 'vitest'
import { toApiError } from './client'

function jsonResponse(body: unknown, status: number, statusText = ''): Response {
  return new Response(JSON.stringify(body), {
    status,
    statusText,
    headers: { 'Content-Type': 'application/json' },
  })
}

describe('toApiError', () => {
  beforeEach(() => {
    // node env: loadStoredLocale() safely defaults to 'en' when localStorage is absent
  })

  it('preserves specific server detail alongside translated code message', async () => {
    const err = await toApiError(jsonResponse(
      { code: 'CONFLICT', detail: 'only 4 untagged head in this group' },
      409,
      '',
    ))
    expect(err.status).toBe(409)
    expect(err.code).toBe('CONFLICT')
    expect(err.message).toContain('only 4 untagged head in this group')
    expect(err.message).toContain('conflicts with the current record state')
  })

  it('falls back to localized message when statusText and body are empty', async () => {
    const res4xx = new Response('', { status: 400, statusText: '' })
    const err4xx = await toApiError(res4xx)
    expect(err4xx.message.length).toBeGreaterThan(0)

    const res5xx = new Response('', { status: 500, statusText: '' })
    const err5xx = await toApiError(res5xx)
    expect(err5xx.message.length).toBeGreaterThan(0)
    expect(err5xx.message).not.toBe(err4xx.message)
  })

  it('returns server detail for ResponseStatusException responses', async () => {
    const err = await toApiError(jsonResponse(
      { code: 'CONFLICT', detail: 'Lot code already exists on this farm' },
      409,
      '',
    ))
    expect(err.message).toContain('Lot code already exists on this farm')
  })

  it('adds the reference to a 5xx message', async () => {
    const err = await toApiError(jsonResponse({ code: 'INTERNAL_ERROR', requestId: 'req-12345678' }, 500))
    expect(err.requestId).toBe('req-12345678')
    expect(err.message).toContain('Reference: req-12345678')
  })

  it('keeps a 4xx message unchanged', async () => {
    const body = { code: 'CONFLICT', detail: 'only 4 untagged head in this group' }
    const plain = await toApiError(jsonResponse(body, 409))
    const traced = await toApiError(jsonResponse({ ...body, requestId: 'req-12345678' }, 409))
    expect(traced.requestId).toBe('req-12345678')
    expect(traced.message).toBe(plain.message)
  })

  it('works without a requestId', async () => {
    const err = await toApiError(jsonResponse({ code: 'INTERNAL_ERROR' }, 500))
    expect(err.requestId).toBeUndefined()
    expect(err.message).not.toContain('Reference')
  })
})
