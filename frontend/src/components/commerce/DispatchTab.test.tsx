import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { CommerceView } from '../CommercePanel'
import { ExportsTables } from './ExportsTab'
import { laborToCsvRows } from './commerceMath'
import DeliveryNotePrint from './DeliveryNotePrint'
import { DispatchView } from './DispatchTab'
import { handoverBody, photoTooLarge, type HandoverDraft } from './HandoverForm'
import { isSignature } from './SignaturePad'
import LoadingSheetForm from './LoadingSheetForm'
import type { Locale } from '../../i18n'
import type { DeliveryNote, ExportBatch, HandoverReceipt, LoadingSheet, Order } from '../../types/api'

const order = (id: string, status: string, direction = 'sale'): Order => ({
  id, farmId: 'f', orderCode: `SO-${id}`, direction, counterpartyId: 'c', counterpartyName: 'PT Buyer',
  contractId: null, quoteId: null, orderDate: '2027-01-02', expectedDate: null, status, notes: null, createdAt: '',
  lines: [{ id: `l-${id}`, lineNo: 1, productCode: 'FFB', grade: null, quantity: 10, uomCode: 'kg', unitPriceIdr: null, lineTotalIdr: null }],
})

const sheet: LoadingSheet = {
  id: 's1', farmId: 'f', sheetNo: 'LS-1', orderId: 'o', orderCode: 'SO-1', buyerName: 'PT Buyer', tripId: null,
  tripCode: null, vehiclePlate: 'BM 1', driverName: 'Budi', sealNumber: null, status: 'issued', checkedBy: 'u',
  checkedAt: '2027-01-02T01:00:00Z', notes: null, deliveryNoteId: 'n1', receiptId: 'r1', photos: [], createdAt: '',
  lines: [{ id: 'sl1', lineNo: 1, traceLotId: 't1', lotCode: 'L-1', groupId: null, groupCode: null, grade: null,
    quantity: 100, uomCode: 'kg', packageCount: null, headCount: null, weightKg: null, originLabel: 'B-01' }],
}

const note: DeliveryNote = {
  id: 'n1', farmId: 'f', noteNo: 'DN-1', sheetId: 's1', sheetNo: 'LS-1', orderId: 'o', orderCode: 'SO-1',
  buyerName: 'PT Buyer', buyerAddress: 'Jalan Pabrik', dispatchedAt: '2027-01-02T02:00:00Z', vehiclePlate: 'BM 1',
  driverName: 'Budi', sealNumber: null, weighbridgeTicketId: null, ticketNo: null, grossKg: null, tareKg: null,
  netKg: null, correctsId: null, notes: null, handedOver: true, lines: sheet.lines, photos: [], createdAt: '',
}

const receipt = { id: 'r1', sheetId: 's1', receiptNo: 'HR-1', proofStatus: 'waiting_upload', lines: [] } as unknown as HandoverReceipt

const batch: ExportBatch = {
  id: 'b1', farmId: 'f', batchCode: 'PAY-1', targetSystem: 'plain_csv', fromDate: null, toDate: null,
  invoiceCount: 0, totalAmountIdr: null, exportedAt: '2027-01-02T00:00:00Z', items: [], laborFrom: '2027-01-01',
  laborTo: '2027-01-02', laborWorkerCount: 1, laborUnpricedCount: 1, laborPricedIdr: null, laborTotalIdr: null,
  approvedBy: 'u', approvedAt: '2027-01-02T00:00:00Z',
  laborItems: [{ id: 'i1', batchId: 'b1', workerId: 'w', workerCode: 'W1', workerName: 'Sari', workerKind: 'employee',
    contractorCompany: null, crewCode: null, sourceType: 'crew_piece_entries', entryCount: 1, daysPresent: null,
    halfDays: null, totalHours: null, amountIdr: null, missingReasons: ['MISSING_PIECE_RATE:harvest:kg'] }],
}

