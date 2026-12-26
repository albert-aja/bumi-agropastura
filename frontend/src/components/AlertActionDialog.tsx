import { useState } from 'react'
import { alertText } from '../lib/alertText'
import { needsReason } from '../lib/compliance'
import { formatEnumLabel } from '../lib/format'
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
  const required = needsReason(alert.code, verb)
  const blocked = required && !note.trim()

  return (
    <Modal title={t(locale, `alerts.${verb}`)} closeLabel={t(locale, 'ui.cancel')} onClose={onClose}>
      <p className="muted mb-3">
        {place && <><strong>{place}</strong> · </>}
        <strong>{formatEnumLabel(alert.code, locale)}</strong> · {alertText(alert, locale)}
      </p>
      <label>
        {t(locale, 'ui.note')}
        <textarea rows={3} value={note} onChange={(e) => setNote(e.target.value)} />
      </label>
      {blocked && <p className="muted">{t(locale, 'alerts.reasonRequired')}</p>}
      <div className="mt-3 flex justify-end">
        <Button variant="primary" disabled={blocked} onClick={() => onConfirm(note.trim() || undefined)}>
          {t(locale, 'ui.confirm')}
        </Button>
      </div>
    </Modal>
  )
}
