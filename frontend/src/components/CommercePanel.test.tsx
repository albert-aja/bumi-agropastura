import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { CommerceView } from './CommercePanel'
import type { CommerceSummary, ExportBatch, Order } from '../types/api'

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
})
