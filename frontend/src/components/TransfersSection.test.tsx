import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { InternalTransfer, TransferSummary } from '../types/api'
import { TransfersView } from './TransfersSection'

const rows: InternalTransfer[] = [
  {
    id: 't1', transferDate: '2026-12-26', originDomain: 'crop', originEntityId: 'b1',
    destDomain: 'livestock', destEntityId: 'h1', transferKind: 'residue_to_feed',
    itemLabel: 'Maize stover', quantity: 100, uomCode: 'kg', unitCost: 1500, totalCost: 150000,
    currency: 'IDR', traceLotId: 'l2', traceLotCode: 'XFER-20261226-AAA11111',
    sourceTraceLotId: 'l1', sourceTraceLotCode: 'HARV-20261220-BBB22222',
    manureLotId: null, stockAction: 'receive', invItemId: 'i1', invBinId: 'bin1', invLedgerId: 'led1',
    notes: null, createdAt: '2026-12-26T08:00:00Z',
  },
  {
    id: 't2', transferDate: '2026-12-26', originDomain: 'livestock', originEntityId: 'p1',
    destDomain: 'crop', destEntityId: 'b1', transferKind: 'manure_to_soil',
    itemLabel: 'Raw pen manure', quantity: 80, uomCode: 'kg', unitCost: null, totalCost: null,
    currency: 'IDR', traceLotId: 'l3', traceLotCode: 'XFER-20261226-CCC33333',
    sourceTraceLotId: null, sourceTraceLotCode: null,
    manureLotId: 'm1', stockAction: null, invItemId: null, invBinId: null, invLedgerId: null,
    notes: null, createdAt: '2026-12-26T09:00:00Z',
  },
]

const summary: TransferSummary = {
  from: '2026-12-01', to: '2026-12-26', currency: 'IDR',
  transferCount: 2, unpricedCount: 1, incomplete: true,
  knownTotalCostIdr: 150000, totalCostIdr: null,
  byKind: [
    { transferKind: 'residue_to_feed', transferCount: 1, knownTotalCostIdr: 150000, unpricedCount: 0, totalCostIdr: 150000, incomplete: false },
    { transferKind: 'manure_to_soil', transferCount: 1, knownTotalCostIdr: 0, unpricedCount: 1, totalCostIdr: null, incomplete: true },
  ],
}

describe('TransfersView', () => {
  it('renders lot lineage, localized labels, and incomplete badges in EN and ID', () => {
    for (const locale of ['en', 'id'] as const) {
      const html = renderToStaticMarkup(<TransfersView locale={locale} rows={rows} summary={summary} canViewCost />)
      expect(html).toContain('XFER-20261226-AAA11111')
      expect(html).toContain('HARV-20261220-BBB22222')
      expect(html).toContain(locale === 'id' ? 'Belum lengkap' : 'Incomplete')
      expect(html).not.toMatch(/xfer\.(help|empty|incomplete|kind\.|domain\.)/)
    }
  })
})
