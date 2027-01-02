import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import {
  CommerceView,
  computeOrderLineTotal,
  computeOrderSubtotal,
  formatLotOption,
  isLotHeldForDispatch,
} from './CommercePanel'
import type { CommerceSummary, ExportBatch, Order, ProductionLot } from '../types/api'

const summary: CommerceSummary = {
  counterpartyCount: 4,
  activeContractCount: 2,
  pendingOrderCount: 3,
  weighbridgeTicketCount: 5,
  dispatchCount: 2,
  issuedInvoiceCount: 6,
  unexportedInvoiceCount: 2,
  invoicedTotalIdr: 12500000,
  exportedTotalIdr: 8000000,
  pricesMasked: false,
}

const unpricedOrder: Order = {
  id: 'ord-1',
  farmId: 'f-1',
  orderCode: 'SO-2026-01',
  direction: 'sale',
  counterpartyId: 'cp-1',
  counterpartyName: 'PT Buyer',
  contractId: null,
  quoteId: null,
  orderDate: '2026-12-26',
  expectedDate: null,
  status: 'draft',
  notes: null,
  lines: [{
    id: 'l-1',
    lineNo: 1,
    productCode: 'FFB',
    grade: 'A',
    quantity: 120,
    uomCode: 'kg',
    unitPriceIdr: null,
    lineTotalIdr: null,
  }],
  createdAt: '2026-12-26T00:00:00Z',
}

const batch: ExportBatch = {
  id: 'b-1',
  farmId: 'f-1',
  batchCode: 'EXP-2026-01',
  targetSystem: 'plain_csv',
  fromDate: '2026-12-01',
  toDate: '2026-12-31',
  invoiceCount: 2,
  totalAmountIdr: 8000000,
  exportedAt: '2026-12-26T08:00:00Z',
  items: [],
      laborFrom: null,
      laborTo: null,
      laborWorkerCount: 0,
      laborUnpricedCount: 0,
      laborPricedIdr: null,
      laborTotalIdr: null,
      approvedBy: null,
      approvedAt: null,
      laborItems: [],
}

