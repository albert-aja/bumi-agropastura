import { useState, type FormEvent } from 'react'
import { api, ApiError } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { endOfFarmDay, farmLocalDate } from '../../lib/dates'
import { fmtDate } from '../../lib/locale'
import type {
  AnimalGroup, Farm, LivestockAnimal, UnnamedShot, Vaccination, VaccinationDueRow, VaccineDisease, VaccineDose,
  VaccineSchedule,
} from '../../types/api'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader } from '../ui'
import { DISEASES, DISEASE_SPECIES, dosesOn, failure } from './vaccine'

/** What the ticked due rows have in common. `untagged`: the herd's untagged row is one of them. */
export interface ShotSelection {
  groupId: string
  disease: VaccineDisease
  dose: VaccineDose | null
  animalIds: string[]
  untagged: boolean
}

interface Props {
  farm: Farm
  locale: Locale
  /** the farm's day, from the server */
  today: string
  groups: AnimalGroup[]
  animals: LivestockAnimal[]
  schedules: VaccineSchedule[]
  onCancel: () => void
}

const diseasesFor = (group: AnimalGroup | undefined) =>
  group ? DISEASES.filter((disease) => DISEASE_SPECIES[disease].includes(group.species)) : []

/**
 * Animals to choose from. The app does not know where an animal stood on an earlier day, so those that left the farm
 * and those now in another herd of the same species are offered apart; the server refuses a wrong one.
 */
function choicesFor(herd: AnimalGroup | undefined, groups: AnimalGroup[], animals: LivestockAnimal[]) {
  const own = animals.filter((animal) => animal.groupId === herd?.id)
  const sameSpecies = groups.filter((group) => group.id !== herd?.id && group.species === herd?.species).map((group) => group.id)
  return {
    here: own.filter((animal) => animal.status === 'active'),
    left: own.filter((animal) => animal.status !== 'active'),
    elsewhere: animals.filter((animal) => sameSpecies.includes(animal.groupId)),
  }
}