describe.each<[Locale, Record<string, string>]>([
  ['en', { dispatch: 'Dispatch', invoices: 'Invoices', exports: 'Accounting Export', price: 'Unit price', retry: 'Retry upload', reason: 'No piece rate for harvest (kg)' }],
  ['id', { dispatch: 'Pengiriman', invoices: 'Faktur', exports: 'Ekspor', price: 'Harga satuan', retry: 'Unggah ulang', reason: 'Belum ada tarif borongan harvest (kg)' }],
])('dispatch documents (%s)', (locale, text) => {
  const view = (tab: 'dispatch' | 'orders', isSupervisor: boolean) => renderToStaticMarkup(
    <CommerceView locale={locale} tab={tab} isManager={false} isSupervisor={isSupervisor} summary={null}
      counterparties={[]} contracts={[]} quotes={[]} orders={[order('1', 'confirmed')]} tickets={[]} dispatches={[]}
      invoices={[]} exportBatches={[]} onTab={() => {}} />,
  )

  it('gives an operator Dispatch and read-only orders without prices or money tabs', () => {
    const html = view('orders', false)
    expect(html).toContain(text.dispatch)
    expect(html).toContain('SO-1')
    expect(html).not.toContain(text.price)
    expect(html).not.toContain(text.invoices)
    expect(html).not.toContain(text.exports)
    expect(view('orders', true)).toContain(text.price)
  })

  it('offers only open sales orders, and disables held lots with their reason', () => {
    const html = renderToStaticMarkup(
      <LoadingSheetForm locale={locale} busy={false} onSubmit={() => {}} trips={[]}
        orders={[order('1', 'confirmed'), order('2', 'partial'), order('3', 'draft'), order('4', 'fulfilled'), order('5', 'confirmed', 'purchase')]}
        lots={[{ id: 't9', lotCode: 'L-HELD', quantity: 5, uomCode: 'kg', grade: null, weightKg: null, originLabel: null, heldReason: 'PHI_HOLD' }]} />,
    )
    expect(html).toContain('SO-1')
    expect(html).toContain('SO-2')
    expect(html).not.toContain('SO-3')
    expect(html).not.toContain('SO-4')
    expect(html).not.toContain('SO-5')
    expect(html).toMatch(/<input[^>]*disabled=""[^>]*>/)
    expect(html).toContain('PHI_HOLD')
  })

  it('shows no money and a retry button while a receipt waits for its files', () => {
    const html = renderToStaticMarkup(
      <DispatchView locale={locale} sheets={[sheet]} notes={[note]} receipts={[receipt]} busy={false} retryable={['r1']} />,
    )
    expect(html).not.toContain('IDR')
    expect(html).toContain(text.retry)
  })

  it('prints unknown weights as a dash', () => {
    const html = renderToStaticMarkup(<DeliveryNotePrint note={note} farmName="Kebun" initialLang={locale} timeZone="Asia/Jakarta" />)
    expect(html.match(/<td data-weight="[a-z]+">—<\/td>/g)).toHaveLength(3)
  })

  it('shows an unpriced labor line as a dash with its reason', () => {
    const html = renderToStaticMarkup(<ExportsTables locale={locale} exportBatches={[batch]} />)
    expect(html).toContain('—')
    expect(html).toContain(text.reason)
    expect(html).not.toContain('0 IDR')
  })
})

describe('handover draft', () => {
  const draft: HandoverDraft = {
    receiverName: 'Rudi', receivedWeightKg: '', signed: true, hasPhoto: true, noPhotoReason: '',
    lines: [{ sheetLineId: 'sl1', accepted: '90', rejected: '', reason: '' }],
  }
  it('needs a signature and a photo or a reason', () => {
    expect(handoverBody(draft)).toMatchObject({ receivedWeightKg: null, noPhotoReason: null,
      lines: [{ sheetLineId: 'sl1', acceptedQty: 90, rejectedQty: null, rejectReason: null }] })
    expect(handoverBody({ ...draft, signed: false })).toBeNull()
    expect(handoverBody({ ...draft, hasPhoto: false })).toBeNull()
    expect(handoverBody({ ...draft, hasPhoto: false, noPhotoReason: 'broken' })?.noPhotoReason).toBe('broken')
    expect(handoverBody({ ...draft, lines: [{ ...draft.lines[0], accepted: '' }] })).toBeNull()
    expect(handoverBody({ ...draft, lines: [{ ...draft.lines[0], rejected: '2' }] })).toBeNull()
  })
})

describe('labor CSV', () => {
  it('leaves unknown money empty', () => {
    expect(laborToCsvRows(batch)[0]).toMatchObject({ worker_code: 'W1', amount_idr: null })
  })
})

describe('handover proof', () => {
  it('does not take a tap for a signature', () => {
    expect(isSignature(0)).toBe(false)
    expect(isSignature(3)).toBe(false)
    expect(isSignature(120)).toBe(true)
  })

  it('refuses a photo the upload would refuse, before the receipt is saved', () => {
    expect(photoTooLarge({ size: 10 * 1024 * 1024 + 1 })).toBe(true)
    expect(photoTooLarge({ size: 0 })).toBe(true)
    expect(photoTooLarge({ size: 500_000 })).toBe(false)
    expect(photoTooLarge(null)).toBe(false)
  })
})

describe('a receipt still waiting for its proof', () => {
  const waiting = {
    id: 'r', receiptNo: 'HR-1', proofStatus: 'waiting_upload', signature: null, photo: null, noPhotoReason: null,
    signatureClientId: 'sig', photoClientId: 'pic', lines: [],
  } as unknown as HandoverReceipt
  const view = (receipt: HandoverReceipt) => renderToStaticMarkup(
    <DispatchView locale="en" sheets={[{ ...sheet, status: 'issued', receiptId: 'r' }]} notes={[]}
      receipts={[receipt]} busy={false} retryable={[]} />,
  )

  it('offers to add the missing signature, photo or reason', () => {
    const html = view(waiting)
    expect(html).toContain('data-missing="signature"')
    expect(html).toContain('data-missing="photo"')
    expect(html).toContain('data-missing="reason"')
  })

  it('asks only for what has not arrived', () => {
    const html = view({ ...waiting, signature: { id: 'a' } } as unknown as HandoverReceipt)
    expect(html).not.toContain('data-missing="signature"')
    expect(html).toContain('data-missing="photo"')
  })
})

describe('printed delivery date', () => {
  it('is the day on the farm, not the UTC day', () => {
    const note = {
      noteNo: 'DN-1', orderCode: 'SO-1', buyerName: 'B', dispatchedAt: '2027-01-01T22:00:00Z', lines: [],
      grossKg: null, tareKg: null, netKg: null,
    } as unknown as DeliveryNote
    const html = renderToStaticMarkup(<DeliveryNotePrint note={note} farmName="F" timeZone="Asia/Jakarta" initialLang="en" />)
    expect(html).toMatch(/2 Jan|Jan 2,|02\/01|2027-01-02/)
    expect(html).not.toMatch(/1 Jan|Jan 1,|01\/01|2027-01-01/)
  })
})