describe('CommerceView', () => {
  it('renders manager KPIs and explicit non-banking disclaimer in en and id', () => {
    const enHtml = renderToStaticMarkup(
      <CommerceView
        locale="en"
        tab="contacts"
        isManager
        isSupervisor
        summary={summary}
        counterparties={[]}
        contracts={[]}
        quotes={[]}
        orders={[]}
        tickets={[]}
        dispatches={[]}
        invoices={[]}
        exportBatches={[]}
        onTab={() => {}}
      />,
    )
    expect(enHtml).toContain('Selling &amp; Commerce')
    expect(enHtml).toContain('does not process payments, bank transfers')
    expect(enHtml).toContain('Accounting Export')

    const idHtml = renderToStaticMarkup(
      <CommerceView
        locale="id"
        tab="contacts"
        isManager
        isSupervisor
        summary={summary}
        counterparties={[]}
        contracts={[]}
        quotes={[]}
        orders={[]}
        tickets={[]}
        dispatches={[]}
        invoices={[]}
        exportBatches={[]}
        onTab={() => {}}
      />,
    )
    expect(idHtml).toContain('Penjualan &amp; Komersial')
    expect(idHtml).toContain('tidak memproses pembayaran')
    expect(idHtml).toContain('Ekspor Akuntansi')
  })

  it('masks supervisor view and renders missing order prices as Unpriced', () => {
    const html = renderToStaticMarkup(
      <CommerceView
        locale="en"
        tab="orders"
        isManager={false}
        isSupervisor
        summary={{ ...summary, invoicedTotalIdr: null, exportedTotalIdr: null, pricesMasked: true }}
        counterparties={[]}
        contracts={[]}
        quotes={[]}
        orders={[unpricedOrder]}
        tickets={[]}
        dispatches={[]}
        invoices={[]}
        exportBatches={[]}
        onTab={() => {}}
      />,
    )
    expect(html).toContain('Prices hidden for supervisor role.')
    expect(html).toContain('Unpriced')
    expect(html).not.toContain('Accounting Export')
    expect(html).not.toContain('0 IDR')
  })

  it('renders export batches with plain CSV download action', () => {
    const html = renderToStaticMarkup(
      <CommerceView
        locale="en"
        tab="exports"
        isManager
        isSupervisor
        summary={summary}
        counterparties={[]}
        contracts={[]}
        quotes={[]}
        orders={[]}
        tickets={[]}
        dispatches={[]}
        invoices={[]}
        exportBatches={[batch]}
        onTab={() => {}}
      />,
    )
    expect(html).toContain('EXP-2026-01')
    expect(html).toContain('plain_csv')
    expect(html).toContain('Download CSV')
  })

  it('computes multi-line order subtotals while preserving unpriced nulls', () => {
    expect(computeOrderLineTotal({ quantity: '10', unitPriceIdr: '' })).toBeNull()
    expect(computeOrderLineTotal({ quantity: '0', unitPriceIdr: '5000' })).toBeNull()
    expect(computeOrderLineTotal({ quantity: '12.5', unitPriceIdr: '4000' })).toBe(50000)

    expect(computeOrderSubtotal([
      { quantity: '10', unitPriceIdr: '' },
      { quantity: '5', unitPriceIdr: '' },
    ])).toEqual({ total: null, allPriced: false })

    expect(computeOrderSubtotal([
      { quantity: '10', unitPriceIdr: '2000' },
      { quantity: '5', unitPriceIdr: '' },
    ])).toEqual({ total: 20000, allPriced: false })

    expect(computeOrderSubtotal([
      { quantity: '10', unitPriceIdr: '2000' },
      { quantity: '5', unitPriceIdr: '3000' },
    ])).toEqual({ total: 35000, allPriced: true })
  })

  it('flags quarantined, voided, and unreleased held trace lots for dispatch pickers', () => {
    const base: ProductionLot = {
      id: 'lot-1',
      lotCode: 'LOT-001',
      lotKind: 'crop_harvest',
      originDomain: 'crop',
      originEntityId: null,
      productCode: 'FFB',
      quantity: 100,
      uomCode: 'kg',
      rejectedQuantity: 0,
      weightKg: 100,
      grade: 'A',
      status: 'active',
      quarantineReason: null,
      quarantineReleasedAt: null,
      quarantineReleaseReason: null,
      harvestedOn: '2026-12-20',
      sourceBlockId: null,
      sourceBlockCode: null,
      sourceZoneId: null,
      sourceZoneCode: null,
      sourceBatchId: null,
      sourceGroupId: null,
      sourceGroupCode: null,
      correctsLotId: null,
      voidedAt: null,
      createdAt: '2026-12-20T00:00:00Z',
      invHeld: false,
    }

    expect(isLotHeldForDispatch(base)).toBe(false)
    expect(formatLotOption(base, 'en')).toContain('LOT-001')
    expect(formatLotOption(base, 'en')).not.toContain('HELD')

    const quarantined = { ...base, status: 'quarantined', quarantineReason: 'RETRO_PHI_HOLD' }
    expect(isLotHeldForDispatch(quarantined)).toBe(true)
    expect(formatLotOption(quarantined, 'en')).toContain('[HELD]')
    expect(formatLotOption(quarantined, 'id')).toContain('[DITAHAN]')

    const released = {
      ...base,
      status: 'active',
      quarantineReason: 'PHI_HOLD',
      quarantineReleasedAt: '2026-12-25T00:00:00Z',
    }
    expect(isLotHeldForDispatch(released)).toBe(false)
    expect(isLotHeldForDispatch({ ...base, status: 'voided' })).toBe(true)
    const invHeldLot = { ...base, invHeld: true }
    expect(isLotHeldForDispatch(invHeldLot)).toBe(true)
    expect(formatLotOption(invHeldLot, 'en')).toContain('[HELD]')
    expect(formatLotOption(invHeldLot, 'id')).toContain('[DITAHAN]')
  })
})

describe('dispatch age', () => {
  it('shows a lot with a harvest date as whole days at dispatch', () => {
    const dispatch = {
      id: 'd-1', farmId: 'f-1', dispatchCode: 'DSP-1', orderId: 'ord-1', orderCode: 'SO-2026-01', traceLotId: 'lot-9',
      lotCode: 'CARCASS-1', weighbridgeTicketId: null, ticketNo: null, quantity: 10, uomCode: 'kg', weightKg: 10,
      dispatchedOn: '2027-01-01', notes: null, createdAt: '2027-01-01T00:00:00Z',
    }
    const html = renderToStaticMarkup(
      <CommerceView locale="en" tab="orders" isManager={false} isSupervisor summary={summary} counterparties={[]}
        contracts={[]} quotes={[]} orders={[]} tickets={[]} dispatches={[dispatch]} invoices={[]} exportBatches={[]}
        harvestDates={{ 'lot-9': '2026-12-31' }} onTab={() => {}} onToggleCounterparty={() => {}}
        onContractStatus={() => {}} onQuoteStatus={() => {}} onOrderStatus={() => {}} onInvoiceStatus={() => {}}>
        {null}
      </CommerceView>,
    )
    expect(html).toContain('1 day')
    expect(html).not.toContain('hour')
  })
})
