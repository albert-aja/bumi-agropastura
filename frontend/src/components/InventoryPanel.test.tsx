import { describe, expect, it, vi } from 'vitest'
import { renderToString } from 'react-dom/server'
import { buildBody, sentFor } from '../lib/inventory'

vi.mock('../api/client', () => ({ api: {} }))
const { StockTable } = await import('./InventoryPanel')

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
  it('keeps the key for a retry of the same entry and changes it for another', () => {
    const first = sentFor({ content: '', key: '' }, 'a')
    expect(first.key).not.toBe('')
    expect(sentFor(first, 'a').key).toBe(first.key)
    expect(sentFor(first, 'b').key).not.toBe(first.key)
  })
  it('shows stock with unit and translated headings', () => {
    const h = renderToString(<StockTable locale="id" stock={[
      { itemId: 'i', code: 'UREA', name: 'Urea', uomCode: 'kg', onHand: 100, expired: 5, reserved: 20, available: 75 },
    ]} />)
    expect(h).toContain('UREA')
    expect(h).toContain('Tersedia')
    expect(h).toContain('inv-warn')
  })
})
