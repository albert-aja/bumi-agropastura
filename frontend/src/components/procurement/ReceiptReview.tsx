import { useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtDate, fmtNum } from '../../lib/locale'
import type { GoodsReceipt, StockOrder } from '../../types/api'
import { Badge, Button, EmptyState, SlideOverDrawer } from '../ui'
import ReceiptForm from './ReceiptForm'

/** Which notes a reviewer still has to write before this delivery can be confirmed. */
export function confirmProblem(receipt: GoodsReceipt, note: string, noPhotoReason: string, isManager: boolean): string | null {
  if (receipt.flags.includes('ORDER_CANCELLED')) return 'prc.problem.cancelled'
  if (receipt.flags.includes('OVER') && !isManager) return 'prc.problem.manager'
  if ((receipt.flags.includes('OVER') || receipt.flags.includes('EXPIRED')) && !note.trim()) return 'prc.problem.note'
  if (receipt.photoCount === 0 && !noPhotoReason.trim()) return 'prc.problem.photoReason'
  return null
}

function Photo({ farmId, id, locale, onError }: { farmId: string; id: string; locale: Locale; onError: (e: unknown) => void }) {
  return (
    <Button onClick={async () => {
      try {
        const url = URL.createObjectURL(await api.attachmentContent(farmId, id))
        window.open(url, '_blank', 'noopener')
        window.setTimeout(() => URL.revokeObjectURL(url), 60_000)
      } catch (e) { onError(e) }
    }}>{t(locale, 'prc.viewPhoto')}</Button>
  )
}

export function ReceiptCard({ farmId, receipt, canDecide, isManager, onChanged, onError, locale }: {
  farmId: string; receipt: GoodsReceipt; canDecide: boolean; isManager: boolean
  onChanged: () => Promise<void>; onError: (e: unknown) => void; locale: Locale
}) {
  const [note, setNote] = useState('')
  const [noPhotoReason, setReason] = useState('')
  const [busy, setBusy] = useState(false)
  const waiting = receipt.status === 'submitted'
  const problem = confirmProblem(receipt, note, noPhotoReason, isManager)

  const decide = async (decision: 'confirm' | 'reject') => {
    setBusy(true)
    try {
      await api.prcDecideReceipt(farmId, receipt.id, decision, decision === 'confirm'
        ? { note: note.trim() || null, noPhotoReason: noPhotoReason.trim() || null }
        : { note: note.trim() })
      await onChanged()
    } catch (e) { onError(e) } finally { setBusy(false) }
  }

  return (
    <article className="card space-y-2 p-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <strong>{receipt.orderCode} · {receipt.supplierName}</strong>
        <Badge tone={receipt.status === 'confirmed' ? 'ok' : 'flag'}>{t(locale, `prc.receiptStatus.${receipt.status}`)}</Badge>
      </div>
      <p className="muted text-sm">
        {fmtDate(receipt.deliveredOn, locale)}{receipt.deliveryNoteNo ? ` · ${receipt.deliveryNoteNo}` : ''}
      </p>
      {receipt.flags.length > 0 && (
        <p className="flex flex-wrap gap-1">{receipt.flags.map((f) => <Badge key={f} tone="warn">{t(locale, `prc.flag.${f}`)}</Badge>)}</p>
      )}
      {receipt.lines.map((l, i) => (
        <dl key={i} className="grid grid-cols-2 gap-x-3 text-sm sm:grid-cols-5">
          <div><dt className="muted text-xs">{t(locale, 'prc.item')}</dt><dd>{l.itemName}{l.lotCode ? ` (${l.lotCode})` : ''}</dd></div>
          <div><dt className="muted text-xs">{t(locale, 'prc.ordered')}</dt><dd>{fmtNum(l.orderedQty, locale)} {l.uomCode}</dd></div>
          <div><dt className="muted text-xs">{t(locale, 'prc.alreadyReceived')}</dt><dd>{fmtNum(l.previouslyAcceptedQty, locale)}</dd></div>
          <div><dt className="muted text-xs">{t(locale, 'prc.accepted')}</dt><dd>{fmtNum(l.acceptedQty, locale)}</dd></div>
          <div><dt className="muted text-xs">{t(locale, 'prc.rejected')}</dt>
            <dd>{fmtNum(l.rejectedQty, locale)}{l.rejectReason ? ` · ${t(locale, `prc.rejectReason.${l.rejectReason}`)}` : ''}</dd></div>
        </dl>
      ))}
      {receipt.notes && <p className="text-sm">{receipt.notes}</p>}
      {receipt.photoIds.map((id) => <Photo key={id} farmId={farmId} id={id} locale={locale} onError={onError} />)}
      {receipt.samePerson && <p className="muted text-sm">{t(locale, 'prc.samePerson')}</p>}
      {receipt.decisionNote && <p className="muted text-sm">{receipt.decisionNote}</p>}
      {receipt.noPhotoReason && <p className="muted text-sm">{t(locale, 'prc.noPhotoReason')}: {receipt.noPhotoReason}</p>}
      {waiting && canDecide && (
        <div className="form-grid">
          <label>{t(locale, 'prc.note')}<input maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} /></label>
          {receipt.photoCount === 0 && (
            <label>{t(locale, 'prc.noPhotoReason')}<input maxLength={500} value={noPhotoReason} onChange={(e) => setReason(e.target.value)} /></label>
          )}
          {problem && <p className="muted text-sm">{t(locale, problem)}</p>}
          <span className="flex flex-wrap gap-2">
            <Button variant="primary" disabled={busy || problem !== null} onClick={() => void decide('confirm')}>{t(locale, 'prc.confirmDelivery')}</Button>
            <Button disabled={busy || !note.trim()} onClick={() => void decide('reject')}>{t(locale, 'prc.rejectDelivery')}</Button>
          </span>
        </div>
      )}
    </article>
  )
}

export default function ReceiptReview({ farmId, receipts, orders, bins, canDecide, isManager, onChanged, onError, locale }: {
  farmId: string; receipts: GoodsReceipt[]; orders: StockOrder[]; bins: { id: string; name: string }[]
  canDecide: boolean; isManager: boolean; onChanged: () => Promise<void>; onError: (e: unknown) => void; locale: Locale
}) {
  const [recording, setRecording] = useState(false)
  const open = orders.filter((o) => o.status === 'confirmed' || o.status === 'partial')
  const waiting = receipts.filter((r) => r.status === 'submitted').length
  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center gap-3">
        <Button variant="primary" disabled={open.length === 0} onClick={() => setRecording(true)}>{t(locale, 'prc.recordDelivery')}</Button>
        <span>{t(locale, 'prc.waiting', { count: waiting })}</span>
      </div>
      {receipts.length === 0 ? <EmptyState>{t(locale, 'prc.noReceipts')}</EmptyState>
        : receipts.map((r) => <ReceiptCard key={r.id} farmId={farmId} receipt={r} canDecide={canDecide} isManager={isManager}
          onChanged={onChanged} onError={onError} locale={locale} />)}
      {recording && (
        <SlideOverDrawer title={t(locale, 'prc.recordDelivery')} closeLabel={t(locale, 'common.close')} onClose={() => setRecording(false)}>
          <ReceiptForm farmId={farmId} orders={open} bins={bins} locale={locale} onError={onError}
            onSaved={async () => { setRecording(false); await onChanged() }} />
        </SlideOverDrawer>
      )}
    </div>
  )
}
