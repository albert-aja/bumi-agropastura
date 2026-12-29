import { describe, expect, it, vi } from 'vitest'
import { renderToString } from 'react-dom/server'
import { sendOnce } from '../lib/idempotency'
import { buildBody } from '../lib/inventory'

vi.mock('../api/client', () => ({ api: {} }))

const lost = new TypeError('Failed to fetch')
const refusal = (status: number, message: string, code?: string) => Object.assign(new Error(message), { status, code })

/** Server side of the key contract: same key and content replays, other content is refused, a refusal keeps no key. */
function fakeServer(stock: number) {
  const seen = new Map<string, number>()
  const ledger: number[] = []
  const post = (qty: number, reply: 'ok' | 'lost' | 'unreachable' = 'ok') => async (key: string) => {
    if (reply === 'unreachable') throw lost
    if (seen.has(key)) {
      if (seen.get(key) !== qty) throw refusal(409, 'reused', 'IDEMPOTENCY_KEY_REUSED')
    } else {
      if (qty > stock - ledger.reduce((a, b) => a + b, 0)) throw refusal(409, 'not enough unreserved stock')
      seen.set(key, qty)
      ledger.push(qty)
    }
    if (reply === 'lost') throw lost
  }
  return { ledger, post }
}

const { StockTable, LotListSection } = await import('./InventoryPanel')

describe('inventory forms', () => {
  const receipt = { itemId: 'i', binId: 'b', lotCode: ' L1 ', quantity: '2.5' }

  it('sends numbers as numbers and leaves a blank optional date out', () => {
    expect(buildBody('receipts', { ...receipt, expiresOn: '' })).toEqual({ itemId: 'i', binId: 'b', lotCode: 'L1', quantity: 2.5 })
  })
  it('never sends a blank quantity as zero', () => {
    for (const quantity of ['', '0', '-1', 'abc']) expect(buildBody('receipts', { ...receipt, quantity })).toBeNull()
  })
  it('lets only a correction be negative', () => {
    const base = { itemId: 'i', lotId: 'l', binId: 'b', reason: 'count' }
    expect(buildBody('adjustments', { ...base, quantity: '-3' })?.quantity).toBe(-3)
    expect(buildBody('adjustments', { ...base, quantity: '0' })).toBeNull()
  })
  it('does not post an edited entry when the first one was recorded but its reply was lost', async () => {
    const server = fakeServer(100)
    const first = await sendOnce(null, server.post(5, 'lost'))
    const edited = await sendOnce(first.held, server.post(6))
    expect(server.ledger).toEqual([5])
    expect([first.result.kind, edited.result.kind]).toEqual(['unknown', 'recorded'])
    // the user has been told, so the next save is a new entry
    expect((await sendOnce(edited.held, server.post(6))).result.kind).toBe('saved')
    expect(server.ledger).toEqual([5, 6])
  })
  it('does not post twice when the entry is changed, refused and changed back', async () => {
    const server = fakeServer(100)
    const first = await sendOnce(null, server.post(5, 'lost'))
    const tooMuch = await sendOnce(first.held, server.post(500))
    expect(tooMuch.result.kind).toBe('recorded')
    expect(server.ledger).toEqual([5])
  })
  it('posts the edited entry when the first one never arrived', async () => {
    const server = fakeServer(100)
    const first = await sendOnce(null, server.post(5, 'unreachable'))
    const edited = await sendOnce(first.held, server.post(6))
    expect(edited).toEqual({ held: null, result: { kind: 'saved' } })
    expect(server.ledger).toEqual([6])
  })
  it('replays an unchanged retry', async () => {
    const server = fakeServer(100)
    const first = await sendOnce(null, server.post(5, 'lost'))
    expect((await sendOnce(first.held, server.post(5))).result.kind).toBe('saved')
    expect(server.ledger).toEqual([5])
  })
  it('drops the key after a refusal, unless an earlier result is still unknown', async () => {
    const refuse = (status: number) => () => Promise.reject(refusal(status, 'no'))
    expect((await sendOnce(null, refuse(409))).held).toBeNull()
    expect((await sendOnce(null, refuse(503))).held).not.toBeNull()
    const unknown = await sendOnce(null, () => Promise.reject(lost))
    // an expired session is refused before the key is looked at, so it says nothing about the first send
    const expired = await sendOnce(unknown.held, refuse(401))
    expect(expired.result.kind).toBe('refused')
    expect(expired.held).toEqual(unknown.held)
  })
  it('makes a key without crypto.randomUUID, which plain HTTP pages lack', async () => {
    vi.stubGlobal('crypto', {})
    try {
      const keys: string[] = []
      for (let i = 0; i < 2; i++) await sendOnce(null, async (k) => { keys.push(k) })
      expect(keys[0]).toBeTruthy()
      expect(keys[0]).not.toBe(keys[1])
    } finally { vi.unstubAllGlobals() }
  })
  it('shows stock with unit and translated headings', () => {
    const h = renderToString(<StockTable locale="id" stock={[
      { itemId: 'i', code: 'UREA', name: 'Urea', uomCode: 'kg', onHand: 100, expired: 5, reserved: 20, available: 75, reorderThreshold: null, lowStock: false },
    ]} />)
    expect(h).toContain('UREA')
    expect(h).toContain('Tersedia')
    expect(h).toContain('inv-warn')
  })
  it('shows held lot badges and hides hold controls when read-only', () => {
    const h = renderToString(<LotListSection
      itemName="Corn"
      locale="en"
      canHold={false}
      lots={[
        { lotId: 'l1', lotCode: 'C-1', expiresOn: null, expired: false, onHand: 10, unitCostIdr: null, currency: null, blocked: true, blockReason: 'manual' },
        { lotId: 'l2', lotCode: 'C-2', expiresOn: null, expired: false, onHand: 5, unitCostIdr: null, currency: null, blocked: true, blockReason: 'trace_lot' },
      ]}
    />)
    expect(h).toContain('Held (manual)')
    expect(h).toContain('Held (trace lot)')
    expect(h).not.toContain('Hold lot')
  })
  it('shows release button only for manual holds when supervisor can hold', () => {
    const h = renderToString(<LotListSection
      itemName="Corn"
      locale="en"
      canHold={true}
      lots={[
        { lotId: 'l1', lotCode: 'C-1', expiresOn: null, expired: false, onHand: 10, unitCostIdr: null, currency: null, blocked: true, blockReason: 'manual' },
        { lotId: 'l2', lotCode: 'C-2', expiresOn: null, expired: false, onHand: 5, unitCostIdr: null, currency: null, blocked: true, blockReason: 'trace_lot' },
        { lotId: 'l3', lotCode: 'C-3', expiresOn: null, expired: false, onHand: 8, unitCostIdr: null, currency: null, blocked: false, blockReason: null },
      ]}
    />)
    expect(h).toContain('Release hold')
    expect(h).toContain('Hold lot')
  })
})
