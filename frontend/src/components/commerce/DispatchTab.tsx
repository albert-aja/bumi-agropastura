import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtNum } from '../../lib/locale'
import { uploadAttachment } from '../../lib/uploadAttachment'
import type {
  DeliveryNote, DispatchableLot, DispatchableTrip, HandoverReceipt, LoadingSheet, Order, WeighbridgeTicket,
} from '../../types/api'
import { Badge, Button, Card, EmptyState, SectionHeader, TableCard } from '../ui'
import { msgOf } from './commerceMath'
import DeliveryNotePrint from './DeliveryNotePrint'
import type { CommerceForms } from './formContext'
import HandoverForm, { type HandoverSubmission } from './HandoverForm'
import LoadingSheetForm, { type LoadingSheetBody } from './LoadingSheetForm'
import MissingProof from './MissingProof'

export interface DispatchActions {
  onEdit?: (sheet: LoadingSheet) => void
  onCheck?: (sheet: LoadingSheet) => void
  onCancel?: (sheet: LoadingSheet) => void
  onPhoto?: (sheet: LoadingSheet, file: File) => void
  onIssue?: (sheet: LoadingSheet) => void
  onPrint?: (note: DeliveryNote) => void
  onCorrect?: (sheet: LoadingSheet, note: DeliveryNote) => void
  onHandover?: (note: DeliveryNote) => void
  onRetry?: (receiptId: string) => void
  onProofFile?: (receiptId: string, clientId: string, file: File) => void
  onNoPhoto?: (receiptId: string, reason: string) => void
}

/** One list of loading sheets; each row offers the next step of the chain. */
export function DispatchView({
  locale, sheets, notes, receipts, busy, retryable, actions = {},
}: {
  locale: Locale
  sheets: LoadingSheet[]
  notes: DeliveryNote[]
  receipts: HandoverReceipt[]
  busy: boolean
  /** Receipts whose files this page still holds. */
  retryable: string[]
  actions?: DispatchActions
}) {
  if (sheets.length === 0) return <EmptyState>{t(locale, 'com.empty')}</EmptyState>
  return (
    <TableCard>
      <thead>
        <tr>
          <th>{t(locale, 'dsp.sheet')}</th>
          <th>{t(locale, 'dsp.order')}</th>
          <th>{t(locale, 'dsp.load')}</th>
          <th>{t(locale, 'com.status')}</th>
          <th>{t(locale, 'dsp.handover')}</th>
          <th>{t(locale, 'com.actions')}</th>
        </tr>
      </thead>
      <tbody>
        {sheets.map((s) => {
          const note = notes.find((n) => n.id === s.deliveryNoteId)
          const receipt = receipts.find((r) => r.id === s.receiptId)
          return (
            <tr key={s.id}>
              <td><strong>{s.sheetNo}</strong>{note ? <div>{note.noteNo}</div> : null}</td>
              <td>{s.orderCode}<div>{s.buyerName}</div></td>
              <td>{s.lines.map((l) => <div key={l.id}>{l.lotCode ?? l.groupCode} · {fmtNum(l.quantity, locale, 2)} {l.uomCode}</div>)}</td>
              <td><Badge tone={s.status === 'issued' ? 'ok' : s.status === 'cancelled' ? 'neutral' : 'warn'}>{t(locale, `dsp.status.${s.status}`)}</Badge></td>
              <td>
                {receipt ? (
                  <>
                    <div>{receipt.receiptNo}</div>
                    <Badge tone={receipt.proofStatus === 'complete' ? 'ok' : 'warn'}>{t(locale, `dsp.proof.${receipt.proofStatus}`)}</Badge>
                  </>
                ) : '—'}
              </td>
              <td>
                {s.status === 'draft' && (
                  <>
                    <Button disabled={busy} onClick={() => actions.onCheck?.(s)}>{t(locale, 'dsp.check')}</Button>
                    <Button variant="secondary" onClick={() => actions.onEdit?.(s)}>{t(locale, 'dsp.edit')}</Button>
                  </>
                )}
                {s.status === 'checked' && <Button disabled={busy} onClick={() => actions.onIssue?.(s)}>{t(locale, 'dsp.issue')}</Button>}
                {(s.status === 'draft' || s.status === 'checked') && (
                  <Button variant="secondary" disabled={busy} onClick={() => actions.onCancel?.(s)}>{t(locale, 'com.cancel')}</Button>
                )}
                {note && <Button variant="secondary" onClick={() => actions.onPrint?.(note)}>{t(locale, 'dsp.print')}</Button>}
                {note && !receipt && (
                  <>
                    <Button onClick={() => actions.onHandover?.(note)}>{t(locale, 'dsp.recordHandover')}</Button>
                    <Button variant="secondary" onClick={() => actions.onCorrect?.(s, note)}>{t(locale, 'dsp.correct')}</Button>
                  </>
                )}
                {receipt?.proofStatus === 'waiting_upload' && (retryable.includes(receipt.id)
                  ? <Button disabled={busy} onClick={() => actions.onRetry?.(receipt.id)}>{t(locale, 'dsp.retry')}</Button>
                  : (
                    <>
                      <div>{t(locale, 'dsp.waitingElsewhere')}</div>
                      <MissingProof locale={locale} busy={busy} receipt={receipt}
                        onFile={(clientId, file) => actions.onProofFile?.(receipt.id, clientId, file)}
                        onNoPhoto={(reason) => actions.onNoPhoto?.(receipt.id, reason)} />
                    </>
                  ))}
                {s.status !== 'cancelled' && (
                  <label>
                    {t(locale, 'dsp.addPhoto')} ({s.photos.length})
                    <input type="file" accept="image/jpeg,image/png" onChange={(e) => {
                      const file = e.target.files?.[0]
                      if (file) actions.onPhoto?.(s, file)
                      e.target.value = ''
                    }} />
                  </label>
                )}
              </td>
            </tr>
          )
        })}
      </tbody>
    </TableCard>
  )
}

