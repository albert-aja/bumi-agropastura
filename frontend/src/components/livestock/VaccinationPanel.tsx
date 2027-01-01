import { useEffect, useState, type FormEvent } from 'react'
import { CircleDashed, Clock, HelpCircle, TriangleAlert } from 'lucide-react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { addDays, daysBetween } from '../../lib/dates'
import { fmtDate } from '../../lib/locale'
import { atLeast } from '../../lib/roles'
import type {
  AnimalGroup, Farm, LivestockAnimal, UnnamedShot, VaccinationDemandForecast, VaccinationDue, VaccinationDueRow, VaccinationDueState,
  VaccineSchedule,
} from '../../types/api'
import { Badge, Button, Card, EmptyState, KpiCard, Modal, Notice, PageHeader, SectionHeader, TableCard } from '../ui'
import { DISEASES, failure } from './vaccine'
import { NameShotForm, VaccinationForm, type ShotSelection } from './VaccinationForm'
import VaccinationHistory from './VaccinationHistory'
import VaccineSchedules from './VaccineSchedules'

type View = { name: 'list' } | { name: 'schedules' } | { name: 'record'; selection: ShotSelection | null } | { name: 'nameShot'; shot: UnnamedShot }

interface Data {
  due: VaccinationDue
  demand: VaccinationDemandForecast | null
  groups: AnimalGroup[]
  animals: LivestockAnimal[]
  unnamed: UnnamedShot[]
  schedules: VaccineSchedule[]
}

const TONE: Record<VaccinationDueState, string> = {
  OVERDUE: 'CRITICAL', DUE_SOON: 'WARNING', PARTLY_DONE: 'WARNING', UNKNOWN: 'flag', POSTPONED: 'INFO', UP_TO_DATE: 'OK',
}
const DONE: VaccinationDueState[] = ['UP_TO_DATE', 'POSTPONED']
const COUNTERS = [
  { state: 'OVERDUE', icon: TriangleAlert, tone: 'bad' },
  { state: 'DUE_SOON', icon: Clock, tone: 'warn' },
  { state: 'PARTLY_DONE', icon: CircleDashed, tone: 'warn' },
  { state: 'UNKNOWN', icon: HelpCircle, tone: undefined },
] as const

const rowKey = (row: VaccinationDueRow) => `${row.disease}:${row.animalId ?? row.groupId}`
/** Rows with the same value can be recorded in one go. */
const shotKey = (row: VaccinationDueRow) => `${row.groupId}:${row.disease}:${row.dose}`
const targetName = (row: VaccinationDueRow, locale: Locale) =>
  row.animalId ? `${row.tag ?? row.animalId} · ${row.groupName}` : t(locale, 'vaccine.untagged', { herd: row.groupName })

function details(row: VaccinationDueRow, asOf: string, locale: Locale): string[] {
  const lines: string[] = []
  if (row.state === 'OVERDUE' && row.dueOn) {
    const count = daysBetween(row.dueOn, asOf)
    lines.push(count === 1 ? t(locale, 'vaccine.dayLate') : t(locale, 'vaccine.daysLate', { count }))
  }
  if ((row.state === 'OVERDUE' || row.state === 'PARTLY_DONE') && row.covered != null && row.needed != null) {
    lines.push(t(locale, 'vaccine.heads', { covered: row.covered, needed: row.needed }))
  }
  if (row.missing) lines.push(t(locale, `vaccine.missing.${row.missing}`))
  if (row.postponedUntil) lines.push(t(locale, 'vaccine.until', { date: fmtDate(row.postponedUntil, locale) }))
  return lines
}

