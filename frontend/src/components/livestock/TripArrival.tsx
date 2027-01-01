import { useEffect, useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import type { Farm, AnimalGroup, Trip } from '../../types/api'
import { Button, Card, Notice } from '../ui'
import { farmTodayIso } from '../../lib/farmDate'

interface Props {
  farm: Farm
  locale: Locale
  trip: Trip
  onArrived: (updated: Trip) => void
  onCancel: () => void
}

export default function TripArrival({ farm, locale, trip, onArrived, onCancel }: Props) {
  const [date, setDate] = useState(farmTodayIso(farm.timezone))
  const [toGroupId, setToGroupId] = useState('')
  const [groups, setGroups] = useState<AnimalGroup[]>([])
  const [outcomes, setOutcomes] = useState<Record<string, 'arrived' | 'died' | 'missing'>>(() => {
    const out: Record<string, 'arrived' | 'died' | 'missing'> = {}
    for (const a of trip.animals) if (a.open) out[a.animalId] = 'arrived'
    return out
  })
  const [newTags, setNewTags] = useState<Record<string, string>>({})
  const [reasons, setReasons] = useState<Record<string, string>>({})
  const [headArrived, setHeadArrived] = useState<Record<string, string>>(() => {
    const out: Record<string, string> = {}
    for (const h of trip.untagged) out[h.groupId] = String(h.heads - h.cameBack - h.arrived - h.lost)
    return out
  })
  const [headReasons, setHeadReasons] = useState<Record<string, string>>({})
  const [key] = useState(() => crypto.randomUUID())
  const [saving, setSaving] = useState(false)
  const [err, setErr] = useState('')

  useEffect(() => {
    let alive = true
    api.animalGroups(farm.id).then((g) => {
      if (!alive) return
      const matching = g.filter((x) => x.species === trip.species && !x.closedOn)
      setGroups(matching)
      if (matching[0]) setToGroupId(matching[0].id)
    }).catch((e) => {
      if (alive) setErr(e instanceof Error ? e.message : String(e))
    })
    return () => { alive = false }
  }, [farm.id, trip.species])

  const submit = async () => {
    setErr('')
    setSaving(true)
    try {
      const updated = await api.arriveTrip(farm.id, trip.id, {
        on: date,
        toGroupId,
        animals: trip.animals.filter((a) => a.open).map((a) => ({
          animalId: a.animalId,
          outcome: outcomes[a.animalId] ?? 'arrived',
          newTag: newTags[a.animalId] || null,
          reason: reasons[a.animalId] || null,
        })),
        untagged: trip.untagged.map((h) => ({
          fromGroupId: h.groupId,
          arrived: Number(headArrived[h.groupId] ?? 0),
          reason: headReasons[h.groupId] || null,
        })),
      }, key)
      onArrived(updated)
    } catch (e) {
      setErr(e instanceof Error ? e.message : String(e))
    } finally {
      setSaving(false)
    }
  }

  return (
    <Card>
      <h3>{t(locale, 'trip.arrive')} — {trip.code}</h3>
      <p className="muted">{t(locale, 'trip.cameBackNote')}</p>
      {err && <Notice tone="error">{err}</Notice>}
      <div className="form-grid">
        <label>
          {t(locale, 'trip.arriveDate')}
          <input type="date" value={date} onChange={(e) => setDate(e.target.value)} />
        </label>
        <label>
          {t(locale, 'trip.toGroup')}
          <select value={toGroupId} onChange={(e) => setToGroupId(e.target.value)}>
            <option value="">—</option>
            {groups.map((g) => (
              <option key={g.id} value={g.id}>{g.name}</option>
            ))}
          </select>
        </label>
      </div>

      {trip.animals.filter((a) => a.open).map((a) => (
        <div key={a.animalId} className="row" style={{ gap: 8, marginTop: 8, flexWrap: 'wrap' }}>
          <strong style={{ minWidth: 90 }}>{a.tag}</strong>
          <select
            value={outcomes[a.animalId] ?? 'arrived'}
            onChange={(e) => setOutcomes((prev) => ({
              ...prev,
              [a.animalId]: e.target.value as 'arrived' | 'died' | 'missing',
            }))}
          >
            <option value="arrived">{t(locale, 'trip.outcome.arrived')}</option>
            <option value="died">{t(locale, 'trip.outcome.died')}</option>
            <option value="missing">{t(locale, 'trip.outcome.missing')}</option>
          </select>
          {(outcomes[a.animalId] ?? 'arrived') === 'arrived' ? (
            <input
              placeholder={t(locale, 'trip.newTag')}
              value={newTags[a.animalId] ?? ''}
              onChange={(e) => setNewTags((prev) => ({ ...prev, [a.animalId]: e.target.value }))}
            />
          ) : (
            <input
              placeholder={t(locale, 'trip.reason')}
              value={reasons[a.animalId] ?? ''}
              onChange={(e) => setReasons((prev) => ({ ...prev, [a.animalId]: e.target.value }))}
            />
          )}
        </div>
      ))}

      {trip.untagged.map((h) => (
        <div key={h.groupId} className="row" style={{ gap: 8, marginTop: 8, flexWrap: 'wrap' }}>
          <strong>{h.groupName} ({t(locale, 'trip.untagged')})</strong>
          <input
            type="number"
            min={0}
            style={{ width: 80 }}
            value={headArrived[h.groupId] ?? ''}
            onChange={(e) => setHeadArrived((prev) => ({ ...prev, [h.groupId]: e.target.value }))}
          />
          <input
            placeholder={t(locale, 'trip.reason')}
            value={headReasons[h.groupId] ?? ''}
            onChange={(e) => setHeadReasons((prev) => ({ ...prev, [h.groupId]: e.target.value }))}
          />
        </div>
      ))}

      <div className="row" style={{ gap: 8, marginTop: 12 }}>
        <Button variant="primary" disabled={saving || !toGroupId} onClick={submit}>
          {t(locale, 'trip.arrive')}
        </Button>
        <Button disabled={saving} onClick={onCancel}>{t(locale, 'trip.back')}</Button>
      </div>
    </Card>
  )
}
