import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { filterBinStock, movementCsvRows } from '../lib/inventory'
import type { InvBinStock, InvItem, InvMovement } from '../types/api'
import { MovementTable } from './InventoryMovements'

const items: InvItem[] = [
  { id: 'i1', code: 'UREA', name: 'Urea 46%', category: 'fertilizer', uomCode: 'kg', reorderThreshold: null },
  { id: 'i2', code: 'FEED1', name: 'Cattle Pellets', category: 'feed', uomCode: 'kg', reorderThreshold: null },
]

const binStock: InvBinStock[] = [
  { itemId: 'i1', itemCode: 'UREA', itemName: 'Urea 46%', binId: 'b1', binCode: 'A1', warehouseName: 'Main', onHand: 10, uomCode: 'kg' },
  { itemId: 'i2', itemCode: 'FEED1', itemName: 'Cattle Pellets', binId: 'b2', binCode: 'B1', warehouseName: 'Main', onHand: 20, uomCode: 'kg' },
]

const movements: InvMovement[] = [
  {
    id: 'm1', itemId: 'i1', itemCode: 'UREA', itemName: 'Urea 46%', lotId: 'l1', lotCode: 'L1',
    binId: 'b1', binCode: 'A1', warehouseName: 'Main', movementType: 'issue', quantity: -5,
    uomCode: 'kg', referenceType: 'zone', referenceId: 'z1', reason: null, createdAt: '2026-03-05T00:30:00Z',
    unitCostIdr: null, totalCostIdr: null, currency: 'IDR',
  },
  {
    id: 'm2', itemId: 'i1', itemCode: 'UREA', itemName: 'Urea 46%', lotId: 'l1', lotCode: 'L1',
    binId: 'b1', binCode: 'A1', warehouseName: 'Main', movementType: 'transfer_out', quantity: -2,
    uomCode: 'kg', referenceType: null, referenceId: null, reason: null, createdAt: '2026-03-05T01:00:00Z',
    unitCostIdr: null, totalCostIdr: null, currency: 'IDR',
  },
]

describe('InventoryMovements', () => {
  it('filters bin stock by query and category', () => {
    expect(filterBinStock(binStock, items, 'urea', 'fertilizer').map((r) => r.itemId)).toEqual(['i1'])
    expect(filterBinStock(binStock, items, 'urea', 'feed')).toEqual([])
    expect(filterBinStock(binStock, items, 'pellets', 'feed').map((r) => r.itemId)).toEqual(['i2'])
  })

  it('renders localized movement types and never raw codes', () => {
    const html = renderToStaticMarkup(<MovementTable rows={movements} locale="id" />)
    expect(html).toContain('Pengeluaran')
    expect(html).toContain('Transfer keluar')
    expect(html).not.toContain('transfer_out')
  })

  it('keeps quantity numeric and includes referenceType and referenceId in CSV rows', () => {
    const rows = movementCsvRows(movements, 'en')
    expect(rows[0].quantity).toBe(-5)
    expect(typeof rows[0].quantity).toBe('number')
    expect(rows[0].referenceType).toBe('zone')
    expect(rows[0].referenceId).toBe('z1')
    expect(rows[0].type).toBe('Issue')
  })
})
