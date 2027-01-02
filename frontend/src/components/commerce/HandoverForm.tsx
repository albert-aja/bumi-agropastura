import { useState, type FormEvent } from 'react'
import { t, type Locale } from '../../i18n'
import { MAX_BYTES } from '../../lib/uploadAttachment'
import { fmtNum } from '../../lib/locale'
import type { DeliveryNote } from '../../types/api'
import { Button, Card } from '../ui'
import SignaturePad from './SignaturePad'

export const REJECT_REASONS = ['damaged', 'expired', 'wrong_item', 'poor_quality', 'other'] as const

export interface HandoverDraft {
  receiverName: string
  receivedWeightKg: string
  signed: boolean
  hasPhoto: boolean
  noPhotoReason: string
  lines: { sheetLineId: string; accepted: string; rejected: string; reason: string }[]
}

/** The request fields, or `null` while the receipt lacks something. A blank rejected count stays unknown. */
export function handoverBody(d: HandoverDraft) {
  const complete = d.receiverName.trim() !== '' && d.signed && (d.hasPhoto || d.noPhotoReason.trim() !== '')
    && d.lines.every((l) => l.accepted.trim() !== '' && Number(l.accepted) >= 0
      && (!(Number(l.rejected) > 0) || l.reason !== ''))
  if (!complete) return null
  return {
    receiverName: d.receiverName.trim(),
    receivedWeightKg: d.receivedWeightKg.trim() === '' ? null : Number(d.receivedWeightKg),
    noPhotoReason: d.hasPhoto ? null : d.noPhotoReason.trim(),
    lines: d.lines.map((l) => ({
      sheetLineId: l.sheetLineId,
      acceptedQty: Number(l.accepted),
      rejectedQty: l.rejected.trim() === '' ? null : Number(l.rejected),
      rejectReason: Number(l.rejected) > 0 ? l.reason : null,
    })),
  }
}

/** The upload would refuse this file, after the receipt could no longer be changed. */
export const photoTooLarge = (photo: { size: number } | null) =>
  photo !== null && (photo.size <= 0 || photo.size > MAX_BYTES)

export interface HandoverSubmission {
  receiptId: string
  body: Record<string, unknown>
  /** Files to upload, each under the id the receipt promised, so a retry sends the same one. */
  files: { clientId: string; file: File }[]
}

export default function HandoverForm({
  locale, busy, note, onSubmit,
}: {
  locale: Locale
  busy: boolean
  note: DeliveryNote
  onSubmit: (submission: HandoverSubmission) => void
}) {
  const [ids] = useState(() => ({ receipt: crypto.randomUUID(), signature: crypto.randomUUID(), photo: crypto.randomUUID() }))
  const [signature, setSignature] = useState<File | null>(null)
  const [photo, setPhoto] = useState<File | null>(null)
  const [receivedAt] = useState(() => new Date().toISOString())
  const [draft, setDraft] = useState<Omit<HandoverDraft, 'signed' | 'hasPhoto'>>({
    receiverName: '', receivedWeightKg: '', noPhotoReason: '',
    lines: note.lines.map((l) => ({ sheetLineId: l.id, accepted: '', rejected: '', reason: '' })),
  })
  const body = handoverBody({ ...draft, signed: signature !== null, hasPhoto: photo !== null })

  const setLine = (index: number, field: 'accepted' | 'rejected' | 'reason', value: string) =>
    setDraft((d) => ({ ...d, lines: d.lines.map((l, i) => (i === index ? { ...l, [field]: value } : l)) }))

  const submit = (e: FormEvent) => {
    e.preventDefault()
    if (!body || !signature || photoTooLarge(photo)) return
    onSubmit({
      receiptId: ids.receipt,
      body: {
        ...body, id: ids.receipt, deliveryNoteId: note.id, receivedAt, signatureClientId: ids.signature,
        photoClientId: photo ? ids.photo : null,
      },
      files: [{ clientId: ids.signature, file: signature }, ...(photo ? [{ clientId: ids.photo, file: photo }] : [])],
    })
  }

  return (
    <Card className="mb-4">
      <form className="stack" onSubmit={submit}>
        <h3>{t(locale, 'dsp.recordHandover')} — {note.noteNo}</h3>
        {note.lines.map((l, i) => (
          <div key={l.id} className="form-row">
            <span>{l.lotCode ?? l.groupCode} · {t(locale, 'dsp.sent')}: {fmtNum(l.quantity, locale, 2)} {l.uomCode}</span>
            <input type="number" min="0" step="any" required placeholder={t(locale, 'dsp.accepted')} value={draft.lines[i].accepted} onChange={(e) => setLine(i, 'accepted', e.target.value)} />
            <input type="number" min="0" step="any" placeholder={t(locale, 'dsp.rejected')} value={draft.lines[i].rejected} onChange={(e) => setLine(i, 'rejected', e.target.value)} />
            {Number(draft.lines[i].rejected) > 0 && (
              <select aria-label={t(locale, 'dsp.rejectReason')} value={draft.lines[i].reason} onChange={(e) => setLine(i, 'reason', e.target.value)} required>
                <option value="">{t(locale, 'dsp.rejectReason')}</option>
                {REJECT_REASONS.map((r) => <option key={r} value={r}>{t(locale, `dsp.reject.${r}`)}</option>)}
              </select>
            )}
          </div>
        ))}
        <div className="form-row">
          <input placeholder={t(locale, 'dsp.receiver')} value={draft.receiverName} onChange={(e) => setDraft((d) => ({ ...d, receiverName: e.target.value }))} required />
          <input type="number" min="0" step="any" placeholder={t(locale, 'dsp.receivedWeight')} value={draft.receivedWeightKg} onChange={(e) => setDraft((d) => ({ ...d, receivedWeightKg: e.target.value }))} />
        </div>
        <p>{t(locale, 'dsp.signature')}</p>
        <SignaturePad locale={locale} onChange={setSignature} />
        <label>
          {t(locale, 'dsp.deliveryPhoto')}
          <input type="file" accept="image/jpeg,image/png" capture="environment" onChange={(e) => setPhoto(e.target.files?.[0] ?? null)} />
        </label>
        {photoTooLarge(photo) && <p role="alert">{t(locale, 'photo.sizeInvalid')}</p>}
        {!photo && (
          <input placeholder={t(locale, 'dsp.noPhotoReason')} value={draft.noPhotoReason} onChange={(e) => setDraft((d) => ({ ...d, noPhotoReason: e.target.value }))} />
        )}
        <Button type="submit" disabled={busy || !body || photoTooLarge(photo)}>{t(locale, 'dsp.saveHandover')}</Button>
      </form>
    </Card>
  )
}
