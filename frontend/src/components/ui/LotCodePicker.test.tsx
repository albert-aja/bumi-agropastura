import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { LotCodePicker } from './LotCodePicker'
import type { ProductionLot } from '../../types/api'

const sampleLots: ProductionLot[] = [
  {
    id: 'lot-uuid-1111',
    farmId: 'farm-1',
    lotCode: 'LOT-PALM-01',
    lotKind: 'crop_harvest',
    originDomain: 'crop',
    quantity: 1200,
    uomCode: 'kg',
    status: 'active',
    harvestedOn: '2026-12-01',
    sourceBlockCode: 'B1',
    sourceZoneCode: 'Z1',
    sourceGroupCode: null,
    holdReason: null,
    releasedAt: null,
    createdAt: '2026-12-01T00:00:00Z',
  } as unknown as ProductionLot,
]

describe('LotCodePicker', () => {
  it('renders lot code options backed by lot UUID values with accessible search & select labels', () => {
    const html = renderToStaticMarkup(
      <LotCodePicker
        lots={sampleLots}
        value="lot-uuid-1111"
        onChange={() => {}}
        label="Input lot"
        locale="en"
        required
        idPrefix="test-lot"
      />,
    )
    expect(html).toContain('for="test-lot-select"')
    expect(html).toContain('type="search"')
    expect(html).toContain('value="lot-uuid-1111"')
    expect(html).toContain('LOT-PALM-01 · crop_harvest · active')
  })
})
