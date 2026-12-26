import { useState } from 'react'
import { alertText } from '../lib/alertText'
import { needsReason } from '../lib/compliance'
import { formatEnumLabel } from '../lib/format'
import { REASONS, reasonText, type Reason } from '../lib/harvest'
import { t, type Locale } from '../i18n'
import type { Alert } from '../types/api'
import { Button, Modal } from './ui'

export default function AlertActionDialog({ alert, verb, place, locale, onConfirm, onClose }: {
  alert: Alert
  verb: 'acknowledge' | 'resolve'
  place?: string
  locale: Locale
  onConfirm: (reason?: string) => void
  onClose: () => void
}) {
  const [note, setNote] = useState('')
  const [reasonCode, setReasonCode] = useState<Reason>('miscount')
  const isHarvestResolve = verb === 'resolve' && alert.code.startsWith('HARVEST_')
  const overdueBunches = (() => {
    const d = alert.details
    if (!d || typeof d !== 'object' || Array.isArray(d)) return null
    const v = (d as Record<string, unknown>).overdueBunches
    return typeof v === 'number' ? v : null
  })()
  const required = !isHarvestResolve && needsReason(alert.code, verb)
  const blocked = required && !note.trim()

  return (
    <Modal title={t(locale, `alerts.${verb}`)} closeLabel={t(locale, 'ui.cancel')} onClose={onClose}>
      <p className="muted mb-3">
        {place && <><strong>{place}</strong> · </>}
        <strong>{formatEnumLabel(alert.code, locale)}</strong> · {alertText(alert, locale)}
      </p>
      {isHarvestResolve && alert.code === 'HARVEST_NOT_COLLECTED' && overdueBunches != null && (
        <p className="mb-2"><strong>{t(locale, 'harvest.writeOffNotice', { bunches: overdueBunches })}</strong></p>
      )}
      {isHarvestResolve && (
        <label className="mb-2 block">
          {t(locale, 'harvest.reasonLabel')}
          <select value={reasonCode} onChange={(e) => setReasonCode(e.target.value as Reason)}>
            {REASONS.map((r) => <option key={r} value={r}>{t(locale, `harvest.reason.${r}`)}</option>)}
          </select>
        </label>
      )}
      <label>
        {t(locale, 'ui.note')}
        <textarea rows={3} value={note} onChange={(e) => setNote(e.target.value)} />
      </label>
      {blocked && <p className="muted">{t(locale, 'alerts.reasonRequired')}</p>}
      <div className="mt-3 flex justify-end">
        <Button
          variant="primary"
          disabled={blocked}
          onClick={() => onConfirm(isHarvestResolve ? reasonText(reasonCode, note) : (note.trim() || undefined))}
        >
          {t(locale, 'ui.confirm')}
        </Button>
      </div>
    </Modal>
  )
}
