import { describe, expect, it, vi } from 'vitest'
import { renderToString } from 'react-dom/server'
import { FERT, reserveBody, reserveReady } from '../lib/fertilizer'
import { buildLines } from '../lib/forms'

vi.mock('../api/client', () => ({ api: {} }))
const { default: ApiForm } = await import('./ApiForm')
const { default: FertilizerPanel } = await import('./FertilizerPanel')

describe('fertilizer forms', () => {
  it('needs at least one complete ingredient line for a batch', () => {
    const lines = FERT.batch.lines!
    const row = { sourceKind: 'internal_manure', itemLabel: 'Manure', quantity: '10' }
    expect(buildLines(lines, [])).toBeNull()
    expect(buildLines(lines, [row, {}])).toBeNull()
    expect(buildLines(lines, [row])).toEqual([{ ...row, quantity: 10 }])
  })
  it('holds bulk or packs, never both', () => {
    const sale = { type: 'b2b', batchId: 'b', customerRef: 'C-1' }
    expect(reserveReady({ ...sale, quantity: 5 })).toBe(true)
    expect(reserveReady({ ...sale, skuId: 's', packs: 2 })).toBe(true)
    expect(reserveReady({ ...sale, quantity: 5, skuId: 's', packs: 2 })).toBe(false)
    expect(reserveReady({ ...sale, skuId: 's' })).toBe(false)
  })
  it('wants a block for a farm hold and drops the customer', () => {
    const hold = { type: 'internal_block', batchId: 'b', quantity: 5 }
    expect(reserveReady(hold)).toBe(false)
    expect(reserveReady({ ...hold, blockId: 'k' })).toBe(true)
    expect(reserveBody({ ...hold, blockId: 'k', customerRef: 'x' })).not.toHaveProperty('customerRef')
  })
  it('renders every action form with translated labels', () => {
    for (const locale of ['en', 'id'] as const) {
      for (const [name, spec] of Object.entries(FERT)) {
        const h = renderToString(
          <ApiForm prefix="fert.field" fields={spec.fields} lines={spec.lines} locale={locale} onSubmit={async () => {}} />)
        expect(h, name).not.toMatch(/fert\.field\.|opt\./)
      }
      const farm = { id: 'f', name: 'Farm', role: 'manager' as const, organizationId: 'o', code: 'F', timezone: 'UTC',
        latitude: null, longitude: null, elevationM: null, utmSrid: null, provinceCode: null }
      expect(renderToString(<FertilizerPanel farms={[farm]} locale={locale} />)).not.toMatch(/fert\./)
    }
  })
})
