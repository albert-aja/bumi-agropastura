import { useCallback, useEffect, useMemo, useState } from 'react'
import { api, ApiError } from '../api/client'
import { t, type Locale } from '../i18n'
import { createLatest } from '../lib/loads'
import { fmtDate, fmtNum } from '../lib/locale'
import { makeIdempotencyKey } from '../lib/wizard'
import type { LossPhotoSubject, LossReview, LossStatus, LossType } from '../types/api'
import { AddPhotoButton, LossPhotoImage, LossStatusBadge } from './LossPhoto'
import { Button, Card, EmptyState, Notice, SectionHeader, SkeletonLoader, useConfirm } from './ui'

const PHOTO_SUBJECT: Record<LossType, LossPhotoSubject> = {
  cattle_death: 'livestock_event',
  pond_mortality: 'aqua_event',
  harvest_writeoff: 'harvest_write_off',
  cold_spoilage: 'cold_movement',
}
const MAX_PHOTOS = 5
type Verdict = 'approved' | 'rejected'
export interface Replacement { replacementTag: string; replacementRfid: string }
const NO_REPLACEMENT: Replacement = { replacementTag: '', replacementRfid: '' }
const ERROR_KEYS: Record<string, string> = {
  MANUAL_ADJUSTMENT_SINCE_LOSS: 'loss.error.manualAdjustment',
  ANIMAL_TAG_IN_USE: 'loss.error.tagInUse',
}

/** The i18n key of what is still missing, or null when the decision can be sent. */
export function decisionBlocker(verdict: Verdict, review: LossReview, note: string, reason: string,
  replacementTag = ''): string | null {
  if (verdict === 'rejected') {
    if (!note.trim()) return 'loss.needNote'
    return review.tagInUse && !replacementTag.trim() ? 'loss.needTag' : null
  }
  return review.photos.length > 0 || reason.trim() ? null : 'loss.needReason'
}

interface ListProps {
  farmId: string
  locale: Locale
  busy: boolean
  onDecide: (review: LossReview, verdict: Verdict, note: string, reason: string, replacement: Replacement) => void
  onChanged: () => void
}

function LossCard({ farmId, review, locale, busy, onDecide, onChanged }: ListProps & { review: LossReview }) {
  const [note, setNote] = useState('')
  const [reason, setReason] = useState('')
  const [missing, setMissing] = useState('')
  const [replacement, setReplacement] = useState(NO_REPLACEMENT)
  const pending = review.status === 'pending'
  const decision = review.decision

  const decide = (verdict: Verdict) => {
    const blocker = decisionBlocker(verdict, review, note, reason, replacement.replacementTag)
    setMissing(blocker ?? '')
    if (!blocker) {
      onDecide(review, verdict, note.trim(), review.photos.length > 0 ? '' : reason.trim(),
        review.tagInUse ? replacement : NO_REPLACEMENT)
    }
  }

  return (
    <Card>
      <div className="flex flex-wrap items-start justify-between gap-2">
        <SectionHeader title={`${t(locale, review.eventKind === 'cull' || review.eventKind === 'trip'
          ? `loss.kind.${review.eventKind}` : `loss.type.${review.lossType}`)} · ${review.subjectLabel ?? '—'}`} />
        <LossStatusBadge status={review.status} locale={locale} />
      </div>
      <p>
        {fmtDate(review.day, locale)}
        {review.quantity !== null && ` · ${fmtNum(review.quantity, locale, 0)} ${t(locale, `loss.unit.${review.lossType}`)}`}
        {review.kg !== null && ` · ${fmtNum(review.kg, locale)} kg`}
        {` · ${t(locale, 'loss.recordedBy', { name: review.recordedByName ?? '—' })}`}
      </p>
      <div className="my-2 flex flex-wrap items-center gap-2">
        {review.photos.length === 0 && <span className="muted text-sm">{t(locale, 'loss.noPhoto')}</span>}
        {review.photos.map((photo) => <LossPhotoImage key={photo.id} farmId={farmId} photo={photo} />)}
        {review.photos.length < MAX_PHOTOS && (
          <AddPhotoButton farmId={farmId} subjectType={PHOTO_SUBJECT[review.lossType]} recordId={review.recordId}
            locale={locale} onDone={onChanged} />
        )}
      </div>

      {pending && (
        <div className="space-y-2">
          {review.photos.length === 0 && (
            <label className="block">{t(locale, 'loss.noPhotoReason')}
              <textarea maxLength={2000} value={reason} onChange={(e) => setReason(e.target.value)} />
            </label>
          )}
          <label className="block">{t(locale, 'loss.note')}
            <textarea maxLength={2000} value={note} onChange={(e) => setNote(e.target.value)} />
          </label>
          {review.manualHeadsAdded > 0 && (
            <Notice tone="warn">{t(locale, 'loss.manualAdded', { count: String(review.manualHeadsAdded) })}</Notice>
          )}
          {review.tagInUse && (
            <>
              <Notice tone="warn">{t(locale, 'loss.tagInUse')}</Notice>
              <label className="block">{t(locale, 'loss.replacementTag')}
                <input maxLength={64} value={replacement.replacementTag}
                  onChange={(e) => setReplacement({ ...replacement, replacementTag: e.target.value })} />
              </label>
              <label className="block">{t(locale, 'loss.replacementRfid')}
                <input maxLength={64} value={replacement.replacementRfid}
                  onChange={(e) => setReplacement({ ...replacement, replacementRfid: e.target.value })} />
              </label>
            </>
          )}
          {missing && <Notice tone="error">{t(locale, missing)}</Notice>}
          <div className="flex flex-wrap gap-2">
            <Button variant="primary" disabled={busy} onClick={() => decide('approved')}>{t(locale, 'loss.approve')}</Button>
            <Button disabled={busy} onClick={() => decide('rejected')}>{t(locale, 'loss.reject')}</Button>
          </div>
        </div>
      )}

      {decision && (
        <div className="text-sm">
          <p>{t(locale, `loss.decidedBy.${decision.decision}`, {
            name: decision.decidedByName ?? '—', date: fmtDate(decision.decidedAt, locale),
          })}</p>
          {review.selfSigned && <p>{t(locale, `loss.samePerson.${decision.decision}`)}</p>}
          {decision.noPhotoReason && <p>{t(locale, 'loss.noPhotoReasonWas', { text: decision.noPhotoReason })}</p>}
          {decision.note && <p>{t(locale, 'loss.noteWas', { text: decision.note })}</p>}
        </div>
      )}
    </Card>
  )
}

