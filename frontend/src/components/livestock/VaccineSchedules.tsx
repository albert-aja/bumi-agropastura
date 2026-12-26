import { useEffect, useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtDate } from '../../lib/locale'
import { atLeast } from '../../lib/roles'
import type { Farm, VaccineSchedule, VaccineScheduleRequest } from '../../types/api'
import { Badge, Button, Card, Notice, SectionHeader } from '../ui'
import { DISEASE_SPECIES, failure } from './vaccine'

const text = (value: number | null) => value == null ? '' : String(value)
const optional = (value: string) => value.trim() === '' ? null : Number(value)

/** One card per disease. `today` is the farm's day. */
export default function VaccineSchedules({ farm, locale, today }: {
  farm: Farm; locale: Locale; today: string
}) {
  const [schedules, setSchedules] = useState<VaccineSchedule[]>([])
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(true)
  const [saved, setSaved] = useState(false)
  const [revision, setRevision] = useState(0)

  useEffect(() => {
    let current = true
    setLoading(true)
    setError('')
    api.vaccineSchedules(farm.id).then((rows) => { if (current) setSchedules(rows) })
      .catch((e: unknown) => { if (current) setError(failure(e, locale)) })
      .finally(() => { if (current) setLoading(false) })
    return () => { current = false }
  }, [farm.id, revision])

  const save = async (body: VaccineScheduleRequest) => {
    setSaved(false)
    await api.saveVaccineSchedule(farm.id, body)
    setSaved(true)
    setRevision((n) => n + 1)
  }

  return (
    <>
      <SectionHeader title={t(locale, 'vaccine.schedules')} description={t(locale, 'vaccine.schedulesHelp')} />
      {error && <Notice tone="error">{error} <Button disabled={loading} onClick={() => setRevision((n) => n + 1)}>{t(locale, 'sensors.retry')}</Button></Notice>}
      {loading && <p role="status">{t(locale, 'ui.loading')}</p>}
      {saved && !loading && <p role="status">{t(locale, 'ui.done')}</p>}
      {schedules.map((schedule) => (
        <ScheduleCard key={`${schedule.disease}:${schedule.id ?? 'draft'}`} schedule={schedule} locale={locale} today={today}
          canEdit={atLeast(farm.role, 'manager')} onSave={save} />
      ))}
    </>
  )
}

