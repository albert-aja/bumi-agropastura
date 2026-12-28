import { useEffect, useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import type { Farm, Trip, TripChecks } from '../../types/api'
import { Button, Card, Notice } from '../ui'
import { farmTodayIso } from '../../lib/farmDate'

interface Props {
  farm: Farm
  locale: Locale
  trip: Trip
  onLeft: (updated: Trip) => void
  onCancel: () => void
}

export default function TripLeave({ farm, locale, trip, onLeft, onCancel }: Props) {
  const [date, setDate] = useState(trip.plannedOn ?? farmTodayIso(farm.timezone))
  const [checks, setChecks] = useState<TripChecks | null>(trip.checks)
  const [ack, setAck] = useState<Record<string, boolean>>({})
  const [key] = useState(() => crypto.randomUUID())
  const [loading, setLoading] = useState(false)
  const [saving, setSaving] = useState(false)
  const [err, setErr] = useState('')

  useEffect(() => {
    let alive = true
    setLoading(true)
    setErr('')
    api.trip(farm.id, trip.id, date)
      .then((res) => {
        if (!alive) return
        setChecks(res.checks)
        setAck({})
      })
      .catch((e) => {
        if (alive) setErr(e instanceof Error ? e.message : String(e))
      })
      .finally(() => {
        if (alive) setLoading(false)
      })
    return () => { alive = false }
  }, [farm.id, trip.id, date])

  const totalHeads =
    trip.animals.length + trip.untagged.reduce((s, h) => s + h.heads, 0)
  const warningCodes = Array.from(new Set((checks?.warnings ?? []).map((w) => w.code)))
  const hasBlocks = (checks?.blocks ?? []).length > 0
  const allWarnAck = warningCodes.every((c) => ack[c])

  const submit = async () => {
    setErr('')
    setSaving(true)
    try {
      const updated = await api.leaveTrip(farm.id, trip.id, {
        on: date,
        animalIds: trip.animals.map((a) => a.animalId),
        untagged: trip.untagged.map((h) => ({ groupId: h.groupId, heads: h.heads })),
        confirmedWarnings: warningCodes.filter((c) => ack[c]),
      }, key)
      onLeft(updated)
    } catch (e) {
      setErr(e instanceof Error ? e.message : String(e))
      api.trip(farm.id, trip.id, date).then((res) => {
        setChecks(res.checks)
        setAck({})
      }).catch(() => undefined)
    } finally {
      setSaving(false)
    }
  }

  return (
    <Card>
      <h3>{t(locale, 'trip.leave')} — {trip.code}</h3>
      {err && <Notice tone="error">{err}</Notice>}
      <label>
        {t(locale, 'trip.leaveDate')}
        <input type="date" value={date} onChange={(e) => setDate(e.target.value)} />
      </label>
      <p>
        <strong>{totalHeads}</strong> {t(locale, `trip.leaveSummary.${trip.purpose}`)}
      </p>

      {loading && <p className="muted">…</p>}
      {(checks?.blocks ?? []).map((b, i) => (
        <Notice key={`${b.code}-${i}`} tone="error">
          {t(locale, `trip.check.${b.code}` as never)}{b.detail ? ` (${b.detail})` : ''}
        </Notice>
      ))}
      {warningCodes.map((code) => (
        <Notice key={code} tone="warn">
          <label style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
            <input
              type="checkbox"
              checked={Boolean(ack[code])}
              onChange={(e) => setAck((prev) => ({ ...prev, [code]: e.target.checked }))}
            />
            <span>
              {t(locale, `trip.check.${code}` as never)} — {t(locale, 'trip.ackWarning')}
            </span>
          </label>
        </Notice>
      ))}

      <div className="row" style={{ gap: 8, marginTop: 12 }}>
        <Button
          variant="primary"
          disabled={loading || saving || hasBlocks || !allWarnAck}
          onClick={submit}
        >
          {t(locale, 'trip.leaveConfirm')}
        </Button>
        <Button disabled={saving} onClick={onCancel}>{t(locale, 'trip.back')}</Button>
      </div>
    </Card>
  )
}
