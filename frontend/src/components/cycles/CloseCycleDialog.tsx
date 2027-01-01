import { useRef, useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { makeIdempotencyKey, todayInTimeZone } from '../../lib/wizard'
import { Button, Modal, Notice } from '../ui'

/** The button that closes a crop or a flock, and the form behind it. Closing is final. */
export default function CloseCycleDialog({ farmId, type, subjectId, label, placedOn, timeZone, locale, onClosed }: {
  farmId: string
  type: 'batch' | 'herd'
  subjectId: string
  label: string
  placedOn?: string | null
  timeZone: string
  locale: Locale
  onClosed: () => void
}) {
  const [open, setOpen] = useState(false)
  const [day, setDay] = useState(() => todayInTimeZone(timeZone))
  const [placed, setPlaced] = useState('')
  const [weight, setWeight] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  // one key per set of values: a repeated click is the same request, a corrected form is a new one
  const request = useRef<{ body: string; key: string } | null>(null)
  const sending = useRef(false)
  const title = t(locale, type === 'herd' ? 'cycle.close.herd' : 'cycle.close.batch')

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    if (sending.current) return
    sending.current = true
    const flock = { closedOn: day, placedOn: placedOn ? null : placed, soldWeightKg: weight === '' ? null : Number(weight) }
    const text = JSON.stringify(type === 'herd' ? flock : { lastDay: day })
    if (request.current?.body !== text) request.current = { body: text, key: makeIdempotencyKey() }
    setBusy(true)
    setError('')
    try {
      if (type === 'herd') await api.closeAnimalGroup(farmId, subjectId, flock, request.current.key)
      else await api.closeCropBatch(farmId, subjectId, day, request.current.key)
      setOpen(false)
      onClosed()
    } catch (e) {
      setError((e as Error).message)
    } finally {
      sending.current = false
      setBusy(false)
    }
  }

  return (
    <>
      <Button onClick={() => setOpen(true)}>{title}</Button>
      {open && (
        <Modal title={`${title}: ${label}`} closeLabel={t(locale, 'common.close')} onClose={() => setOpen(false)}>
          <Notice tone="warn">{t(locale, 'cycle.close.warning')}</Notice>
          {error && <Notice tone="error">{error}</Notice>}
          <form className="form-grid" onSubmit={submit}>
            <label>
              {t(locale, type === 'herd' ? 'cycle.close.closedOn' : 'cycle.close.lastDay')}
              <input type="date" name="day" required max={todayInTimeZone(timeZone)} value={day}
                onChange={(e) => setDay(e.target.value)} />
            </label>
            {type === 'herd' && !placedOn && (
              <label>
                {t(locale, 'cycle.close.placedOn')}
                <input type="date" name="placedOn" required max={day} value={placed}
                  onChange={(e) => setPlaced(e.target.value)} />
              </label>
            )}
            {type === 'herd' && (
              <label>
                {t(locale, 'cycle.close.soldWeight')}
                <input type="number" name="soldWeightKg" min="0.001" step="0.001" value={weight}
                  onChange={(e) => setWeight(e.target.value)} />
                <span className="text-xs muted">{t(locale, 'cycle.close.soldWeightHint')}</span>
              </label>
            )}
            <Button type="submit" variant="primary" disabled={busy}>{title}</Button>
          </form>
        </Modal>
      )}
    </>
  )
}
