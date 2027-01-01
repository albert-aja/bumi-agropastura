import { useEffect, useState, type FormEvent, type ReactNode } from 'react'
import { api } from '../api/client'
import { farmLocalDate } from '../lib/dates'
import { fmtDate, fmtNum } from '../lib/locale'
import { atLeast } from '../lib/roles'
import { t, type Locale } from '../i18n'
import type {
  AnimalGroup, Farm, HerdPerformance, InvItem, LivestockAnimal, LivestockBlock,
  BreedingEvent, LivestockGrazing, LivestockMating, Ration, Vaccination,
} from '../types/api'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, TableCard } from './ui'
import { useToast } from './ui/Toast'
import UnsettledFeedings from './livestock/UnsettledFeedings'
import FeedNutrients from './livestock/FeedNutrients'
import FeedMill from './livestock/FeedMill'
import SickCareCasesSection from './livestock/SickCareCasesSection'
import MotherBadges from './livestock/MotherBadges'
import { makeIdempotencyKey } from '../lib/wizard'

/** Whole days from one yyyy-mm-dd date to another (negative when 	o is earlier). */
const daysBetween = (from: string, to: string) => Math.round((Date.parse(to) - Date.parse(from)) / 86_400_000)

const failure = (error: unknown) => error instanceof Error ? error.message : String(error)

