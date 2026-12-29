import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtDate, fmtNum } from '../../lib/locale'
import { makeIdempotencyKey } from '../../lib/wizard'
import type { AquaCohort, AquaHealthVisit, AquaHealthVisitType, Farm, WaterUnit } from '../../types/api'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, TableCard } from '../ui'

const VISIT_TYPES: AquaHealthVisitType[] = [
  'routine_check',
  'mortality_investigation',
  'water_incident',
  'treatment_followup',
  'biosecurity',
  'other',
]

const optInt = (v: string) => (v.trim() === '' ? undefined : Number(v))
const nowLocal = () => {
  const d = new Date()
  return new Date(d.getTime() - d.getTimezoneOffset() * 60_000).toISOString().slice(0, 16)
}
const errText = (e: unknown) => (e instanceof Error ? e.message : String(e))

export function AquaHealthVisitsTable({
  visits,
  cohorts,
  locale,
}: {
  visits: AquaHealthVisit[]
  cohorts: AquaCohort[]
  locale: Locale
}) {
  if (visits.length === 0) {
    return <EmptyState>{t(locale, 'aqua.health.empty')}</EmptyState>
  }
  const cohortLabel = (id: string | null) =>
    id ? (cohorts.find((c) => c.id === id)?.code ?? '—') : '—'

  return (
    <TableCard>
      <thead>
        <tr>
          <th>{t(locale, 'aqua.health.colVisitedAt')}</th>
          <th>{t(locale, 'aqua.health.colVisitor')}</th>
          <th>{t(locale, 'aqua.health.colType')}</th>
          <th>{t(locale, 'aqua.health.colCohort')}</th>
          <th>{t(locale, 'aqua.health.colWithdrawal')}</th>
          <th>{t(locale, 'aqua.health.colNotes')}</th>
        </tr>
      </thead>
      <tbody>
        {visits.map((v) => (
          <tr key={v.id}>
            <td>{fmtDate(v.visitedAt.slice(0, 10), locale)}</td>
            <td>{v.visitorName}</td>
            <td><Badge tone={v.visitType === 'mortality_investigation' || v.visitType === 'water_incident' ? 'warn' : 'info'}>
              {t(locale, `aqua.health.type.${v.visitType}`)}
            </Badge></td>
            <td>{cohortLabel(v.cohortId)}</td>
            <td>{v.treatmentWithdrawalDays == null ? '—' : fmtNum(v.treatmentWithdrawalDays, locale, 0)}</td>
            <td>{v.nonDiagnosticNotes ?? v.observations ?? '—'}</td>
          </tr>
        ))}
      </tbody>
    </TableCard>
  )
}

export default function AquaHealthVisitsSection({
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
  const [visits, setVisits] = useState<AquaHealthVisit[]>([])
  const [cohortId, setCohortId] = useState('')
  const [visitedAt, setVisitedAt] = useState(nowLocal())
  const [visitorName, setVisitorName] = useState('')
  const [visitType, setVisitType] = useState<AquaHealthVisitType>('routine_check')
  const [observations, setObservations] = useState('')
  const [nonDiagnosticNotes, setNonDiagnosticNotes] = useState('')
  const [recommendedActions, setRecommendedActions] = useState('')
  const [withdrawalDays, setWithdrawalDays] = useState('')
  const [saving, setSaving] = useState(false)
  const [localErr, setLocalErr] = useState('')

  useEffect(() => {
    if (!unitId && units.length > 0) setUnitId(units[0].id)
  }, [unitId, units])

  const load = useCallback(async () => {
    if (!unitId) return
    const rows = await api.aquaHealthVisits(farm.id, unitId)
    setVisits(rows)
  }, [farm.id, unitId])

  useEffect(() => {
    load().catch((e) => onError(errText(e)))
  }, [load, onError])

  if (units.length === 0) {
    return <EmptyState>{t(locale, 'aqua.noUnits')}</EmptyState>
  }

  const unitCohorts = cohorts.filter((c) => c.waterUnitId === unitId)

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!unitId || !visitorName.trim()) return
    setSaving(true)
    setLocalErr('')
    try {
      await api.addAquaHealthVisit(
        farm.id,
        unitId,
        {
          cohortId: cohortId || undefined,
          visitedAt: new Date(visitedAt).toISOString(),
          visitorName: visitorName.trim(),
          visitType,
          observations: observations.trim() || undefined,
          nonDiagnosticNotes: nonDiagnosticNotes.trim() || undefined,
          recommendedActions: recommendedActions.trim() || undefined,
          treatmentWithdrawalDays: optInt(withdrawalDays),
        },
        makeIdempotencyKey(),
      )
      setVisitorName('')
      setObservations('')
      setNonDiagnosticNotes('')
      setRecommendedActions('')
      setWithdrawalDays('')
      setCohortId('')
      setVisitedAt(nowLocal())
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
        <SectionHeader title={t(locale, 'aqua.health.title')} />
        <p className="muted mb-3 text-sm">{t(locale, 'aqua.health.hint')}</p>
        {localErr && <Notice tone="error">{localErr}</Notice>}
        <form className="grid gap-3 md:grid-cols-3" onSubmit={submit}>
          <label>
            {t(locale, 'aqua.health.waterUnit')}
            <select value={unitId} onChange={(e) => { setUnitId(e.target.value); setCohortId('') }}>
              {units.map((u) => <option key={u.id} value={u.id}>{u.code} · {u.name}</option>)}
            </select>
          </label>
          <label>
            {t(locale, 'aqua.health.cohort')}
            <select value={cohortId} onChange={(e) => setCohortId(e.target.value)}>
              <option value="">{t(locale, 'aqua.health.noneCohort')}</option>
              {unitCohorts.map((c) => <option key={c.id} value={c.id}>{c.code}</option>)}
            </select>
          </label>
          <label>
            {t(locale, 'aqua.health.visitedAt')}
            <input type="datetime-local" value={visitedAt} onChange={(e) => setVisitedAt(e.target.value)} required />
          </label>
          <label>
            {t(locale, 'aqua.health.visitor')}
            <input value={visitorName} onChange={(e) => setVisitorName(e.target.value)} maxLength={160} required />
          </label>
          <label>
            {t(locale, 'aqua.health.visitType')}
            <select value={visitType} onChange={(e) => setVisitType(e.target.value as AquaHealthVisitType)}>
              {VISIT_TYPES.map((vt) => <option key={vt} value={vt}>{t(locale, `aqua.health.type.${vt}`)}</option>)}
            </select>
          </label>
          <label>
            {t(locale, 'aqua.health.withdrawalDays')}
            <input type="number" min="0" max="3650" step="1" value={withdrawalDays} onChange={(e) => setWithdrawalDays(e.target.value)} />
          </label>
          <label className="md:col-span-3">
            {t(locale, 'aqua.health.observations')}
            <input value={observations} onChange={(e) => setObservations(e.target.value)} maxLength={2000} />
          </label>
          <label className="md:col-span-3">
            {t(locale, 'aqua.health.notes')}
            <input value={nonDiagnosticNotes} onChange={(e) => setNonDiagnosticNotes(e.target.value)} maxLength={2000} />
          </label>
          <label className="md:col-span-3">
            {t(locale, 'aqua.health.actions')}
            <input value={recommendedActions} onChange={(e) => setRecommendedActions(e.target.value)} maxLength={2000} />
          </label>
          <div>
            <Button variant="primary" type="submit" disabled={saving}>{t(locale, 'aqua.health.save')}</Button>
          </div>
        </form>
      </Card>

      <AquaHealthVisitsTable visits={visits} cohorts={cohorts} locale={locale} />
    </div>
  )
}