/** `refresh` goes up each time the tab is opened again; the panel stays mounted so an open shot form is kept. */
export default function VaccinationPanel({ farm, locale, refresh }: { farm: Farm; locale: Locale; refresh: number }) {
  const [view, setView] = useState<View>({ name: 'list' })
  const [data, setData] = useState<Data | null>(null)
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(true)
  const [revision, setRevision] = useState(0)
  const [saved, setSaved] = useState<{ recorded: boolean; expired: boolean; unsure: boolean } | null>(null)
  const [disease, setDisease] = useState('')
  const [herdId, setHerdId] = useState('')
  const [historyHerdId, setHistoryHerdId] = useState('')
  const [show, setShow] = useState<'action' | 'all'>('action')
  const [ticked, setTicked] = useState<string[]>([])
  const [postponing, setPostponing] = useState<VaccinationDueRow | null>(null)
  const canManage = atLeast(farm.role, 'supervisor')

  useEffect(() => {
    let current = true
    setLoading(true)
    setError('')
    Promise.all([
      api.vaccinationDue(farm.id),
      api.vaccinationDemandForecast(farm.id, 30).catch(() => null),
      api.animalGroups(farm.id), api.livestockAnimals(farm.id), api.unnamedShots(farm.id),
      api.vaccineSchedules(farm.id),
    ]).then(([due, demand, groups, animals, unnamed, schedules]) => {
      if (!current) return
      setData({ due, demand, groups, animals, unnamed, schedules })
      setTicked([])
    }).catch((e: unknown) => { if (current) setError(failure(e, locale)) })
      .finally(() => { if (current) setLoading(false) })
    return () => { current = false }
  }, [farm.id, revision, refresh])

  // rows of an old list must not be acted on
  const ready = data !== null && !loading && !error
  const reload = () => setRevision((n) => n + 1)
  // also after a cancel: a send without an answer may have been stored
  const backToList = () => { setView({ name: 'list' }); reload() }

  if (data && view.name === 'schedules') {
    return (
      <section className="page">
        <PageHeader title={t(locale, 'vaccine.heading')} actions={<Button onClick={backToList}>{t(locale, 'vaccine.back')}</Button>} />
        <VaccineSchedules farm={farm} locale={locale} today={data.due.asOf} />
      </section>
    )
  }
  if (data && (view.name === 'record' || view.name === 'nameShot')) {
    const shared = { farm, locale, today: data.due.asOf, groups: data.groups, animals: data.animals, schedules: data.schedules, onCancel: backToList }
    return (
      <section className="page">
        <PageHeader title={t(locale, 'vaccine.heading')} />
        {view.name === 'record'
          ? <VaccinationForm {...shared} rows={data.due.rows} selection={view.selection} onSaved={(shot, unsure) => {
              setSaved({ recorded: true, expired: shot.vaccineExpired, unsure })
              setHistoryHerdId(shot.groupId)
              backToList()
            }} onCheckHistory={(id) => {
              setSaved({ recorded: false, expired: false, unsure: true })
              setHistoryHerdId(id)
              backToList()
            }} />
          : <NameShotForm {...shared} shot={view.shot} onSaved={(shot) => {
              setSaved({ recorded: true, expired: false, unsure: false })
              setHistoryHerdId(shot.groupId)
              backToList()
            }} />}
      </section>
    )
  }

  const due = data?.due
  const rows = due?.rows ?? []
  const shown = rows.filter((row) => (!disease || row.disease === disease) && (!herdId || row.groupId === herdId)
    && (show === 'all' || !DONE.includes(row.state)))
  const selected = rows.filter((row) => ticked.includes(rowKey(row)))
  const anchorKey = selected[0] ? shotKey(selected[0]) : (shown[0] ? shotKey(shown[0]) : null)
  const selectableKeys = anchorKey ? shown.filter((row) => shotKey(row) === anchorKey).map(rowKey) : []
  const allSelectableTicked = selectableKeys.length > 0 && selectableKeys.every((k) => ticked.includes(k))
  const toggleSelectAll = () => setTicked(allSelectableTicked ? [] : selectableKeys)
  const withoutSchedule = DISEASES.filter((d) => (!disease || d === disease) && !due?.activeDiseases.includes(d))
  const filter = (change: () => void) => { change(); setTicked([]) }

  const record = () => {
    setSaved(null)
    const first = selected[0]
    setView({
      name: 'record',
      selection: first ? {
        groupId: first.groupId, disease: first.disease, dose: first.dose,
        animalIds: selected.flatMap((row) => row.animalId ? [row.animalId] : []),
        untagged: selected.some((row) => !row.animalId),
      } : null,
    })
  }
  const openSchedules = () => { setSaved(null); setView({ name: 'schedules' }) }

  return (
    <section className="page">
      <PageHeader title={t(locale, 'vaccine.heading')} description={due && t(locale, 'vaccine.asOf', { date: fmtDate(due.asOf, locale) })} actions={<>
        <Button variant="primary" disabled={!ready} onClick={record}>{t(locale, 'vaccine.record')}</Button>
        <Button disabled={!data} onClick={openSchedules}>{t(locale, 'vaccine.openSchedules')}</Button>
      </>} />
      {error && <Notice tone="error">{error} <Button disabled={loading} onClick={reload}>{t(locale, 'sensors.retry')}</Button></Notice>}
      {loading && <p role="status">{t(locale, 'ui.loading')}</p>}
      {saved?.recorded && <p role="status">{t(locale, 'vaccine.saved')}</p>}
      {saved?.expired && <Notice tone="warn">{t(locale, 'vaccine.savedExpired')}</Notice>}
      {saved?.unsure && <Notice tone="warn">{t(locale, 'vaccine.savedUnsure')}</Notice>}

      {due && (due.activeDiseases.length === 0 ? (
        <Card>
          <EmptyState>{t(locale, 'vaccine.noSchedule')}</EmptyState>
          <Button className="mt-3" onClick={openSchedules}>{t(locale, 'vaccine.openSchedules')}</Button>
        </Card>
      ) : <>
        <div className="kpi-grid">
          {COUNTERS.map(({ state, icon, tone }) => <KpiCard key={state} icon={icon} tone={tone}
            label={t(locale, `vaccine.state.${state}`)} value={rows.filter((row) => row.state === state).length} />)}
        </div>
        {data?.demand && data.demand.items.length > 0 && (
          <Card>
            <SectionHeader title={t(locale, 'vaccine.demand.title')} />
            <div className="flex flex-wrap gap-2">
              {data.demand.items.map((item) => {
                const isShort = item.shortfallDoses != null && item.shortfallDoses > 0
                const label = item.shortfallDoses == null
                  ? `${item.disease}: ${t(locale, 'vaccine.demand.required', { count: item.requiredDoses })} (${t(locale, 'vaccine.demand.unlinked')})`
                  : isShort
                    ? `${item.disease}: ${t(locale, 'vaccine.demand.required', { count: item.requiredDoses })} — ${t(locale, 'vaccine.demand.shortfall', { count: item.shortfallDoses })}`
                    : `${item.disease}: ${t(locale, 'vaccine.demand.required', { count: item.requiredDoses })} — ${t(locale, 'vaccine.demand.ok')}`
                return <Badge key={item.disease} tone={isShort ? 'WARNING' : item.shortfallDoses == null ? 'flag' : 'OK'}>{label}</Badge>
              })}
            </div>
          </Card>
        )}
        <Card>
          <SectionHeader title={t(locale, 'vaccine.dueList')} description={t(locale, 'vaccine.selectHelp')}
            actions={<div className="flex items-center gap-2">
              {selectableKeys.length > 0 && (
                <Button disabled={!ready} onClick={toggleSelectAll}>
                  {t(locale, allSelectableTicked ? 'vaccine.deselectAll' : 'vaccine.selectAll')}
                </Button>
              )}
              {selected.length > 0 && <span className="muted">{t(locale, 'vaccine.selected', { count: selected.length })}</span>}
            </div>} />
          <div className="filter-row mb-3">
            <label>{t(locale, 'vaccine.disease')}<select value={disease} onChange={(e) => filter(() => setDisease(e.target.value))}>
              <option value="">{t(locale, 'ui.all')}</option>
              {DISEASES.map((d) => <option key={d} value={d}>{t(locale, `vaccine.disease.${d}`)}</option>)}
            </select></label>
            <label>{t(locale, 'vaccine.herd')}<select value={herdId} onChange={(e) => filter(() => setHerdId(e.target.value))}>
              <option value="">{t(locale, 'ui.all')}</option>
              {data.groups.filter((g) => !g.closedOn).map((group) => <option key={group.id} value={group.id}>{group.code} · {group.name}</option>)}
            </select></label>
            <label>{t(locale, 'vaccine.show')}<select value={show} onChange={(e) => filter(() => setShow(e.target.value as 'action' | 'all'))}>
              <option value="action">{t(locale, 'vaccine.show.action')}</option>
              <option value="all">{t(locale, 'ui.all')}</option>
            </select></label>
          </div>
          {withoutSchedule.map((d) => <Notice key={d} tone="warn">{t(locale, 'vaccine.noScheduleFor', { disease: d })}</Notice>)}
          {shown.length === 0 ? (disease && withoutSchedule.length > 0 ? null : <EmptyState>{t(locale,
            rows.length === 0 ? 'vaccine.noAnimals'
              : show === 'action' && rows.some((row) => (!disease || row.disease === disease) && (!herdId || row.groupId === herdId))
                ? 'vaccine.noneNeedAction' : 'vaccine.noneMatch')}</EmptyState>) : (
            <TableCard>
              <thead><tr>
                <th>{t(locale, 'vaccine.select')}</th><th>{t(locale, 'vaccine.disease')}</th><th>{t(locale, 'vaccine.target')}</th>
                <th>{t(locale, 'vaccine.dose')}</th><th>{t(locale, 'vaccine.dueOn')}</th><th>{t(locale, 'vaccine.state')}</th>
                {canManage && <th>{t(locale, 'vaccine.actions')}</th>}
              </tr></thead>
              <tbody>{shown.map((row) => {
                const key = rowKey(row)
                const target = targetName(row, locale)
                return <tr key={key} className={ticked.includes(key) ? 'sel' : undefined}>
                  <td><input type="checkbox" aria-label={t(locale, 'vaccine.selectRow', { target, disease: row.disease })}
                    checked={ticked.includes(key)} disabled={!ready || (selected.length > 0 && shotKey(row) !== shotKey(selected[0]))}
                    onChange={(e) => setTicked((old) => e.target.checked ? [...old, key] : old.filter((k) => k !== key))} /></td>
                  <td>{row.disease}</td><td>{target}</td>
                  <td>{row.dose ? t(locale, `vaccine.dose.${row.dose}`) : '—'}</td>
                  <td>{fmtDate(row.dueOn, locale)}</td>
                  <td><Badge tone={TONE[row.state]}>{t(locale, `vaccine.state.${row.state}`)}</Badge>
                    {details(row, due.asOf, locale).map((line) => <div key={line}>{line}</div>)}</td>
                  {canManage && <td>{row.state !== 'UP_TO_DATE' &&
                    <Button disabled={!ready} onClick={() => setPostponing(row)}>{t(locale, 'vaccine.postpone')}</Button>}</td>}
                </tr>
              })}</tbody>
            </TableCard>
          )}
        </Card>
      </>)}

      {data && data.unnamed.length > 0 && <Card>
        <SectionHeader title={t(locale, 'vaccine.old')} description={t(locale, 'vaccine.oldHelp')} />
        <TableCard>
          <thead><tr>
            <th>{t(locale, 'vaccine.form.givenOn')}</th><th>{t(locale, 'vaccine.herd')}</th><th>{t(locale, 'vaccine.disease')}</th>
            <th>{t(locale, 'vaccine.vaccine')}</th><th>{t(locale, 'crop.note')}</th>
            {canManage && <th>{t(locale, 'vaccine.actions')}</th>}
          </tr></thead>
          <tbody>{data.unnamed.map((shot) => <tr key={shot.eventId}>
            <td>{fmtDate(shot.givenOn, locale)}</td><td>{data.groups.find((group) => group.id === shot.groupId)?.name ?? shot.groupId}</td>
            <td><Badge>{t(locale, 'vaccine.diseaseUnknown')}</Badge></td><td>{shot.item || '—'}</td><td>{shot.note || '—'}</td>
            {canManage && <td><Button disabled={!ready} onClick={() => { setSaved(null); setView({ name: 'nameShot', shot }) }}>{t(locale, 'vaccine.nameIt')}</Button></td>}
          </tr>)}</tbody>
        </TableCard>
      </Card>}

      {data && <VaccinationHistory farm={farm} locale={locale} groups={data.groups} animals={data.animals} canManage={canManage}
        revision={revision + refresh} herdId={historyHerdId} onHerd={setHistoryHerdId} onChanged={() => { setSaved(null); reload() }} />}

      {data && postponing && <PostponeModal farm={farm} locale={locale} row={postponing} today={data.due.asOf} onClose={() => setPostponing(null)}
        onSaved={() => { setPostponing(null); setSaved(null); reload() }} />}
    </section>
  )
}