export default function LivestockOperations({ farm, locale }: { farm: Farm; locale: Locale }) {
  const toast = useToast()
  const [birthEvents, setBirthEvents] = useState<Array<{ id: string; label: string }>>([])
  const [groups, setGroups] = useState<AnimalGroup[]>([])
  const [animals, setAnimals] = useState<LivestockAnimal[]>([])
  const [blocks, setBlocks] = useState<LivestockBlock[]>([])
  const [matings, setMatings] = useState<LivestockMating[]>([])
  const [calendar, setCalendar] = useState<BreedingEvent[]>([])
  const [grazing, setGrazing] = useState<LivestockGrazing[]>([])
  const [items, setItems] = useState<InvItem[]>([])
  const [ration, setRation] = useState<Ration[]>([])
  const [performance, setPerformance] = useState<HerdPerformance | null>(null)
  const [groupId, setGroupId] = useState('')
  const [shots, setShots] = useState<Vaccination[] | null>(null)
  const [shotsError, setShotsError] = useState('')
  const [shotsReload, setShotsReload] = useState(0)
  const [tickedShots, setTickedShots] = useState<string[]>([])
  const [form, setForm] = useState<Record<string, string>>({})
  const [error, setError] = useState('')
  const [feedNote, setFeedNote] = useState('')
  const [feedCustom, setFeedCustom] = useState(false)
  const [itemsError, setItemsError] = useState('')
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState(false)
  const [revision, setRevision] = useState(0)
  const [headEventIdemp, setHeadEventIdemp] = useState<{ body: string; key: string }>({ body: '', key: '' })
  const [birthIdemp, setBirthIdemp] = useState<{ body: string; key: string }>({ body: '', key: '' })
  const [checkIdemp, setCheckIdemp] = useState<{ body: string; key: string }>({ body: '', key: '' })
  const canManage = atLeast(farm.role, 'supervisor')
  // field operators see the badges only
  const canCheckPregnancy = canManage || farm.role === 'vet'
  const today = farmLocalDate(farm.timezone)
  const value = (key: string, fallback = '') => form[key] ?? fallback
  const setValue = (key: string, next: string) => setForm((old) => ({ ...old, [key]: next }))

  useEffect(() => {
    let current = true
    setLoading(true)
    setError('')
    Promise.all([
      api.animalGroups(farm.id),
      api.livestockAnimals(farm.id),
      api.livestockBlocks(farm.id),
      api.livestockMatings(farm.id),
      api.livestockGrazing(farm.id),
      api.breedingCalendar(farm.id),
    ]).then(([herds, registered, paddocks, breeding, visits, dates]) => {
      if (!current) return
      setGroups(herds)
      setAnimals(registered)
      setBlocks(paddocks)
      setMatings(breeding)
      setGrazing(visits)
      setCalendar(dates)
      setGroupId((previous) => herds.some((group) => group.id === previous) ? previous : herds[0]?.id ?? '')
    }).catch((e: unknown) => { if (current) setError(failure(e)) })
      .finally(() => { if (current) setLoading(false) })
    return () => { current = false }
  }, [farm.id, revision])

  useEffect(() => {
    let current = true
    setItemsError('')
    api.invItems(farm.id).then((rows) => { if (current) setItems(rows) })
      .catch((e: unknown) => { if (current) setItemsError(failure(e)) })
    return () => { current = false }
  }, [farm.id, revision])

  useEffect(() => {
    if (!groupId) { setRation([]); setPerformance(null); return }
    let current = true
    Promise.all([api.groupRation(farm.id, groupId), api.groupPerformance(farm.id, groupId)])
      .then(([plan, result]) => {
        if (current) { setRation(plan); setPerformance(result) }
      }).catch((e: unknown) => { if (current) setError(failure(e)) })
    return () => { current = false }
  }, [farm.id, groupId, revision])

  useEffect(() => {
    if (!canManage || groups.length === 0) { setBirthEvents([]); return }
    let current = true
    Promise.all(groups.map(async (g) => {
      try {
        const rows = await api.groupEvents(farm.id, g.id)
        return rows
          .filter((ev) => ev.type === 'birth')
          .map((ev) => ({ id: ev.id, label: `${g.code} · ${fmtDate(ev.observedAt.slice(0, 10), locale)} (${ev.head ?? 1})` }))
      } catch {
        return []
      }
    })).then((lists) => {
      if (current) setBirthEvents(lists.flat())
    })
    return () => { current = false }
  }, [farm.id, groups, canManage, locale, revision])

  // null until loaded: an animal registered before the answer could never get its herd shots added later
  const registerGroupId = value('registerGroup', groupId)
  useEffect(() => {
    setShots(null)
    setShotsError('')
    setTickedShots([])
    if (!canManage || !registerGroupId) return
    let current = true
    api.vaccinations(farm.id, registerGroupId).then((rows) => {
      if (current) setShots(rows.filter((shot) => !shot.voidedAt && shot.untaggedHeads > 0))
    }).catch((e: unknown) => { if (current) setShotsError(failure(e)) })
    return () => { current = false }
  }, [farm.id, registerGroupId, canManage, revision, shotsReload])

  const submit = async (event: FormEvent, run: () => Promise<unknown>) => {
    event.preventDefault()
    if (busy) return
    setBusy(true)
    setError('')
    try {
      await run()
      setForm({})
      setRevision((n) => n + 1)
      toast.success(t(locale, 'form.saved'))
    } catch (e) { setError(failure(e)) } finally { setBusy(false) }
  }
  const field = (key: string, label: string, props: Record<string, string | number | boolean> = {}, fallback = '') => (
    <label>{label}<input value={value(key, fallback)} onChange={(e) => setValue(key, e.target.value)} {...props} /></label>
  )
  const select = (key: string, label: string, children: ReactNode, fallback = '', required = false) => (
    <label>{label}<select value={value(key, fallback)} required={required} onChange={(e) => setValue(key, e.target.value)}>{children}</select></label>
  )
  const registerableGroup = groups.find((group) => group.id === registerGroupId)
  // a shot from before the birth cannot be this animal's; the server refuses it
  const possibleShots = (shots ?? []).filter((shot) => !value('birthDate') || shot.givenOn >= value('birthDate'))
  const mothers = animals.filter((animal) => animal.sex === 'female' && animal.status === 'active')
  const sires = animals.filter((animal) => animal.sex === 'male' && animal.status === 'active')
  const activeVisits = grazing.filter((entry) => !entry.exitedOn)
  // the latest mating of each active dam (the list is newest first)
  const checkable = matings.filter((mating, index) => matings.findIndex((m) => m.damId === mating.damId) === index
    && mothers.some((animal) => animal.id === mating.damId))
  const checkedMating = checkable.find((mating) => mating.id === value('checkMating')) ?? checkable[0]

  return (
    <section className="page">
      {error && <Notice tone="error">{error}</Notice>}
      {itemsError && <Notice tone="error">{itemsError}</Notice>}
      {loading && <p role="status">{t(locale, 'ui.loading')}</p>}

      <Card>
        <SectionHeader title={t(locale, 'livestock.animals')} />
        {canManage && groups.length > 0 && <form className="form-grid" onSubmit={(e) => void submit(e, () => api.registerLivestockAnimal(farm.id, {
          groupId: registerGroupId,
          tag: value('tag').trim(),
          rfid: value('rfid').trim() || null,
          sex: value('sex', 'unknown'),
          birthDate: value('birthDate') || null,
          damId: value('damId') || null,
          sireId: value('sireId') || null,
          vaccinationIds: possibleShots.filter((shot) => tickedShots.includes(shot.id)).map((shot) => shot.id),
        }))}>
          {select('registerGroup', t(locale, 'livestock.groups'), groups.filter((g) => !g.closedOn).map((group) =>
            <option key={group.id} value={group.id}>{group.code} · {group.name}</option>), groupId)}
          {field('tag', t(locale, 'livestock.tag'), { required: true, maxLength: 60 })}
          {field('rfid', t(locale, 'livestock.rfid'), { maxLength: 60 })}
          {select('sex', t(locale, 'livestock.sex'), <>
            <option value="unknown">{t(locale, 'livestock.sex.unknown')}</option>
            <option value="female">{t(locale, 'livestock.sex.female')}</option>
            <option value="male">{t(locale, 'livestock.sex.male')}</option>
          </>, 'unknown')}
          {field('birthDate', t(locale, 'livestock.birthDate'), { type: 'date', max: today })}
          {select('damId', t(locale, 'livestock.dam'), <>
            <option value="">{t(locale, 'common.none')}</option>
            {mothers.map((animal) => <option key={animal.id} value={animal.id}>{animal.tag}</option>)}
          </>)}
          {select('sireId', t(locale, 'livestock.sire'), <>
            <option value="">{t(locale, 'common.none')}</option>
            {sires.map((animal) => <option key={animal.id} value={animal.id}>{animal.tag}</option>)}
          </>)}
          {possibleShots.length > 0 && <fieldset className="form-line m-0 min-w-0">
            <legend>{t(locale, 'livestock.whichShots')}</legend>
            <p className="muted col-span-full">{t(locale, 'livestock.whichShotsHelp')}</p>
            {possibleShots.map((shot) => <label key={shot.id} className="map-inline-check">
              <input type="checkbox" checked={tickedShots.includes(shot.id)} onChange={(e) => setTickedShots((old) =>
                e.target.checked ? [...old, shot.id] : old.filter((id) => id !== shot.id))} />
              {fmtDate(shot.givenOn, locale)} · {shot.disease} · {t(locale, `vaccine.dose.${shot.dose}`)} · {shot.vaccine}
            </label>)}
          </fieldset>}
          {shotsError && <div className="col-span-full"><Notice tone="error">{t(locale, 'livestock.shotsFailed')} {shotsError}{' '}
            <Button onClick={() => setShotsReload((n) => n + 1)}>{t(locale, 'sensors.retry')}</Button></Notice></div>}
          <Button type="submit" variant="primary" disabled={busy || shots === null || !registerableGroup || registerableGroup.headCount <= animals.filter((animal) => animal.groupId === registerableGroup.id && animal.status === 'active').length}>
            {t(locale, 'livestock.registerAnimal')}
          </Button>
          {registerableGroup && registerableGroup.headCount <= animals.filter((animal) => animal.groupId === registerableGroup.id && animal.status === 'active').length &&
            <p className="muted">{t(locale, 'livestock.registryFull')}</p>}
        </form>}
        {animals.length === 0 ? <EmptyState>{t(locale, 'livestock.noAnimals')}</EmptyState> : (
          <TableCard><thead><tr><th>{t(locale, 'livestock.tag')}</th><th>{t(locale, 'livestock.groups')}</th><th>{t(locale, 'livestock.sex')}</th><th>{t(locale, 'livestock.birthDate')}</th><th>{t(locale, 'livestock.status')}</th></tr></thead>
            <tbody>{animals.map((animal) => <tr key={animal.id}><td>{animal.tag}</td><td>{groups.find((group) => group.id === animal.groupId)?.code ?? animal.groupId}</td>
              <td>{t(locale, `livestock.sex.${animal.sex}`)}</td><td>{animal.birthDate ? fmtDate(animal.birthDate, locale) : '—'}</td>
              <td><Badge tone={animal.status === 'active' ? 'ok' : 'muted'}>{t(locale, `livestock.status.${animal.status}`)}</Badge>{' '}
                <MotherBadges state={animal.motherState} locale={locale} /></td></tr>)}</tbody>
          </TableCard>
        )}
      </Card>

      <Card className="mt-4">
        <SectionHeader title={t(locale, 'livestock.headEventAndBirth')} />
        {canManage && groups.length > 0 && (
          <>
            <h4>{t(locale, 'livestock.headEventTitle')}</h4>
            <form className="form-grid" onSubmit={(e) => {
              const targetGroup = value('headGroup', groupId || groups[0]?.id || '')
              const eventType = value('headEventType', 'purchase')
              const headsNum = Number(value('headCount'))
              const eventDate = value('headEventDate', today)
              const reasonText = value('headReason').trim()
              const weightRaw = value('headWeightKg').trim()
              const combinedReason = [
                reasonText,
                weightRaw ? `${weightRaw} kg` : '',
              ].filter(Boolean).join(' · ') || null
              const payload = {
                groupId: targetGroup,
                animalId: value('headAnimalId') || null,
                eventType,
                heads: headsNum,
                eventDate,
                reason: combinedReason,
              }
              const serialized = JSON.stringify(payload)
              const key = headEventIdemp.body === serialized && headEventIdemp.key
                ? headEventIdemp.key
                : makeIdempotencyKey()
              setHeadEventIdemp({ body: serialized, key })
              void submit(e, async () => {
                await api.recordLivestockHeadEvent(farm.id, payload, key)
                setHeadEventIdemp({ body: '', key: '' })
              })
            }}>
              {select('headGroup', t(locale, 'livestock.groups'), groups.filter((g) => !g.closedOn).map((group) =>
                <option key={group.id} value={group.id}>{group.code} · {group.name} ({group.headCount})</option>), groupId || groups[0]?.id || '')}
              {select('headEventType', t(locale, 'livestock.headEventType'), <>
                <option value="purchase">{t(locale, 'livestock.headEvent.purchase')}</option>
                <option value="sale">{t(locale, 'livestock.headEvent.sale')}</option>
                <option value="cull">{t(locale, 'livestock.headEvent.cull')}</option>
              </>, 'purchase')}
              {field('headCount', t(locale, 'livestock.headCount'), { type: 'number', min: 1, step: 1, required: true })}
              {field('headWeightKg', `${t(locale, 'livestock.totalWeight')} (${t(locale, 'common.optional')})`, { type: 'number', min: 0.001, step: 'any' })}
              {field('headEventDate', t(locale, 'livestock.eventDate'), { type: 'date', required: true, max: today }, today)}
              {value('headEventType', 'purchase') !== 'purchase' && select('headAnimalId', t(locale, 'livestock.animalOptional'), <>
                <option value="">{t(locale, 'livestock.wholeGroup')}</option>
                {animals.filter((a) => a.groupId === value('headGroup', groupId || groups[0]?.id || '') && a.status === 'active')
                  .map((a) => <option key={a.id} value={a.id}>{a.tag}</option>)}
              </>)}
              {field('headReason', `${t(locale, 'livestock.notes')} (${t(locale, 'common.optional')})`, { maxLength: 300 })}
              <Button type="submit" variant="primary" disabled={busy || !value('headCount') || Number(value('headCount')) < 1}>
                {busy ? t(locale, 'common.saving') : t(locale, 'livestock.saveHeadEvent')}
              </Button>
            </form>
          </>
        )}
        <h4 className={canManage && groups.length > 0 ? 'mt-4' : ''}>{t(locale, 'livestock.recordBirthTitle')}</h4>
        {mothers.length === 0 ? (
          <EmptyState>{t(locale, 'livestock.noDamsForBirth')}</EmptyState>
        ) : (
          <form className="form-grid" onSubmit={(e) => {
            const birthGroup = value('birthGroup', groupId || groups[0]?.id || '')
            const groupDams = mothers.filter((a) => !birthGroup || a.groupId === birthGroup)
            const damId = value('birthDamId', groupDams[0]?.id ?? mothers[0]?.id ?? '')
            const sireId = value('birthSireId') || null
            const bornOn = value('birthBornOn', today)
            const liveBorn = Number(value('birthLiveBorn', '1'))
            const offTag = value('birthOffspringTag').trim()
            const offSex = value('birthOffspringSex', 'unknown')
            const payload = {
              damId,
              sireId,
              bornOn,
              liveBorn,
              offspring: offTag ? [{ tag: offTag, sex: offSex }] : null,
            }
            const serialized = JSON.stringify(payload)
            const key = birthIdemp.body === serialized && birthIdemp.key
              ? birthIdemp.key
              : makeIdempotencyKey()
            setBirthIdemp({ body: serialized, key })
            void submit(e, async () => {
              await api.recordLivestockBirth(farm.id, payload, key)
              setBirthIdemp({ body: '', key: '' })
            })
          }}>
            {groups.length > 0 && select('birthGroup', t(locale, 'livestock.groups'), groups.filter((g) => !g.closedOn).map((group) =>
              <option key={group.id} value={group.id}>{group.code} · {group.name}</option>), groupId || groups[0]?.id || '')}
            {(() => {
              const birthGroup = value('birthGroup', groupId || groups[0]?.id || '')
              const groupDams = mothers.filter((a) => !birthGroup || a.groupId === birthGroup)
              const damChoices = groupDams.length > 0 ? groupDams : mothers
              return select('birthDamId', t(locale, 'livestock.dam'),
                damChoices.map((a) => <option key={a.id} value={a.id}>{a.tag}</option>),
                damChoices[0]?.id ?? '')
            })()}
            {select('birthSireId', t(locale, 'livestock.sire'), <>
              <option value="">{t(locale, 'common.none')}</option>
              {sires.map((a) => <option key={a.id} value={a.id}>{a.tag}</option>)}
            </>)}
            {field('birthLiveBorn', t(locale, 'livestock.liveBorn'), { type: 'number', min: 1, step: 1, required: true }, '1')}
            {field('birthBornOn', t(locale, 'livestock.birthDate'), { type: 'date', required: true, max: today }, today)}
            {field('birthOffspringTag', `${t(locale, 'livestock.offspringTag')} (${t(locale, 'common.optional')})`, { maxLength: 60 })}
            {value('birthOffspringTag').trim() !== '' && select('birthOffspringSex', t(locale, 'livestock.sex'), <>
              <option value="unknown">{t(locale, 'livestock.sex.unknown')}</option>
              <option value="female">{t(locale, 'livestock.sex.female')}</option>
              <option value="male">{t(locale, 'livestock.sex.male')}</option>
            </>, 'unknown')}
            <Button type="submit" variant="primary" disabled={busy || !value('birthLiveBorn', '1') || Number(value('birthLiveBorn', '1')) < 1}>
              {busy ? t(locale, 'common.saving') : t(locale, 'livestock.saveBirth')}
            </Button>
          </form>
        )}
      </Card>

      <Card className="mt-4">
        <SectionHeader title={t(locale, 'livestock.breeding')} />
        {canManage && <form className="form-grid" onSubmit={(e) => void submit(e, () => api.recordLivestockMating(farm.id, {
          damId: value('matingDam', mothers[0]?.id ?? ''), sireId: value('matingSire') || null,
          bredOn: value('bredOn', today), method: value('method', 'natural'),
        }))}>
          {select('matingDam', t(locale, 'livestock.dam'), mothers.map((animal) => <option key={animal.id} value={animal.id}>{animal.tag}</option>), mothers[0]?.id)}
          {select('matingSire', t(locale, 'livestock.sire'), <>
            <option value="">{t(locale, 'common.none')}</option>{sires.map((animal) => <option key={animal.id} value={animal.id}>{animal.tag}</option>)}
          </>, '')}
          {field('bredOn', t(locale, 'livestock.bredOn'), { type: 'date', required: true, max: today })}
          {select('method', t(locale, 'livestock.method'), <>
            <option value="natural">{t(locale, 'livestock.method.natural')}</option><option value="ai">{t(locale, 'livestock.method.ai')}</option>
          </>, 'natural')}
          <Button type="submit" variant="primary" disabled={busy || mothers.length === 0}>{t(locale, 'livestock.recordMating')}</Button>
        </form>}
        <h4 className="mt-4">{t(locale, 'livestock.calendar')}</h4>
        {calendar.length === 0 ? <EmptyState>{t(locale, 'livestock.calendarEmpty')}</EmptyState> : (
          <>
            <p className="muted">{t(locale, 'livestock.calendarHint')}</p>
            <TableCard><thead><tr><th>{t(locale, 'livestock.calendarDate')}</th><th>{t(locale, 'livestock.dam')}</th><th>{t(locale, 'livestock.calendarWhat')}</th><th>{t(locale, 'livestock.calendarWhen')}</th></tr></thead>
              <tbody>{calendar.map((event) => {
                const days = daysBetween(today, event.date)
                return <tr key={event.matingId + event.kind}><td>{fmtDate(event.date, locale)}</td><td>{event.damTag}</td>
                  <td>{t(locale, `livestock.calendar.${event.kind}`)}</td>
                  <td><Badge tone={days < 0 ? 'warn' : days <= 7 ? 'ok' : 'muted'}>{days === 0 ? t(locale, 'livestock.calendarToday') : t(locale, days < 0 ? 'livestock.calendarLate' : 'livestock.calendarIn', { days: Math.abs(days) })}</Badge></td></tr>
              })}</tbody>
            </TableCard>
          </>
        )}
        {canCheckPregnancy && checkedMating && <>
          <h4 className="mt-4">{t(locale, 'livestock.pregnancyCheck')}</h4>
          <form className="form-grid" onSubmit={(e) => {
            const payload = {
              matingId: checkedMating.id,
              checkedOn: value('checkedOn', today),
              result: value('checkResult'),
              method: value('checkMethod'),
              note: value('checkNote').trim() || null,
            }
            const serialized = JSON.stringify(payload)
            const key = checkIdemp.body === serialized && checkIdemp.key ? checkIdemp.key : makeIdempotencyKey()
            setCheckIdemp({ body: serialized, key })
            void submit(e, async () => {
              await api.recordPregnancyCheck(farm.id, payload, key)
              setCheckIdemp({ body: '', key: '' })
            })
          }}>
            {select('checkMating', t(locale, 'livestock.pregnancyMating'), checkable.map((mating) =>
              <option key={mating.id} value={mating.id}>
                {animals.find((animal) => animal.id === mating.damId)?.tag ?? mating.damId} · {fmtDate(mating.bredOn, locale)}
              </option>), checkedMating.id)}
            {field('checkedOn', t(locale, 'livestock.checkedOn'), { type: 'date', required: true, min: checkedMating.bredOn, max: today }, today)}
            {select('checkResult', t(locale, 'livestock.checkResult'), [<option key="" value="">{t(locale, 'form.choose')}</option>,
              ...(['pregnant', 'not_pregnant', 'unsure'] as const).map((result) =>
                <option key={result} value={result}>{t(locale, `livestock.checkResult.${result}`)}</option>)], '', true)}
            {select('checkMethod', t(locale, 'livestock.checkMethod'), [<option key="" value="">{t(locale, 'form.choose')}</option>,
              ...(['palpation', 'ultrasound', 'observation', 'other'] as const).map((method) =>
                <option key={method} value={method}>{t(locale, `livestock.checkMethod.${method}`)}</option>)], '', true)}
            {field('checkNote', t(locale, 'livestock.notes'), { maxLength: 300 })}
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'livestock.savePregnancyCheck')}</Button>
          </form>
        </>}
        <h4 className="mt-4">{t(locale, 'livestock.matings')}</h4>
        {matings.length === 0 ? <EmptyState>{t(locale, 'livestock.noMatings')}</EmptyState> : (
          <TableCard><thead><tr><th>{t(locale, 'livestock.dam')}</th><th>{t(locale, 'livestock.sire')}</th><th>{t(locale, 'livestock.bredOn')}</th><th>{t(locale, 'livestock.dueDate')}</th><th>{t(locale, 'livestock.method')}</th></tr></thead>
            <tbody>{matings.map((mating) => <tr key={mating.id}><td>{animals.find((animal) => animal.id === mating.damId)?.tag ?? mating.damId}</td>
              <td>{animals.find((animal) => animal.id === mating.sireId)?.tag ?? '—'}</td><td>{fmtDate(mating.bredOn, locale)}</td>
              <td>{mating.expectedDueOn ? fmtDate(mating.expectedDueOn, locale) : '—'}</td><td>{t(locale, `livestock.method.${mating.method}`)}</td></tr>)}</tbody>
          </TableCard>
        )}
        {canManage && matings.length > 0 && (
          <form className="form-grid mt-3" onSubmit={(e) => void submit(e, () => api.linkMatingBirth(
            farm.id,
            value('linkMatingId', matings[0].id),
            value('linkBirthEventId', birthEvents[0]?.id ?? '').trim(),
          ))}>
            {select('linkMatingId', t(locale, 'livestock.linkBirth'), matings.map((m) => (
              <option key={m.id} value={m.id}>
                {(animals.find((a) => a.id === m.damId)?.tag ?? m.damId)} · {fmtDate(m.bredOn, locale)}
              </option>
            )), matings[0].id)}
            {select('linkBirthEventId', t(locale, 'livestock.linkBirthPlaceholder'), birthEvents.length === 0
              ? <option value="">{t(locale, 'livestock.noBirthEvents')}</option>
              : birthEvents.map((ev) => <option key={ev.id} value={ev.id}>{ev.label}</option>),
              birthEvents[0]?.id ?? '')}
            <Button type="submit" disabled={busy || birthEvents.length === 0}>{t(locale, 'livestock.linkBirthSubmit')}</Button>
          </form>
        )}
      </Card>

      <Card className="mt-4">
        <SectionHeader title={t(locale, 'livestock.feedingAndWeight')} />
        <div className="filter-row mb-3">
          <label>{t(locale, 'livestock.groups')}<select value={groupId} onChange={(e) => setGroupId(e.target.value)}>
            {groups.filter((g) => !g.closedOn).map((group) => <option key={group.id} value={group.id}>{group.code} · {group.name} ({group.headCount})</option>)}
          </select></label>
        </div>
        {groupId && <>
          <h4>{t(locale, 'livestock.recordWeight')}</h4>
          <form className="form-grid" onSubmit={(e) => void submit(e, () => api.recordLivestockWeighing(farm.id, {
            groupId, animalId: value('weighedAnimal') || null, weighedOn: value('weighedOn', today),
            headCount: value('weighedAnimal') ? 1 : Number(value('weighedHeads', String(groups.find((group) => group.id === groupId)?.headCount ?? 1))),
            totalWeightKg: Number(value('weightKg')),
          }))}>
            {select('weighedAnimal', t(locale, 'livestock.animalOptional'), <>
              <option value="">{t(locale, 'livestock.wholeGroup')}</option>
              {animals.filter((animal) => animal.groupId === groupId && animal.status === 'active').map((animal) => <option key={animal.id} value={animal.id}>{animal.tag}</option>)}
            </>)}
            {field('weighedHeads', t(locale, 'livestock.headsWeighed'), { type: 'number', min: 1, required: true },
              String(value('weighedAnimal') ? 1 : groups.find((group) => group.id === groupId)?.headCount ?? 1))}
            {field('weightKg', t(locale, 'livestock.totalWeight'), { type: 'number', min: 0.001, step: 'any', required: true })}
            {field('weighedOn', t(locale, 'livestock.weighedOn'), { type: 'date', required: true, max: today })}
            <Button type="submit" variant="primary" disabled={busy || !groups.find((group) => group.id === groupId)}>{t(locale, 'livestock.recordWeight')}</Button>
          </form>
          <h4 className="mt-4">{t(locale, 'livestock.ration')}</h4>
          {canManage && <form className="form-grid" onSubmit={(e) => void submit(e, () => api.planLivestockRation(farm.id, {
            groupId, itemId: value('rationItem', items[0]?.id ?? ''), kgPerHeadDay: Number(value('rationRate')),
            validFrom: value('rationDate', today),
          }))}>
            {select('rationItem', t(locale, 'livestock.feedItem'), items.map((item) => <option key={item.id} value={item.id}>{item.code} · {item.name}</option>), items[0]?.id)}
            {field('rationRate', t(locale, 'livestock.kgPerHeadDay'), { type: 'number', min: 0, step: 'any', required: true })}
            {field('rationDate', t(locale, 'livestock.validFrom'), { type: 'date', required: true, max: today })}
            <Button type="submit" variant="primary" disabled={busy || items.length === 0}>{t(locale, 'livestock.saveRation')}</Button>
          </form>}
          {ration.length > 0 && <TableCard><thead><tr><th>{t(locale, 'livestock.feedItem')}</th><th>{t(locale, 'livestock.kgPerHeadDay')}</th><th>{t(locale, 'livestock.dailyGroupNeed')}</th><th>{t(locale, 'livestock.validFrom')}</th></tr></thead>
            <tbody>{ration.map((line) => <tr key={line.itemId}><td>{line.itemCode}</td><td>{fmtNum(line.kgPerHeadDay, locale)}</td><td>{fmtNum(line.kgPerDay, locale)}</td><td>{fmtDate(line.validFrom, locale)}</td></tr>)}</tbody></TableCard>}
          <h4 className="mt-4">{t(locale, 'livestock.recordFeeding')}</h4>
          {feedNote && <Notice tone="warn">{feedNote}</Notice>}
          {(() => {
            const feedItems = items.filter((item) => item.category === 'feed')
            const useTyped = feedCustom || !!itemsError || feedItems.length === 0
            return (
              <>
                {feedItems.length > 0 && !itemsError && (
                  <p className="mb-2">
                    <Button variant="secondary" onClick={() => setFeedCustom((v) => !v)}>
                      {t(locale, feedCustom ? 'feed.useStockItem' : 'feed.notInList')}
                    </Button>
                  </p>
                )}
                {(!!itemsError || feedItems.length === 0) && (
                  <p className="muted mb-2">{t(locale, 'feed.stockFallback')}</p>
                )}
                <form className="form-grid" onSubmit={(e) => void submit(e, async () => {
                  if (useTyped) {
                    const qty = Number(value('feedQuantity'))
                    await api.recordGroupEvent(farm.id, groupId, {
                      id: crypto.randomUUID(),
                      type: 'feeding',
                      item: value('feedItemName').trim(),
                      quantity: qty,
                      uom: value('feedUom', 'kg'),
                      observedAt: `${value('fedOn', today)}T08:00:00Z`,
                    })
                    setFeedNote(t(locale, 'feed.status.unlinked'))
                    return
                  }
                  const res = await api.recordLivestockFeeding(farm.id, {
                    groupId,
                    itemId: value('feedItem', feedItems[0]?.id),
                    quantity: Number(value('feedQuantity')),
                    fedOn: value('fedOn', today),
                  }, makeIdempotencyKey())
                  if (res.stockStatus === 'short') {
                    const asked = res.requestedKg ?? 0
                    const missing = Math.max(0, Number((asked - res.issuedKg).toFixed(4)))
                    setFeedNote(t(locale, 'feed.status.short', { asked, issued: res.issuedKg, missing }))
                  } else if (res.stockStatus === 'inventory_off') {
                    setFeedNote(t(locale, 'feed.status.inventory_off', { asked: res.requestedKg ?? 0 }))
                  } else if (res.stockStatus === 'unlinked') {
                    setFeedNote(t(locale, 'feed.status.unlinked'))
                  } else {
                    setFeedNote(t(locale, 'feed.status.posted', { issued: res.issuedKg }))
                  }
                })}>
                  {useTyped ? (
                    <>
                      {field('feedItemName', t(locale, 'livestock.feedItem'), { required: true })}
                      {select('feedUom', t(locale, 'livestock.unit'), <>
                        <option value="kg">kg</option>
                        <option value="l">l</option>
                        <option value="piece">{t(locale, 'livestock.unitPiece')}</option>
                      </>, 'kg')}
                    </>
                  ) : (
                    select('feedItem', t(locale, 'livestock.feedItem'), feedItems.map((item) =>
                      <option key={item.id} value={item.id}>{item.code} · {item.name} ({item.uomCode})</option>), feedItems[0]?.id)
                  )}
                  {field('feedQuantity', t(locale, 'livestock.quantity'), { type: 'number', min: 0.001, step: 'any', required: true })}
                  {field('fedOn', t(locale, 'livestock.fedOn'), { type: 'date', required: true, max: today })}
                  <Button type="submit" variant="primary" disabled={busy || !groupId}>{t(locale, 'livestock.recordFeeding')}</Button>
                </form>
                {!useTyped && <p className="muted mt-1">{t(locale, 'feed.unitAuto')}</p>}
              </>
            )
          })()}
          <UnsettledFeedings farm={farm} locale={locale} revision={revision} onChanged={() => setRevision((n) => n + 1)} />
          {canManage && <FeedNutrients farm={farm} locale={locale} revision={revision} />}
          {canManage && <FeedMill farm={farm} locale={locale} revision={revision} onChanged={() => setRevision((n) => n + 1)} />}
          {performance && <dl className="mt-4 report-answers">
            <div><dt>{t(locale, 'livestock.averageDailyGain')}</dt><dd>{performance.adgKg == null ? '—' : `${fmtNum(performance.adgKg, locale)} kg/day`}</dd></div>
            <div><dt>{t(locale, 'livestock.feedKg')}</dt><dd>{performance.feedKg == null ? '—' : `${fmtNum(performance.feedKg, locale)} kg`}</dd></div>
            <div><dt>{t(locale, 'livestock.feedConversion')}</dt><dd>{performance.fcr == null ? '—' : fmtNum(performance.fcr, locale)}</dd></div>
          </dl>}
        </>}
      </Card>

      <Card className="mt-4">
        <SectionHeader title={t(locale, 'livestock.grazing')} />
        <form className="form-grid" onSubmit={(e) => void submit(e, () => api.enterLivestockGrazing(farm.id, {
          groupId: value('grazingGroup', groupId), blockId: value('grazingBlock', blocks[0]?.id), enteredOn: value('enteredOn', today),
        }))}>
          {select('grazingGroup', t(locale, 'livestock.groups'), groups.filter((g) => !g.closedOn).map((group) =>
            <option key={group.id} value={group.id}>{group.code} · {group.name}</option>), groupId)}
          {select('grazingBlock', t(locale, 'livestock.paddock'), blocks.map((block) =>
            <option key={block.id} value={block.id}>{block.code} · {block.name}</option>), blocks[0]?.id)}
          {field('enteredOn', t(locale, 'livestock.enteredOn'), { type: 'date', required: true, max: today })}
          <Button type="submit" variant="primary" disabled={busy || groups.length === 0 || blocks.length === 0}>{t(locale, 'livestock.enterPaddock')}</Button>
        </form>
        {grazing.length === 0 ? <EmptyState>{t(locale, 'livestock.noGrazing')}</EmptyState> : (
          <TableCard><thead><tr><th>{t(locale, 'livestock.groups')}</th><th>{t(locale, 'livestock.paddock')}</th><th>{t(locale, 'livestock.enteredOn')}</th><th>{t(locale, 'livestock.exitedOn')}</th><th /></tr></thead>
            <tbody>{grazing.map((entry) => <tr key={entry.id}><td>{groups.find((group) => group.id === entry.groupId)?.code ?? entry.groupId}</td>
              <td>{blocks.find((block) => block.id === entry.blockId)?.code ?? entry.blockId}</td><td>{fmtDate(entry.enteredOn, locale)}</td>
              <td>{entry.exitedOn ? fmtDate(entry.exitedOn, locale) : <Badge tone="warn">{t(locale, 'livestock.activeGrazing')}</Badge>}</td>
              <td>{!entry.exitedOn && <Button disabled={busy} onClick={() => {
                setBusy(true); setError('')
                api.exitLivestockGrazing(farm.id, entry.id, today).then(() => setRevision((n) => n + 1))
                  .catch((e: unknown) => setError(failure(e))).finally(() => setBusy(false))
              }}>{t(locale, 'livestock.exitPaddock')}</Button>}</td></tr>)}</tbody>
          </TableCard>
        )}
        {activeVisits.length > 0 && <p className="muted">{t(locale, 'livestock.activeGrazingCount', { count: activeVisits.length })}</p>}
      </Card>

      <SickCareCasesSection
        farm={farm}
        locale={locale}
        groups={groups.filter((g) => !g.closedOn)}
        animals={animals}
        canManage={canManage || farm.role === 'vet'}
        canCreateWorkOrder={canManage}
      />
    </section>
  )
}