/** Truck and weighbridge details, for issuing a note or correcting one. */
function NoteForm({
  locale, busy, sheet, note, tickets, onSubmit,
}: {
  locale: Locale
  busy: boolean
  sheet: LoadingSheet
  note?: DeliveryNote
  tickets: WeighbridgeTicket[]
  onSubmit: (body: Record<string, string | null>) => void
}) {
  const [plate, setPlate] = useState(note?.vehiclePlate ?? sheet.vehiclePlate ?? '')
  const [driver, setDriver] = useState(note?.driverName ?? sheet.driverName ?? '')
  const [seal, setSeal] = useState(note?.sealNumber ?? sheet.sealNumber ?? '')
  const [ticket, setTicket] = useState(note?.weighbridgeTicketId ?? '')
  const submit = (e: FormEvent) => {
    e.preventDefault()
    onSubmit({ vehiclePlate: plate, driverName: driver, sealNumber: seal || null, weighbridgeTicketId: ticket || null })
  }
  return (
    <Card className="mb-4">
      <form className="form-row" onSubmit={submit}>
        <strong>{t(locale, note ? 'dsp.correct' : 'dsp.issue')} — {note?.noteNo ?? sheet.sheetNo}</strong>
        <input placeholder={t(locale, 'dsp.plate')} value={plate} onChange={(e) => setPlate(e.target.value)} required />
        <input placeholder={t(locale, 'dsp.driver')} value={driver} onChange={(e) => setDriver(e.target.value)} required />
        <input placeholder={t(locale, 'dsp.seal')} value={seal} onChange={(e) => setSeal(e.target.value)} />
        <select aria-label={t(locale, 'com.ticket')} value={ticket} onChange={(e) => setTicket(e.target.value)}>
          <option value="">{t(locale, 'dsp.noTicket')}</option>
          {tickets.filter((x) => !x.voided && (x.orderId === null || x.orderId === sheet.orderId))
            .map((x) => <option key={x.id} value={x.id}>{x.ticketNo} · {x.vehiclePlate}</option>)}
        </select>
        <Button type="submit" disabled={busy}>{t(locale, note ? 'dsp.correct' : 'dsp.issue')}</Button>
      </form>
    </Card>
  )
}

type Open =
  | { kind: 'edit' | 'issue'; sheet: LoadingSheet }
  | { kind: 'correct'; sheet: LoadingSheet; note: DeliveryNote }
  | { kind: 'handover' | 'print'; note: DeliveryNote }
  | null