function PostponeModal({ farm, locale, row, today, onClose, onSaved }: {
  farm: Farm; locale: Locale; row: VaccinationDueRow; today: string; onClose: () => void; onSaved: () => void
}) {
  const [untilOn, setUntilOn] = useState('')
  const [reason, setReason] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    if (!reason.trim()) { setReason(''); return }
    setBusy(true)
    setError('')
    try {
      await api.postponeVaccination(farm.id, {
        disease: row.disease,
        groupId: row.animalId ? null : row.groupId,
        animalId: row.animalId,
        untilOn,
        reason: reason.trim(),
      })
      onSaved()
    } catch (e) {
      setError(failure(e, locale))
      setBusy(false)
    }
  }

  return (
    <Modal title={t(locale, 'vaccine.postponeFor', { disease: row.disease, target: targetName(row, locale) })} onClose={onClose} closeLabel={t(locale, 'ui.cancel')}>
      <form className="grid gap-3" style={{ gridTemplateColumns: 'minmax(0, 1fr)' }} onSubmit={(e) => void submit(e)}>
        <label>{t(locale, 'vaccine.postponeUntil')}<input type="date" required min={addDays(today, 1)} value={untilOn} onChange={(e) => setUntilOn(e.target.value)} /></label>
        <label>{t(locale, 'vaccine.postponeReason')}<input required maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} /></label>
        {error && <Notice tone="error">{error}</Notice>}
        <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'vaccine.postpone')}</Button>
      </form>
    </Modal>
  )
}