/** A shot is recorded once: `id` is made when the form opens and every retry sends the same one. */
export function VaccinationForm({ farm, locale, today, groups, animals, schedules, rows, selection, onCancel, onSaved, onCheckHistory }: Props & {
  rows: VaccinationDueRow[]; selection: ShotSelection | null; onSaved: (shot: Vaccination, unsure: boolean) => void
  onCheckHistory: (groupId: string) => void
}) {
  const [id] = useState(() => crypto.randomUUID())
  const [openedAt] = useState(() => new Date())
  const herds = groups.filter((group) => diseasesFor(group).length > 0)
  const [groupId, setGroupId] = useState(selection?.groupId ?? herds[0]?.id ?? '')
  const [chosenDisease, setChosenDisease] = useState<VaccineDisease>(selection?.disease ?? 'PMK')
  // null: not chosen here, so it follows the due list
  const [chosenDose, setChosenDose] = useState<VaccineDose | '' | null>(selection?.dose ?? null)
  const [ticked, setTicked] = useState<string[]>(selection?.animalIds ?? [])
  const [untagged, setUntagged] = useState('')
  const [values, setValues] = useState({ vaccine: '', batchNo: '', expiresOn: '', givenOn: today, givenBy: '', note: '' })
  // null: not changed here, so it follows the schedule
  const [waiting, setWaiting] = useState<string | null>(null)
  const [elsewhere, setElsewhere] = useState(false)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  // what a send without an answer contained; the server may have stored that one
  const [unanswered, setUnanswered] = useState<{ sent: string; groupId: string } | null>(null)
  const [conflict, setConflict] = useState(false)

  const herd = herds.find((group) => group.id === groupId)
  const diseases = diseasesFor(herd)
  const disease = diseases.includes(chosenDisease) ? chosenDisease : diseases[0]
  const schedule = schedules.find((s) => s.disease === disease)
  const choices = choicesFor(herd, groups, animals)
  const animalIds = [...choices.here, ...choices.left, ...choices.elsewhere]
    .filter((animal) => ticked.includes(animal.id)).map((animal) => animal.id)
  const heads = Number(untagged || 0)

  // the next dose per the due list, only when all chosen heads agree
  const chosenRows = rows.filter((row) => row.disease === disease
    && (row.animalId ? animalIds.includes(row.animalId) : row.groupId === groupId && heads > 0))
  const nextDoses = new Set(chosenRows.map((row) => row.dose))
  const suggested = nextDoses.size === 1 ? [...nextDoses][0] ?? '' : ''
  const doses = dosesOn(schedule, values.givenOn)
  const wanted = chosenDose ?? suggested
  const dose = wanted && doses.includes(wanted) ? wanted : ''

  const otherDose = dose ? chosenRows.filter((row) => row.dose && row.dose !== dose).map((row) =>
    `${row.tag ?? t(locale, 'vaccine.untagged', { herd: row.groupName })} (${t(locale, `vaccine.dose.${row.dose}`)})`) : []

  const scheduledWait = schedule?.active && schedule.withdrawalDays != null ? String(schedule.withdrawalDays) : ''
  const waitingDays = elsewhere ? '' : waiting ?? scheduledWait

  const set = (key: keyof typeof values, value: string) => setValues((old) => ({ ...old, [key]: value }))
  const changeHerd = (next: string) => {
    setGroupId(next)
    setTicked([])
    setUntagged('')
    setChosenDose(null)
    // the waiting days belong to the disease, which changes when the new herd cannot have this one
    const possible = diseasesFor(herds.find((group) => group.id === next))
    if (disease && !possible.includes(disease)) changeDisease(possible[0])
  }
  const changeDisease = (next: VaccineDisease) => { setChosenDisease(next); setChosenDose(null); setWaiting(null) }

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    if (!disease || !dose) return
    if (!values.vaccine.trim()) { setError(t(locale, 'vaccine.form.needVaccine')); return }
    if (animalIds.length === 0 && heads === 0) { setError(t(locale, 'vaccine.form.needHeads')); return }
    const body = {
      id,
      groupId,
      disease,
      dose,
      vaccine: values.vaccine.trim(),
      batchNo: values.batchNo.trim() || null,
      vaccineExpiresOn: values.expiresOn || null,
      // the hour of an earlier day is not asked; its end keeps the meat waiting period on the long side
      givenAt: farmLocalDate(farm.timezone, openedAt) === values.givenOn
        ? openedAt.toISOString() : endOfFarmDay(values.givenOn, farm.timezone),
      givenBy: values.givenBy.trim() || null,
      withdrawalDays: waitingDays === '' ? null : Number(waitingDays),
      elsewhere,
      animalIds,
      untaggedHeads: heads,
      note: values.note.trim() || null,
    }
    const sent = JSON.stringify(body)
    setBusy(true)
    setError('')
    setConflict(false)
    try {
      const shot = await api.recordVaccination(farm.id, body)
      onSaved(shot, unanswered !== null && unanswered.sent !== sent)
    } catch (e) {
      const refused = e instanceof ApiError && e.status >= 400 && e.status < 500 && e.status !== 408
      if (!refused) setUnanswered((first) => first ?? { sent, groupId })
      setConflict(e instanceof ApiError && e.status === 409)
      setError(failure(e, locale))
      setBusy(false)
    }
  }

  return (
    <Card>
      <SectionHeader title={t(locale, 'vaccine.record')} actions={<Button disabled={busy} onClick={onCancel}>{t(locale, 'ui.cancel')}</Button>} />
      {herds.length === 0 ? <EmptyState>{t(locale, 'vaccine.form.noHerds')}</EmptyState> : (
        <form className="form-grid" onSubmit={(e) => void submit(e)}>
          <label>{t(locale, 'vaccine.herd')}<select value={groupId} onChange={(e) => changeHerd(e.target.value)}>
            {herds.map((group) => <option key={group.id} value={group.id}>{group.code} · {group.name}</option>)}
          </select></label>
          <DiseaseSelect locale={locale} diseases={diseases} value={disease} onChange={changeDisease} />
          <DoseSelect locale={locale} doses={doses} value={dose} onChange={setChosenDose} />
          <label>{t(locale, 'vaccine.form.givenOn')}<input type="date" required max={today} value={values.givenOn} onChange={(e) => set('givenOn', e.target.value)} /></label>
          <label>{t(locale, 'vaccine.form.vaccine')}<input required maxLength={200} value={values.vaccine} onChange={(e) => set('vaccine', e.target.value)} /></label>
          <label>{t(locale, 'vaccine.form.batch')}<input maxLength={100} value={values.batchNo} onChange={(e) => set('batchNo', e.target.value)} /></label>
          <label>{t(locale, 'vaccine.form.expires')}<input type="date" value={values.expiresOn} onChange={(e) => set('expiresOn', e.target.value)} /></label>
          <label>{t(locale, 'vaccine.form.givenBy')}<input maxLength={120} value={values.givenBy} onChange={(e) => set('givenBy', e.target.value)} /></label>
          <label>{t(locale, 'vaccine.form.withdrawal')}<input type="number" min={0} max={3650} step={1} disabled={elsewhere} value={waitingDays} onChange={(e) => setWaiting(e.target.value)} /></label>
          <label>{t(locale, 'ui.note')}<input maxLength={2000} value={values.note} onChange={(e) => set('note', e.target.value)} /></label>
          <div className="col-span-full">
            <label className="map-inline-check">
              <input type="checkbox" checked={elsewhere} onChange={(e) => setElsewhere(e.target.checked)} />
              {t(locale, 'vaccine.form.elsewhere')}
            </label>
            {elsewhere && <p className="muted">{t(locale, 'vaccine.form.elsewhereHelp')}</p>}
          </div>
          <HeadsFields locale={locale} herd={herd} groups={groups} choices={choices} ticked={ticked} onTicked={setTicked}
            untagged={untagged} onUntagged={setUntagged}
            untaggedRequired={!!selection?.untagged && selection.groupId === groupId && selection.disease === disease} />
          {otherDose.length > 0 && <div className="col-span-full"><Notice tone="warn">{t(locale, 'vaccine.form.otherDose', { animals: otherDose.join(', ') })}</Notice></div>}
          {Number(waitingDays) > 0 && <div className="col-span-full"><Notice tone="warn">{t(locale, 'vaccine.form.holdWarning', { days: waitingDays })}</Notice></div>}
          {error && <div className="col-span-full"><Notice tone="error">{error}</Notice></div>}
          {conflict && unanswered && <div className="col-span-full"><Notice tone="warn">
            {t(locale, 'vaccine.form.maybeSaved', { herd: groups.find((group) => group.id === unanswered.groupId)?.name ?? '—' })}{' '}
            <Button disabled={busy} onClick={() => onCheckHistory(unanswered.groupId)}>{t(locale, 'vaccine.form.checkHistory')}</Button>
          </Notice></div>}
          <Button type="submit" variant="primary" disabled={busy}>{t(locale, busy ? 'common.saving' : 'ui.save')}</Button>
        </form>
      )}
    </Card>
  )
}

