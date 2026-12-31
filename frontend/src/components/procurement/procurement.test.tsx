import { describe, expect, it, vi } from 'vitest'
import { renderToString } from 'react-dom/server'
import type { GoodsReceipt, PurchaseRequest, Scorecard, StockCount, StockCountLine } from '../../types/api'

vi.mock('../../api/client', () => ({ api: {} }))

const { confirmProblem } = await import('./ReceiptReview')
const { orderBody } = await import('./StockOrderForm')
const { orderDraft } = await import('./PurchaseRequests')
const { ScorecardView } = await import('./Suppliers')
const { CountCard, needsDecision, postDecisions } = await import('../inventory/StockCountReview')

const receipt = (...flags: string[]) => ({ flags }) as unknown as GoodsReceipt

const line = (over: Partial<StockCountLine>): StockCountLine => ({
  id: 'l1', itemId: 'i', itemName: 'Feed', uomCode: 'kg', lotId: 'lot', lotCode: 'L1', countedQty: 47,
  bookAtCount: 50, bookNow: 50, correctionQty: null, unitCostIdr: 900, flags: [], ...over,
})
const count = (lines: StockCountLine[]): StockCount => ({
  id: 'c', binId: 'b', binCode: 'A1', countedAt: '2026-06-01T00:00:00Z', notes: null, status: 'submitted',
  recordedBy: 'u', decidedBy: null, decisionNote: null, samePerson: false, lines,
})

describe('procurement', () => {
  it('asks a manager for an over-delivery and a note for expired goods', () => {
    expect(confirmProblem(receipt('OVER'), 'ok', '', false)).toBe('prc.problem.manager')
    expect(confirmProblem(receipt('EXPIRED'), '', '', true)).toBe('prc.problem.note')
  })

  it('needs a code, a supplier and a positive quantity for an order', () => {
    const head = { orderCode: 'PO-1', supplierId: 's', orderDate: '2026-06-01', expectedDate: '', notes: '' }
    expect(orderBody(head, [{ itemId: 'i', quantity: '0', price: '' }])).toBeNull()
    expect(orderBody(head, [{ itemId: 'i', quantity: '5', price: '' }])).not.toBeNull()
  })

  it('leaves out request lines that are already on an order', () => {
    const request = { lines: [{ id: 'a', itemId: 'i', quantity: 1, orderCode: 'PO-1' }, { id: 'b', itemId: 'j', quantity: 2, orderCode: null }] }
    expect(orderDraft(request as unknown as PurchaseRequest).lines).toEqual([{ itemId: 'j', quantity: 2, requestLineId: 'b' }])
  })

  it('says when a supplier has too little history', () => {
    const card = { finishedOrders: 2, enoughData: false } as Scorecard
    expect(renderToString(<ScorecardView card={card} locale="en" />)).toContain('Not enough data')
  })

  it('posts only when every moved or skipped line is answered', () => {
    const moved = count([line({ flags: ['MOVED_SINCE_COUNT'] })])
    expect(postDecisions(moved, {})).toBeNull()
    expect(postDecisions(moved, { l1: { timing: 'before_count' } })).toHaveLength(1)
    expect(postDecisions(count([line({})]), { l1: { apply: false } })).toBeNull()
    expect(needsDecision(line({ id: null, countedQty: null, flags: ['NOT_COUNTED'] }))).toBe(false)
    expect(needsDecision(line({ lotId: null, flags: ['UNKNOWN_LOT'] }))).toBe(false)
  })

  it('shows the value of a difference only to managers', () => {
    const props = { count: count([line({})]), busy: false, locale: 'en' as const, onPost: () => {}, onReject: () => {} }
    expect(renderToString(<CountCard {...props} showCost />)).toContain('Rp ')
    expect(renderToString(<CountCard {...props} showCost={false} />)).not.toContain('Rp ')
  })
})
