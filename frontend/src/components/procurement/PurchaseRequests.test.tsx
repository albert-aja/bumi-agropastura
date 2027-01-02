import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it, vi } from 'vitest'
import type { InvItem, PurchaseRequest } from '../../types/api'
import PurchaseRequests from './PurchaseRequests'

const items: InvItem[] = [
  { id: 'i1', code: 'UREA', name: 'Urea', category: 'fertilizer', uomCode: 'kg' } as InvItem,
]

const requests: PurchaseRequest[] = [
  {
    id: 'r1',
    status: 'draft',
    note: 'Urgent top-up',
    createdBy: 'u1',
    createdAt: '2027-01-01T00:00:00Z',
    decidedBy: null,
    decidedAt: null,
    decisionNote: null,
    samePerson: false,
    lines: [{ id: 'l1', itemId: 'i1', itemName: 'Urea', uomCode: 'kg', quantity: 50, neededBy: null, source: 'manual', orderCode: null }],
  },
  {
    id: 'r2',
    status: 'approved',
    note: null,
    createdBy: 'u1',
    createdAt: '2027-01-01T00:00:00Z',
    decidedBy: 'u2',
    decidedAt: '2027-01-01T01:00:00Z',
    decisionNote: null,
    samePerson: false,
    lines: [{ id: 'l2', itemId: 'i1', itemName: 'Urea', uomCode: 'kg', quantity: 10, neededBy: null, source: 'manual', orderCode: null }],
  },
]

describe('PurchaseRequests', () => {
  it('shows manual request button and edit draft only on draft requests', () => {
    const html = renderToStaticMarkup(
      <PurchaseRequests
        farmId="f1"
        items={items}
        requests={requests}
        suggestions={{ suggestions: [], unlinkedForecastLines: 0 }}
        isManager
        onOrder={vi.fn()}
        onChanged={vi.fn()}
        onError={vi.fn()}
        locale="en"
      />,
    )
    expect(html).toContain('New manual request')
    expect((html.match(/Edit draft/g) ?? []).length).toBe(1)
  })
})