/** Adds the disease, dose and heads to a shot from before those were recorded. */
export function NameShotForm({ farm, locale, groups, animals, schedules, shot, onCancel, onSaved }: Omit<Props, 'today'> & {
  shot: UnnamedShot; onSaved: (shot: Vaccination) => void
}) {
  const herd = groups.find((group) => group.id === shot.groupId)
  const diseases = diseasesFor(herd)
  const [disease, setDisease] = useState<VaccineDisease | ''>('')
  const [dose, setDose] = useState<VaccineDose | ''>('')
  const [ticked, setTicked] = useState<string[]>([])
  const [untagged, setUntagged] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const doses = dosesOn(schedules.find((s) => s.disease === disease), shot.givenOn)
  const choices = choicesFor(herd, groups, animals)

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    if (!disease || !dose) return
    if (ticked.length === 0 && Number(untagged || 0) === 0) { setError(t(locale, 'vaccine.form.needHeads')); return }
    setBusy(true)
    setError('')
    try {
      onSaved(await api.nameOldShot(farm.id, shot.eventId, { disease, dose, animalIds: ticked, untaggedHeads: Number(untagged || 0) }))
    } catch (e) {
      setError(failure(e, locale))
      setBusy(false)
    }
  }

  return (
    <Card>
      <SectionHeader title={t(locale, 'vaccine.nameHeading')}
        description={[fmtDate(shot.givenOn, locale), herd?.name, shot.item, shot.note].filter(Boolean).join(' · ')}
        actions={<Button disabled={busy} onClick={onCancel}>{t(locale, 'ui.cancel')}</Button>} />
      {diseases.length === 0 ? <EmptyState>{t(locale, 'vaccine.form.noHerds')}</EmptyState> : (
        <form className="form-grid" onSubmit={(e) => void submit(e)}>
          <DiseaseSelect locale={locale} diseases={diseases} value={disease} onChange={(next) => { setDisease(next); setDose('') }} />
          <DoseSelect locale={locale} doses={doses} value={dose} onChange={setDose} />
          <HeadsFields locale={locale} herd={herd} groups={groups} choices={choices} ticked={ticked} onTicked={setTicked}
            untagged={untagged} onUntagged={setUntagged} />
          {error && <div className="col-span-full"><Notice tone="error">{error}</Notice></div>}
          <Button type="submit" variant="primary" disabled={busy}>{t(locale, busy ? 'common.saving' : 'ui.save')}</Button>
        </form>
      )}
    </Card>
  )
}

