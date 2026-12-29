import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtDate, fmtNum } from '../../lib/locale'
import { makeIdempotencyKey } from '../../lib/wizard'
import type { AquaCohort, Farm, PondPrepActivityType, PondPrepLog, WaterUnit } from '../../types/api'
import { Button, Card, EmptyState, Notice, SectionHeader, TableCard } from '../ui'

const ACTIVITIES: PondPrepActivityType[] = [
  'drying',
  'liming',
  'water_exchange',
  'fertilizing',
  'disinfection',
  'other',
]

const optNum = (v: string) => (v.trim() === '' ? undefined : Number(v))
const nowLocal = () => {
  const d = new Date()
  return new Date(d.getTime() - d.getTimezoneOffset() * 60_000).toISOString().slice(0, 16)
}
const errText = (e: unknown) => (e instanceof Error ? e.message : String(e))

export default function PondPrepLogSection({
  farm,
  locale,
  units,
  cohorts,
  onError,
}: {
  farm: Farm
  locale: Locale
  units: WaterUnit[]
  cohorts: AquaCohort[]
  onError: (msg: string) => void
}) {
  const [unitId, setUnitId] = useState(units[0]?.id ?? '')
  const [logs, setLogs] = useState<PondPrepLog[]>([])
  const [activityType, setActivityType] = useState<PondPrepActivityType>('drying')
  const [performedAt, setPerformedAt] = useState(nowLocal())
  const [previousCohortId, setPreviousCohortId] = useState('')
  const [nextCohortId, setNextCohortId] = useState('')
  const [quantity, setQuantity] = useState('')
  const [uom, setUom] = useState('')
  const [exchangePct, setExchangePct] = useState('')
  const [notes, setNotes] = useState('')
  const [saving, setSaving] = useState(false)
  const [localErr, setLocalErr] = useState('')

  useEffect(() => {
    if (!unitId && units.length > 0) setUnitId(units[0].id)
  }, [unitId, units])

  const load = useCallback(async () => {
    if (!unitId) return
    const rows = await api.pondPrepLogs(farm.id, unitId)
    setLogs(rows)
  }, [farm.id, unitId])

  useEffect(() => {
    load().catch((e) => onError(errText(e)))
  }, [load, onError])

  if (units.length === 0) {
    return <EmptyState>{t(locale, 'aqua.noUnits')}</EmptyState>
  }

  const unitCohorts = cohorts.filter((c) => c.waterUnitId === unitId)
  const cohortLabel = (id: string | null) =>
    id ? (cohorts.find((c) => c.id === id)?.code ?? '—') : '—'

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!unitId) return
    setSaving(true)
    setLocalErr('')
    try {
      await api.addPondPrepLog(
        farm.id,
        unitId,
        {
          activityType,
          performedAt: new Date(performedAt).toISOString(),
          previousCohortId: previousCohortId || undefined,
          nextCohortId: nextCohortId || undefined,
          quantity: optNum(quantity),
          uom: uom.trim() || undefined,
          waterExchangePct: optNum(exchangePct),
          notes: notes.trim() || undefined,
        },
        makeIdempotencyKey(),
      )
      setQuantity('')
      setUom('')
      setExchangePct('')
      setNotes('')
      setPreviousCohortId('')
      setNextCohortId('')
      setPerformedAt(nowLocal())
      await load()
    } catch (err) {
      setLocalErr(errText(err))
    } finally {
      setSaving(false)
    }
  }

  return (
    <div className="space-y-4">
      <Card>
        <SectionHeader title={t(locale, 'aqua.prep.title')} />
        <p className="muted text-sm">{t(locale, 'aqua.prep.hint')}</p>
        {localErr && <Notice tone="error">{localErr}</Notice>}
        <form className="form-grid" onSubmit={(e) => void submit(e)}>
          <label>{t(locale, 'aqua.unit')}
            <select value={unitId} onChange={(e) => setUnitId(e.target.value)}>
              {units.map((u) => (
                <option key={u.id} value={u.id}>{u.code} · {u.name}</option>
              ))}
            </select>
          </label>
          <label>{t(locale, 'aqua.prep.activity')}
            <select
              value={activityType}
              onChange={(e) => setActivityType(e.target.value as PondPrepActivityType)}
            >
              {ACTIVITIES.map((a) => (
                <option key={a} value={a}>{t(locale, `aqua.prep.activity.${a}`)}</option>
              ))}
            </select>
          </label>
          <label>{t(locale, 'aqua.prep.performedAt')}
            <input
              type="datetime-local"
              required
              value={performedAt}
              onChange={(e) => setPerformedAt(e.target.value)}
            />
          </label>
          <label>{t(locale, 'aqua.prep.previousCohort')}
            <select value={previousCohortId} onChange={(e) => setPreviousCohortId(e.target.value)}>
              <option value="">{t(locale, 'aqua.prep.noneCohort')}</option>
              {unitCohorts.map((c) => <option key={c.id} value={c.id}>{c.code}</option>)}
            </select>
          </label>
          <label>{t(locale, 'aqua.prep.nextCohort')}
            <select value={nextCohortId} onChange={(e) => setNextCohortId(e.target.value)}>
              <option value="">{t(locale, 'aqua.prep.noneCohort')}</option>
              {unitCohorts.map((c) => <option key={c.id} value={c.id}>{c.code}</option>)}
            </select>
          </label>
          <label>{t(locale, 'aqua.prep.quantity')}
            <input
              type="number"
              min="0"
              step="any"
              value={quantity}
              onChange={(e) => setQuantity(e.target.value)}
            />
          </label>
          <label>{t(locale, 'aqua.prep.uom')}
            <input
              maxLength={32}
              value={uom}
              onChange={(e) => setUom(e.target.value)}
            />
          </label>
          <label>{t(locale, 'aqua.prep.exchangePct')}
            <input
              type="number"
              min="0"
              max="100"
              step="any"
              value={exchangePct}
              onChange={(e) => setExchangePct(e.target.value)}
            />
          </label>
          <label>{t(locale, 'aqua.notes')}
            <input
              maxLength={2000}
              value={notes}
              onChange={(e) => setNotes(e.target.value)}
            />
          </label>
          <Button type="submit" variant="primary" disabled={saving}>
            {t(locale, 'aqua.save')}
          </Button>
        </form>
      </Card>

      {logs.length === 0 ? (
        <EmptyState>{t(locale, 'aqua.prep.empty')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'aqua.prep.performedAt')}</th>
              <th>{t(locale, 'aqua.prep.activity')}</th>
              <th>{t(locale, 'aqua.prep.quantity')}</th>
              <th>{t(locale, 'aqua.prep.exchangePct')}</th>
              <th>{t(locale, 'aqua.prep.previousCohort')}</th>
              <th>{t(locale, 'aqua.prep.nextCohort')}</th>
              <th>{t(locale, 'aqua.notes')}</th>
            </tr>
          </thead>
          <tbody>
            {logs.map((row) => (
              <tr key={row.id}>
                <td>{fmtDate(row.performedAt, locale)}</td>
                <td>{t(locale, `aqua.prep.activity.${row.activityType}`)}</td>
                <td>
                  {row.quantity != null
                    ? `${fmtNum(row.quantity, locale)}${row.uom ? ` ${row.uom}` : ''}`
                    : '—'}
                </td>
                <td>
                  {row.waterExchangePct != null
                    ? `${fmtNum(row.waterExchangePct, locale)}%`
                    : '—'}
                </td>
                <td>{cohortLabel(row.previousCohortId)}</td>
                <td>{cohortLabel(row.nextCohortId)}</td>
                <td>{row.notes ?? '—'}</td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}
    </div>
  )
}
