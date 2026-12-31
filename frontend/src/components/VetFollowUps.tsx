import { useState, type FormEvent } from 'react'
import { t, type Locale } from '../i18n'
import { fmtDate } from '../lib/locale'
import { atLeast } from '../lib/roles'
import type { VetFollowUp } from '../types/api'
import { CalendarCheck } from 'lucide-react'
import { Badge, Button, EmptyState, Modal, Notice, SectionHeader, TableCard } from './ui'

/** A vet sits outside the role ladder, and may close a follow-up like a supervisor. */
export const canCloseFollowUps = (role: Parameters<typeof atLeast>[0]) => role === 'vet' || atLeast(role, 'supervisor')

function DueBadge({ locale, daysOverdue }: { locale: Locale; daysOverdue: number }) {
  if (daysOverdue > 0) {
    return <Badge tone="CRITICAL">{t(locale, 'health.followUpOverdue', { n: daysOverdue })}</Badge>
  }
  return (
    <Badge tone="warn">
      {daysOverdue === 0 ? t(locale, 'health.followUpToday') : t(locale, 'health.followUpIn', { n: -daysOverdue })}
    </Badge>
  )
}

export function VetFollowUpsView({ locale, rows, failed, canManage, onClose }: {
  locale: Locale
  /** null until loaded: an empty list must mean nothing is due. */
  rows: VetFollowUp[] | null
  failed?: boolean
  canManage: boolean
  onClose?: (row: VetFollowUp) => void
}) {
  return (
    <div>
      <SectionHeader title={t(locale, 'health.followUps')} />
      {rows === null ? (
        failed
          ? <Notice tone="warn">{t(locale, 'health.followUpsFailed')}</Notice>
          : <p className="muted">{t(locale, 'ui.loading')}</p>
      ) : rows.length === 0 ? <EmptyState icon={CalendarCheck}>{t(locale, 'health.followUpsEmpty')}</EmptyState> : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'health.herd')}</th>
              <th>{t(locale, 'health.followUpDate')}</th>
              <th>{t(locale, 'health.vetName')}</th>
              <th>{t(locale, 'health.reason')}</th>
              {canManage && <th />}
            </tr>
          </thead>
          <tbody>
            {rows.map((r) => (
              <tr key={r.visitId}>
                <td>{r.animalTag ?? r.groupCode ?? '—'}</td>
                <td>{fmtDate(r.followUpDate, locale)} <DueBadge locale={locale} daysOverdue={r.daysOverdue} /></td>
                <td>{r.vetName}</td>
                <td>{r.reason}{r.advisoryNote && <div className="muted text-xs">{r.advisoryNote}</div>}</td>
                {canManage && (
                  <td>{onClose && <Button onClick={() => onClose(r)}>{t(locale, 'health.followUpClose')}</Button>}</td>
                )}
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}
    </div>
  )
}

export function CloseFollowUpDialog({ locale, busy, onSave, onCancel }: {
  locale: Locale
  busy: boolean
  onSave: (note: string) => void
  onCancel: () => void
}) {
  const [note, setNote] = useState('')
  const submit = (e: FormEvent) => {
    e.preventDefault()
    if (note.trim()) onSave(note.trim())
  }
  return (
    <Modal title={t(locale, 'health.followUpClose')} closeLabel={t(locale, 'ui.cancel')} onClose={onCancel}>
      <form onSubmit={submit}>
        <label>{t(locale, 'health.followUpCloseNote')}
          <input required autoFocus maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} />
        </label>
        <div className="modal-footer">
          <Button onClick={onCancel}>{t(locale, 'ui.cancel')}</Button>
          <Button type="submit" variant="primary" disabled={busy || !note.trim()}>{t(locale, 'ui.save')}</Button>
        </div>
      </form>
    </Modal>
  )
}
