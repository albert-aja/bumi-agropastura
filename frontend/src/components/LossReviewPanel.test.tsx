import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it, vi } from 'vitest'
import type { LossReview } from '../types/api'
import { decisionBlocker, LossReviewList } from './LossReviewPanel'

const review: LossReview = {
  id: 'r1', lossType: 'cattle_death', recordId: 'e1', subjectId: 'g1', subjectLabel: 'BR-01', day: '2026-12-30',
  quantity: 2, kg: null, recordedBy: 'u1', recordedByName: 'Sari', createdAt: '2026-12-30T02:00:00Z',
  photos: [{ id: 'p1', fileName: 'a.jpg', contentType: 'image/jpeg', byteSize: 1 }],
  status: 'pending', decision: null, selfSigned: false, eventKind: 'death', manualHeadsAdded: 0, tagInUse: false,
}
const render = (r: LossReview, locale: 'en' | 'id' = 'en') =>
  renderToStaticMarkup(<LossReviewList farmId="f" reviews={[r]} locale={locale} busy={false} onDecide={vi.fn()} onChanged={vi.fn()} />)

describe('LossReviewList', () => {
  it('shows the photo and does not ask for a reason', () => {
    const html = render(review)
    expect(html).toContain('a.jpg')
    expect(html).toContain('Not final')
    expect(html).not.toContain('Why is there no photo?')
  })

  it('asks for a reason when there is no photo', () => {
    expect(render({ ...review, photos: [] })).toContain('Why is there no photo?')
    expect(render({ ...review, photos: [] }, 'id')).toContain('Mengapa tidak ada foto?')
  })

  it('says when one person recorded and approved', () => {
    const html = render({
      ...review, status: 'approved', selfSigned: true,
      decision: { decision: 'approved', note: null, noPhotoReason: null, reversalId: null, decidedBy: 'u1', decidedByName: 'Sari', decidedAt: '2026-12-30T03:00:00Z' },
    })
    expect(html).toContain('Recorded and approved by the same person')
    expect(html).not.toContain('Approve</button>')
  })

  it('needs a note to reject and a reason to approve without a photo', () => {
    expect(decisionBlocker('rejected', review, '  ', '')).toBe('loss.needNote')
    expect(decisionBlocker('approved', { ...review, photos: [] }, '', ' ')).toBe('loss.needReason')
    expect(decisionBlocker('approved', review, '', '')).toBeNull()
  })

  it('warns about heads added by hand and asks for a new tag when the old one is taken', () => {
    const html = render({ ...review, manualHeadsAdded: 2, tagInUse: true })
    expect(html).toContain('2 head were added by manual adjustment')
    expect(html).toContain('New tag for this animal')
    expect(render({ ...review, manualHeadsAdded: 2 }, 'id')).toContain('2 ekor sudah ditambahkan')
    expect(render(review)).not.toContain('New tag for this animal')
    expect(decisionBlocker('rejected', { ...review, tagInUse: true }, 'note', '', ' ')).toBe('loss.needTag')
    expect(decisionBlocker('rejected', { ...review, tagInUse: true }, 'note', '', 'R-2')).toBeNull()
  })

  it('names culls and trip losses', () => {
    expect(render({ ...review, eventKind: 'cull' })).toContain('Cattle cull')
    expect(render({ ...review, eventKind: 'trip' })).toContain('Lost on a trip')
  })
})