function ScheduleCard({ schedule, locale, today, canEdit, onSave }: {
  schedule: VaccineSchedule; locale: Locale; today: string; canEdit: boolean; onSave: (body: VaccineScheduleRequest) => Promise<void>
}) {
  const { disease } = schedule
  const [species, setSpecies] = useState(schedule.species)
  const [values, setValues] = useState({
    firstAge: text(schedule.firstAgeDays),
    firstAgeDam: text(schedule.firstAgeDamDays),
    dose2Gap: text(schedule.dose2GapDays),
    repeat: text(schedule.repeatDays),
    withdrawal: text(schedule.withdrawalDays),
    vetName: schedule.vetName ?? '',
    // never filled in: a new version needs the vet's word again
    confirmedOn: '',
    validFrom: today,
  })
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  const send = async (body: VaccineScheduleRequest) => {
    setBusy(true)
    setError('')
    try {
      await onSave(body)
      // the vet's word was for this version only
      setValues((old) => ({ ...old, confirmedOn: '' }))
    } catch (e) { setError(failure(e, locale)) } finally { setBusy(false) }
  }

  const turnOn = (event: FormEvent) => {
    event.preventDefault()
    if (species.length === 0) { setError(t(locale, 'vaccine.schedule.needSpecies')); return }
    // a blank age must not reach the server as 0, which means any age
    if ([values.firstAge, values.firstAgeDam, values.repeat].some((v) => v.trim() === '')) {
      setError(t(locale, 'vaccine.schedule.needNumbers'))
      return
    }
    if (!values.vetName.trim() || !values.confirmedOn) { setError(t(locale, 'vaccine.schedule.needVet')); return }
    void send({
      disease,
      active: true,
      species,
      firstAgeDays: Number(values.firstAge),
      firstAgeDamDays: Number(values.firstAgeDam),
      dose2GapDays: optional(values.dose2Gap),
      repeatDays: Number(values.repeat),
      withdrawalDays: optional(values.withdrawal),
      vetName: values.vetName.trim(),
      confirmedOn: values.confirmedOn,
      validFrom: values.validFrom,
    })
  }

  const turnOff = () => {
    if (!window.confirm(t(locale, 'vaccine.schedule.confirmOff', { disease }))) return
    void send({ disease, active: false })
  }

  const field = (key: keyof typeof values, label: string, props: Record<string, string | number | boolean>) => (
    <label>{t(locale, `vaccine.schedule.${label}`)}
      <input disabled={!canEdit} value={values[key]} onChange={(e) => setValues((old) => ({ ...old, [key]: e.target.value }))} {...props} />
    </label>
  )
  const days = { type: 'number', step: 1, max: 36500 }

  return (
    <Card>
      <SectionHeader title={t(locale, `vaccine.disease.${disease}`)} actions={schedule.draft
        ? <Badge tone="WARNING">{t(locale, 'vaccine.schedule.draft')}</Badge>
        : <Badge tone={schedule.active ? 'OK' : 'flag'}>{t(locale, schedule.active ? 'vaccine.schedule.on' : 'vaccine.schedule.off')}</Badge>} />
      {schedule.draft ? (
        <p className="muted">{t(locale, `vaccine.schedule.source.${disease}`)} <strong>{t(locale, 'vaccine.schedule.confirmVet')}</strong></p>
      ) : (
        <p className="muted">
          {t(locale, schedule.active ? 'vaccine.schedule.since' : 'vaccine.schedule.offSince', { date: fmtDate(schedule.validFrom, locale) })}
          {' '}{t(locale, 'vaccine.schedule.confirmed', { vet: schedule.vetName ?? '—', date: fmtDate(schedule.confirmedOn, locale) })}
        </p>
      )}
      {schedule.upcomingFrom && <p><strong>{t(locale, 'vaccine.schedule.upcoming', { date: fmtDate(schedule.upcomingFrom, locale) })}</strong></p>}
      {error && <Notice tone="error">{error}</Notice>}
      <form className="form-grid mt-3" onSubmit={turnOn}>
        <fieldset className="form-line m-0 min-w-0">
          <legend>{t(locale, 'vaccine.schedule.species')}</legend>
          {DISEASE_SPECIES[disease].map((name) => <label key={name} className="map-inline-check">
            <input type="checkbox" disabled={!canEdit} checked={species.includes(name)} onChange={(e) => setSpecies((old) =>
              e.target.checked ? [...old, name] : old.filter((s) => s !== name))} />
            {t(locale, `vaccine.species.${name}`)}
          </label>)}
        </fieldset>
        {field('firstAge', 'firstAge', { ...days, min: 0, required: true })}
        {field('firstAgeDam', 'firstAgeDam', { ...days, min: 0, required: true })}
        {field('dose2Gap', 'dose2Gap', { ...days, min: 1 })}
        {field('repeat', 'repeat', { ...days, min: 1, required: true })}
        {field('withdrawal', 'withdrawal', { ...days, min: 0, max: 3650 })}
        {canEdit && <>
          {field('vetName', 'vetName', { required: true, maxLength: 120 })}
          {field('confirmedOn', 'confirmedOn', { type: 'date', required: true, max: today })}
          {field('validFrom', 'validFrom', { type: 'date', required: true })}
          <div className="col-span-full flex flex-wrap gap-2">
            <Button type="submit" variant="primary" disabled={busy}>
              {t(locale, schedule.active ? 'vaccine.schedule.saveVersion' : 'vaccine.schedule.turnOn')}
            </Button>
            {(schedule.active || schedule.upcomingFrom) && <Button disabled={busy} onClick={turnOff}>{t(locale, 'vaccine.schedule.turnOff')}</Button>}
          </div>
        </>}
      </form>
    </Card>
  )
}
