import { useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import type { Farm, Trip, TripPaperType } from '../../types/api'
import { Badge, Button, Card, Notice, useConfirm } from '../ui'

const PAPER_TYPES: TripPaperType[] = [
  'vet_certificate',
  'entry_letter',
  'exit_letter',
  'quarantine',
  'health_letter',
  'other',
]

function addDays(iso: string, days: number): string {
  const d = new Date(`${iso}T00:00:00Z`)
  if (Number.isNaN(d.getTime())) return ''
  d.setUTCDate(d.getUTCDate() + days)
  return d.toISOString().slice(0, 10)
}

interface Props {
  farm: Farm
  locale: Locale
  trip: Trip
  canWrite: boolean
  onChanged: () => void
}

export default function TripPapers({ farm, locale, trip, canWrite, onChanged }: Props) {
  const [ask, confirmDialog] = useConfirm(locale)
  const [type, setType] = useState<TripPaperType>('vet_certificate')
  const [name, setName] = useState('')
  const [number, setNumber] = useState('')
  const [issuer, setIssuer] = useState('')
  const [issuedOn, setIssuedOn] = useState('')
  const [validUntil, setValidUntil] = useState('')
  const [saving, setSaving] = useState(false)
  const [err, setErr] = useState('')

  const canAdd = canWrite && trip.status !== 'cancelled'
  const canDelete = canWrite && trip.status === 'draft'

  const onIssuedChange = (value: string) => {
    setIssuedOn(value)
    if (type === 'vet_certificate' && value) setValidUntil(addDays(value, 30))
  }

  const add = async () => {
    setErr('')
    setSaving(true)
    try {
      await api.addTripPaper(farm.id, trip.id, {
        id: crypto.randomUUID(),
        type,
        name: type === 'other' ? name : null,
        number: number || null,
        issuer: issuer || null,
        issuedOn: issuedOn || null,
        validUntil: validUntil || null,
      })
      setName('')
      setNumber('')
      setIssuer('')
      setIssuedOn('')
      setValidUntil('')
      onChanged()
    } catch (e) {
      setErr(e instanceof Error ? e.message : String(e))
    } finally {
      setSaving(false)
    }
  }

  const remove = async (paperId: string) => {
    if (!(await ask(t(locale, 'trip.paper.confirmRemove')))) return
    setErr('')
    setSaving(true)
    try {
      await api.deleteTripPaper(farm.id, trip.id, paperId)
      onChanged()
    } catch (e) {
      setErr(e instanceof Error ? e.message : String(e))
    } finally {
      setSaving(false)
    }
  }

  return (
    <Card>
      <h3>{t(locale, 'trip.papers')}</h3>
      <p className="muted">{t(locale, 'trip.routeSource')}</p>
      {err && <Notice tone="error">{err}</Notice>}
      {confirmDialog}

      {trip.checks && trip.checks.papers.length > 0 && (
        <div className="row" style={{ gap: 8, flexWrap: 'wrap', marginBottom: 12 }}>
          {trip.checks.papers.map((ps) => (
            <Badge key={ps.type} tone={ps.state === 'valid' ? 'ok' : ps.needed ? 'warn' : 'muted'}>
              {t(locale, `trip.paper.${ps.type}`)} — {t(locale, `trip.paper.state.${ps.state}`)}
              {' '}({ps.needed ? t(locale, 'trip.paper.needed') : t(locale, 'trip.paper.optional')})
            </Badge>
          ))}
        </div>
      )}

      {trip.papers.map((p) => (
        <div key={p.id} className="row" style={{ justifyContent: 'space-between', padding: '6px 0', borderBottom: '1px solid var(--c-border)' }}>
          <div>
            <strong>{p.type === 'other' && p.name ? p.name : t(locale, `trip.paper.${p.type}`)}</strong>
            {p.number ? ` · ${p.number}` : ''}
            {p.issuer ? ` · ${p.issuer}` : ''}
            <div className="muted">
              {p.issuedOn ?? '—'} → {p.validUntil ?? t(locale, 'trip.paper.noEndDate')}
              {p.photos.length > 0 ? ` · ${p.photos.length} ${t(locale, 'trip.paper.photos').toLowerCase()}` : ''}
            </div>
          </div>
          {canDelete && (
            <Button disabled={saving} onClick={() => remove(p.id)}>{t(locale, 'trip.paper.remove')}</Button>
          )}
        </div>
      ))}

      {canAdd && (
        <div className="form-grid" style={{ marginTop: 12 }}>
          <label>
            {t(locale, 'trip.papers')}
            <select value={type} onChange={(e) => {
              const next = e.target.value as TripPaperType
              setType(next)
              if (next === 'vet_certificate' && issuedOn) setValidUntil(addDays(issuedOn, 30))
            }}>
              {PAPER_TYPES.map((pt) => (
                <option key={pt} value={pt}>{t(locale, `trip.paper.${pt}`)}</option>
              ))}
            </select>
          </label>
          {type === 'other' && (
            <label>
              {t(locale, 'trip.paper.name')}
              <input value={name} onChange={(e) => setName(e.target.value)} />
            </label>
          )}
          <label>
            {t(locale, 'trip.paper.number')}
            <input value={number} onChange={(e) => setNumber(e.target.value)} />
          </label>
          <label>
            {t(locale, 'trip.paper.issuer')}
            <input value={issuer} onChange={(e) => setIssuer(e.target.value)} />
          </label>
          <label>
            {t(locale, 'trip.paper.issuedOn')}
            <input type="date" value={issuedOn} onChange={(e) => onIssuedChange(e.target.value)} />
          </label>
          <label>
            {t(locale, 'trip.paper.validUntil')}
            <input type="date" value={validUntil} onChange={(e) => setValidUntil(e.target.value)} />
          </label>
          <div>
            <Button variant="primary" disabled={saving} onClick={add}>{t(locale, 'trip.paper.add')}</Button>
          </div>
        </div>
      )}
    </Card>
  )
}