export function LossReviewList({ reviews, ...props }: ListProps & { reviews: LossReview[] }) {
  if (reviews.length === 0) return <EmptyState>{t(props.locale, 'loss.empty')}</EmptyState>
  return <div className="space-y-3">{reviews.map((review) => <LossCard key={review.id} review={review} {...props} />)}</div>
}

export default function LossReviewPanel({ farmId, locale }: { farmId: string; locale: Locale }) {
  const [status, setStatus] = useState<LossStatus | ''>('pending')
  const [reviews, setReviews] = useState<LossReview[] | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [loadError, setLoadError] = useState('')
  const [ask, dialog] = useConfirm(locale)
  const latest = useMemo(() => createLatest(), [])

  const load = useCallback(async () => {
    const isLatest = latest.next()
    setLoadError('')
    try {
      const rows = await api.lossReviews(farmId, status || undefined)
      if (isLatest()) setReviews(rows)
    } catch (e) {
      if (isLatest()) setLoadError(e instanceof Error ? e.message : String(e))
    }
  }, [farmId, status, latest])

  useEffect(() => { void load() }, [load])

  const decide = async (review: LossReview, verdict: Verdict, note: string, reason: string, replacement: Replacement) => {
    const addsHeads = verdict === 'rejected' && review.lossType === 'cattle_death'
    const doubled = addsHeads && review.manualHeadsAdded > 0
    if (addsHeads && !(await ask(doubled
      ? t(locale, 'loss.confirmRejectManual', { count: String(review.manualHeadsAdded) })
      : t(locale, 'loss.confirmRejectCattle')))) return
    setBusy(true)
    setError('')
    try {
      await api.decideLoss(farmId, review.id,
        {
          decision: verdict, note: note || null, noPhotoReason: reason || null,
          confirmManualAdjustment: doubled || null,
          replacementTag: replacement.replacementTag.trim() || null,
          replacementRfid: replacement.replacementRfid.trim() || null,
        }, makeIdempotencyKey())
    } catch (e) {
      const key = e instanceof ApiError && e.code ? ERROR_KEYS[e.code] : undefined
      setError(key ? t(locale, key) : e instanceof Error ? e.message : String(e))
    } finally {
      await load()
      setBusy(false)
    }
  }

  return (
    <section className="page space-y-4">
      <SectionHeader title={t(locale, 'loss.heading')} description={t(locale, 'loss.intro')} />
      {error && <Notice tone="error">{error}</Notice>}
      {loadError && <Notice tone="error">{loadError}</Notice>}
      <label className="max-w-xs">{t(locale, 'loss.filter')}
        <select value={status} onChange={(e) => { setReviews(null); setError(''); setStatus(e.target.value as LossStatus | '') }}>
          <option value="pending">{t(locale, 'loss.status.pending')}</option>
          <option value="approved">{t(locale, 'loss.status.approved')}</option>
          <option value="rejected">{t(locale, 'loss.status.rejected')}</option>
          <option value="">{t(locale, 'loss.all')}</option>
        </select>
      </label>
      {reviews === null
        ? !loadError && <SkeletonLoader rows={3} label={t(locale, 'ui.loading')} />
        : <LossReviewList farmId={farmId} reviews={reviews} locale={locale} busy={busy}
            onDecide={(...args) => void decide(...args)} onChanged={() => void load()} />}
      {dialog}
    </section>
  )
}
