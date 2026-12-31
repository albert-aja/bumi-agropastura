import { useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import type { Farm, Trip } from '../../types/api'
import { Badge, Button, Card, Notice, useConfirm } from '../ui'
import TripEditor from './TripEditor'
import TripLeave from './TripLeave'
import TripPapers from './TripPapers'
import TripPrint from './TripPrint'
import { farmTodayIso } from '../../lib/farmDate'

interface Props {
  farm: Farm
  locale: Locale
  trip: Trip
  canWrite: boolean
  onBack: () => void
  onChanged: (updated: Trip) => void
}

export default function TripView({ farm, locale, trip, canWrite, onBack, onChanged }: Props) {
  const [ask, confirmDialog] = useConfirm(locale)
  const [mode, setMode] = useState<'view' | 'edit' | 'leave' | 'cameBack'>('view')
  const [returnReason, setReturnReason] = useState('')
  const [returnKey] = useState(() => crypto.randomUUID())
  const [saving, setSaving] = useState(false)
  const [err, setErr] = useState('')

  const reload = async () => {
    const fresh = await api.trip(farm.id, trip.id)
    onChanged(fresh)
  }

  const cancel = async () => {
    if (!(await ask(t(locale, 'trip.confirmCancel', { code: trip.code })))) return
    setErr('')
    setSaving(true)
    try {
      const updated = await api.cancelTrip(farm.id, trip.id)
      onChanged(updated)
    } catch (e) {
      setErr(e instanceof Error ? e.message : String(e))
    } finally {
      setSaving(false)
    }
  }

  const closeThereAndBack = async () => {
    setErr('')
    setSaving(true)
    try {
      const today = farmTodayIso(farm.timezone)
      const updated = await api.closeTrip(farm.id, trip.id, today, crypto.randomUUID())
      onChanged(updated)
    } catch (e) {
      setErr(e instanceof Error ? e.message : String(e))
    } finally {
      setSaving(false)
    }
  }

  const cameBack = async () => {
    setErr('')
    setSaving(true)
    try {
      const animals = trip.animals
        .filter((a) => !a.outcome)
        .map((a) => ({ animalId: a.animalId }))
      const untagged = trip.untagged
        .map((h) => ({ groupId: h.groupId, heads: h.heads - h.cameBack - h.arrived - h.lost }))
        .filter((h) => h.heads > 0)
      const updated = await api.tripCameBack(farm.id, trip.id, {
        animals,
        untagged,
        reason: returnReason,
      }, returnKey)
      setMode('view')
      setReturnReason('')
      onChanged(updated)
    } catch (e) {
      setErr(e instanceof Error ? e.message : String(e))
    } finally {
      setSaving(false)
    }
  }

  if (mode === 'edit') {
    return (
      <TripEditor
        farm={farm}
        locale={locale}
        initial={trip}
        onSaved={(u) => { setMode('view'); onChanged(u) }}
        onCancel={() => setMode('view')}
      />
    )
  }

  if (mode === 'leave') {
    return (
      <TripLeave
        farm={farm}
        locale={locale}
        trip={trip}
        onLeft={(u) => { setMode('view'); onChanged(u) }}
        onCancel={() => setMode('view')}
      />
    )
  }

  return (
    <div style={{ display: 'grid', gap: 12 }}>
      <div className="row trip-print-hide no-print" style={{ justifyContent: 'space-between', flexWrap: 'wrap', gap: 8 }}>
        <div className="row" style={{ gap: 8 }}>
          <Button onClick={onBack}>{t(locale, 'trip.back')}</Button>
          <h2 style={{ margin: 0 }}>{trip.code}</h2>
          <Badge tone={trip.status === 'closed' ? 'ok' : trip.status === 'cancelled' ? 'muted' : 'warn'}>
            {t(locale, `trip.status.${trip.status}`)}
          </Badge>
        </div>
        <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
          {canWrite && trip.status === 'draft' && (
            <>
              <Button onClick={() => setMode('edit')}>{t(locale, 'trip.edit')}</Button>
              <Button variant="primary" onClick={() => setMode('leave')}>{t(locale, 'trip.leave')}</Button>
              <Button disabled={saving} onClick={cancel}>{t(locale, 'trip.cancel')}</Button>
            </>
          )}
          {canWrite && trip.status === 'left' && trip.purpose === 'there_and_back' && (
            <Button variant="primary" disabled={saving} onClick={closeThereAndBack}>{t(locale, 'trip.close')}</Button>
          )}
          {canWrite && trip.purpose !== 'there_and_back' && (trip.status === 'left' || trip.status === 'closed') && (
            <Button onClick={() => setMode(mode === 'cameBack' ? 'view' : 'cameBack')}>
              {t(locale, 'trip.cameBack')}
            </Button>
          )}
        </div>
      </div>

      {err && <Notice tone="error">{err}</Notice>}

      <TripPrint trip={trip} farmName={farm.name} timeZone={farm.timezone} />
      {confirmDialog}

      <Card className="trip-print-hide no-print">
        <div className="form-grid">
          <div><strong>{t(locale, 'trip.purpose')}:</strong> {t(locale, `trip.purpose.${trip.purpose}`)}</div>
          <div><strong>{t(locale, 'trip.route')}:</strong> {t(locale, `trip.route.${trip.route}`)}</div>
          <div><strong>{t(locale, 'trip.destination')}:</strong> {trip.destName ?? '—'}</div>
          <div><strong>{t(locale, 'trip.plannedOn')}:</strong> {trip.plannedOn ?? '—'}</div>
          <div><strong>{t(locale, 'trip.leftOn')}:</strong> {trip.leftOn ?? '—'}</div>
          <div><strong>{t(locale, 'trip.vehiclePlate')}:</strong> {trip.vehiclePlate ?? '—'}</div>
          <div><strong>{t(locale, 'trip.driver')}:</strong> {trip.driver ?? '—'}</div>
        </div>
      </Card>

      {mode === 'cameBack' && (
        <Card className="trip-print-hide no-print">
          <h3>{t(locale, 'trip.cameBack')}</h3>
          <p className="muted">{t(locale, 'trip.cameBackNote')}</p>
          <label>
            {t(locale, 'trip.cameBackReason')}
            <input value={returnReason} onChange={(e) => setReturnReason(e.target.value)} />
          </label>
          <div className="row" style={{ gap: 8, marginTop: 8 }}>
            <Button variant="primary" disabled={saving || !returnReason.trim()} onClick={cameBack}>
              {t(locale, 'trip.cameBack')}
            </Button>
            <Button disabled={saving} onClick={() => setMode('view')}>{t(locale, 'trip.back')}</Button>
          </div>
        </Card>
      )}

      {trip.checks && (trip.checks.blocks.length > 0 || trip.checks.warnings.length > 0) && (
        <Card className="trip-print-hide no-print">
          <h3>{t(locale, 'trip.checks')} ({trip.checks.on})</h3>
          {trip.checks.blocks.map((b, i) => (
            <Notice key={`b-${i}`} tone="error">
              {t(locale, `trip.check.${b.code}` as never)}{b.detail ? ` (${b.detail})` : ''}
            </Notice>
          ))}
          {trip.checks.warnings.map((w, i) => (
            <Notice key={`w-${i}`} tone="warn">
              {t(locale, `trip.check.${w.code}` as never)}{w.detail ? ` (${w.detail})` : ''}
            </Notice>
          ))}
        </Card>
      )}

      <Card className="trip-print-hide no-print">
        <h3>{t(locale, 'trip.animals')} ({trip.animals.length})</h3>
        {trip.animals.map((a) => (
          <div key={a.animalId} className="row" style={{ justifyContent: 'space-between', padding: '4px 0', borderBottom: '1px solid var(--c-border)' }}>
            <div>
              <strong>{a.tag}</strong> · {a.groupName} · {a.sex}
              {a.lastShots.length > 0 && (
                <span className="muted">
                  {' '}· {a.lastShots.map((s) => `${s.disease} ${s.dose} (${s.givenOn})`).join(', ')}
                </span>
              )}
            </div>
            {a.outcome && <Badge tone="muted">{t(locale, `trip.outcome.${a.outcome}`)}</Badge>}
          </div>
        ))}
        {trip.untagged.length > 0 && (
          <div style={{ marginTop: 10 }}>
            <strong>{t(locale, 'trip.untagged')}:</strong>{' '}
            {trip.untagged.map((h) => `${h.groupName}: ${h.heads}`).join(', ')}
          </div>
        )}
      </Card>

      <div className="trip-print-hide no-print">
        <TripPapers farm={farm} locale={locale} trip={trip} canWrite={canWrite} onChanged={reload} />
      </div>
    </div>
  )
}