export default function DispatchTab({
  active, forms, orders, tickets,
}: {
  active: boolean
  forms: CommerceForms
  orders: Order[]
  tickets: WeighbridgeTicket[]
}) {
  const { farm, locale, busy, setBusy, keyFor, clearKey, setError, load } = forms
  const [sheets, setSheets] = useState<LoadingSheet[]>([])
  const [notes, setNotes] = useState<DeliveryNote[]>([])
  const [receipts, setReceipts] = useState<HandoverReceipt[]>([])
  const [lots, setLots] = useState<DispatchableLot[]>([])
  const [trips, setTrips] = useState<DispatchableTrip[]>([])
  const [open, setOpen] = useState<Open>(null)
  const [pending, setPending] = useState<Record<string, HandoverSubmission['files']>>({})
  const [formRound, setFormRound] = useState(0)

  const reload = useCallback(async () => {
    try {
      const [s, n, r, l, tr] = await Promise.all([
        api.loadingSheets(farm.id), api.deliveryNotes(farm.id), api.handoverReceipts(farm.id),
        api.dispatchableLots(farm.id), api.dispatchableTrips(farm.id),
      ])
      setSheets(s); setNotes(n); setReceipts(r); setLots(l); setTrips(tr)
    } catch (e) { setError(msgOf(e)) }
  }, [farm.id, setError])

  useEffect(() => {
    if (active) void reload()
  }, [active, reload])

  const run = async (work: () => Promise<unknown>) => {
    setBusy(true)
    try {
      await work()
      setError('')
      await Promise.all([reload(), load()])
    } catch (e) {
      setError(msgOf(e))
      await reload()
    } finally { setBusy(false) }
  }

  const saveSheet = (body: LoadingSheetBody) => void run(async () => {
    if (open?.kind === 'edit') await api.updateLoadingSheet(farm.id, body.id, body)
    else await api.createLoadingSheet(farm.id, body, keyFor('sheet', body))
    clearKey('sheet')
    setOpen(null)
    setFormRound((n) => n + 1)
  })

  const uploadFiles = async (receiptId: string, files: HandoverSubmission['files']) => {
    for (const { clientId, file } of files) {
      await uploadAttachment(farm.id, 'handover_receipt', receiptId, file, clientId)
    }
    setPending((old) => {
      const next = { ...old }
      delete next[receiptId]
      return next
    })
  }

  const saveHandover = (s: HandoverSubmission) => void run(async () => {
    await api.createHandoverReceipt(farm.id, s.body, s.receiptId)
    // The receipt is saved: keep the files until they are up, so a failed upload can be retried.
    setPending((old) => ({ ...old, [s.receiptId]: s.files }))
    setOpen(null)
    await uploadFiles(s.receiptId, s.files)
  })

  const saveNote = (body: Record<string, string | null>) => void run(async () => {
    if (open?.kind === 'issue') await api.issueDeliveryNote(farm.id, open.sheet.id, body, keyFor(`note:${open.sheet.id}`, body))
    else if (open?.kind === 'correct') await api.correctDeliveryNote(farm.id, open.note.id, body, keyFor(`note:${open.note.id}`, body))
    setOpen(null)
  })

  if (!active) return null

  return (
    <div className="stack">
      <LoadingSheetForm
        key={open?.kind === 'edit' ? open.sheet.id : `new-${formRound}`}
        locale={locale} busy={busy} orders={orders} trips={trips} lots={lots}
        initial={open?.kind === 'edit' ? open.sheet : undefined} onSubmit={saveSheet}
      />
      {(open?.kind === 'issue' || open?.kind === 'correct') && (
        <NoteForm key={open.sheet.id} locale={locale} busy={busy} sheet={open.sheet} tickets={tickets}
          note={open.kind === 'correct' ? open.note : undefined} onSubmit={saveNote} />
      )}
      {open?.kind === 'handover' && (
        <HandoverForm key={open.note.id} locale={locale} busy={busy} note={open.note} onSubmit={saveHandover} />
      )}
      {open?.kind === 'print' && <DeliveryNotePrint key={open.note.id} note={open.note} farmName={farm.name} timeZone={farm.timezone} />}
      <SectionHeader title={t(locale, 'dsp.title')} />
      <DispatchView
        locale={locale} sheets={sheets} notes={notes} receipts={receipts} busy={busy} retryable={Object.keys(pending)}
        actions={{
          onEdit: (sheet) => setOpen({ kind: 'edit', sheet }),
          onCheck: (sheet) => void run(() => api.checkLoadingSheet(farm.id, sheet.id)),
          onCancel: (sheet) => void run(() => api.cancelLoadingSheet(farm.id, sheet.id)),
          onPhoto: (sheet, file) => void run(() => uploadAttachment(farm.id, 'loading_sheet', sheet.id, file)),
          onIssue: (sheet) => setOpen({ kind: 'issue', sheet }),
          onPrint: (note) => setOpen({ kind: 'print', note }),
          onCorrect: (sheet, note) => setOpen({ kind: 'correct', sheet, note }),
          onHandover: (note) => setOpen({ kind: 'handover', note }),
          onRetry: (receiptId) => void run(() => uploadFiles(receiptId, pending[receiptId])),
          onProofFile: (receiptId, clientId, file) => void run(() => uploadFiles(receiptId, [{ clientId, file }])),
          onNoPhoto: (receiptId, reason) => void run(() => api.waiveHandoverPhoto(farm.id, receiptId, reason, keyFor(`nophoto:${receiptId}`, reason))),
        }}
      />
    </div>
  )
}