function DiseaseSelect({ locale, diseases, value, onChange }: {
  locale: Locale; diseases: VaccineDisease[]; value: VaccineDisease | ''; onChange: (disease: VaccineDisease) => void
}) {
  return (
    <label>{t(locale, 'vaccine.disease')}<select required value={value} onChange={(e) => onChange(e.target.value as VaccineDisease)}>
      {value === '' && <option value="">{t(locale, 'common.select')}</option>}
      {diseases.map((disease) => <option key={disease} value={disease}>{t(locale, `vaccine.disease.${disease}`)}</option>)}
    </select></label>
  )
}

function DoseSelect({ locale, doses, value, onChange }: {
  locale: Locale; doses: VaccineDose[]; value: VaccineDose | ''; onChange: (dose: VaccineDose | '') => void
}) {
  return (
    <label>{t(locale, 'vaccine.dose')}<select required value={value} onChange={(e) => onChange(e.target.value as VaccineDose | '')}>
      <option value="">{t(locale, 'common.select')}</option>
      {doses.map((dose) => <option key={dose} value={dose}>{t(locale, `vaccine.dose.${dose}`)}</option>)}
    </select></label>
  )
}

function HeadsFields({ locale, herd, groups, choices, ticked, onTicked, untagged, onUntagged, untaggedRequired = false }: {
  locale: Locale; herd: AnimalGroup | undefined; groups: AnimalGroup[]; choices: ReturnType<typeof choicesFor>
  ticked: string[]; onTicked: (ids: string[]) => void; untagged: string; onUntagged: (heads: string) => void
  untaggedRequired?: boolean
}) {
  const box = (animal: LivestockAnimal, place?: string) => (
    <label key={animal.id} className="map-inline-check">
      <input type="checkbox" checked={ticked.includes(animal.id)} onChange={(e) =>
        onTicked(e.target.checked ? [...ticked, animal.id] : ticked.filter((id) => id !== animal.id))} />
      {place ? `${animal.tag} · ${place}` : animal.tag}
      {animal.status !== 'active' && <Badge>{t(locale, `livestock.status.${animal.status}`)}</Badge>}
    </label>
  )
  // closed at first, so these are not ticked by accident; the count shows ticks inside a closed group
  const apart = (title: string, help: string, animals: LivestockAnimal[], place?: (animal: LivestockAnimal) => string | undefined) =>
    animals.length > 0 && (
      <details className="col-span-full">
        <summary>{t(locale, title)} ({t(locale, 'vaccine.selected', { count: animals.filter((animal) => ticked.includes(animal.id)).length })})</summary>
        <fieldset className="form-line m-0 mt-2 min-w-0">
          <legend>{t(locale, title)}</legend>
          <p className="muted col-span-full">{t(locale, help)}</p>
          {animals.map((animal) => box(animal, place?.(animal)))}
        </fieldset>
      </details>
    )
  return (
    <>
      <fieldset className="form-line m-0 min-w-0">
        <legend>{t(locale, 'vaccine.form.tagged')}</legend>
        {choices.here.length === 0 && <p className="muted col-span-full">{t(locale, 'vaccine.form.noTagged')}</p>}
        {choices.here.map((animal) => box(animal))}
      </fieldset>
      {apart('vaccine.form.left', 'vaccine.form.leftHelp', choices.left)}
      {apart('vaccine.form.otherHerd', 'vaccine.form.otherHerdHelp', choices.elsewhere,
        (animal) => groups.find((group) => group.id === animal.groupId)?.name)}
      {/* no maximum: the server counts the heads of the day the shot was given */}
      <label>{t(locale, 'vaccine.form.untagged')}
        <input type="number" min={0} step={1} required={untaggedRequired} value={untagged} onChange={(e) => onUntagged(e.target.value)} />
        <span>{t(locale, 'vaccine.form.untaggedNow', { count: Math.max(0, (herd?.headCount ?? 0) - choices.here.length) })}</span>
      </label>
    </>
  )
}
