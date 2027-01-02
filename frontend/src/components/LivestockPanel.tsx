import { useEffect, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import goats from '../assets/goats-pen.jpg'
import honeycomb from '../assets/honeycomb.jpg'
import { fmtDate, fmtNum } from '../lib/locale'
import { atLeast } from '../lib/roles'
import { t, type Locale } from '../i18n'
import type { Farm, QurbanCandidate, QurbanPlan } from '../types/api'
import { Badge, Button, Card, EmptyState, Notice, SegmentedTabs, TableCard } from './ui'
import HerdIntelligence from './HerdIntelligence'
import LivestockOperations from './LivestockOperations'
import VaccinationPanel from './livestock/VaccinationPanel'
import ColonyPanel from './livestock/ColonyPanel'
import ParasiteControlPanel from './livestock/ParasiteControlPanel'
import TripsPanel from './livestock/TripsPanel'
import ManurePanel from './ManurePanel'
import VetVisitsSection from './VetVisitsSection'
import LivestockInsightsCard from './LivestockInsightsCard'

type LivestockTab = 'herds' | 'pens' | 'insights' | 'vaccination' | 'parasiteControl' | 'colonies' | 'trips' | 'operations' | 'qurban' | 'manure' | 'vetVisits'

const message = (e: unknown) => (e instanceof Error ? e.message : String(e))

export default function LivestockPanel({
  farm,
  locale,
  healthBiosecurityEnabled = true,
  costEnabled = false,
}: {
  farm: Farm
  locale: Locale
  healthBiosecurityEnabled?: boolean
  costEnabled?: boolean
}) {
  const [plans, setPlans] = useState<QurbanPlan[]>([])
  const [selectedId, setSelectedId] = useState('')
  const [buyerName, setBuyerName] = useState('')
  const [buyerContact, setBuyerContact] = useState('')
  const [err, setErr] = useState('')
  const [reload, setReload] = useState(0)
  const [loading, setLoading] = useState(true)
  const [saving, setSaving] = useState(false)
  const [name, setName] = useState('Idul Adha')
  const [targetDate, setTargetDate] = useState('')
  const [species, setSpecies] = useState('goat')
  const [minAge, setMinAge] = useState('12')
  const [minWeight, setMinWeight] = useState('25')
  const [adg, setAdg] = useState('0.1')
  const [tab, setTab] = useState<LivestockTab>('herds')
  const [vaccinationVisits, setVaccinationVisits] = useState(0)
  const id = farm.id
  const canManage = atLeast(farm.role, 'supervisor')
  const selected = plans.find((p) => p.id === selectedId) ?? plans[0]

  useEffect(() => {
    let current = true
    setLoading(true)
    setErr('')
    api.qurbanPlans(id).then((rows) => {
      if (!current) return
      setPlans(rows)
      setSelectedId((old) => rows.some((p) => p.id === old) ? old : rows[0]?.id ?? '')
    }).catch((e) => { if (current) setErr(message(e)) })
      .finally(() => { if (current) setLoading(false) })
    return () => { current = false }
  }, [id, reload])

  const createPlan = async (event: FormEvent) => {
    event.preventDefault()
    setSaving(true)
    setErr('')
    try {
      const plan = await api.createQurbanPlan(id, {
        name,
        targetDate,
        species,
        minAgeMonths: Number(minAge),
        minWeightKg: Number(minWeight),
        adgKgDay: Number(adg),
      })
      setPlans((rows) => [plan, ...rows])
      setSelectedId(plan.id)
    } catch (e) { setErr(message(e)) } finally { setSaving(false) }
  }

  const reserve = async (candidate: QurbanCandidate) => {
    if (!buyerName.trim()) {
      setErr(t(locale, 'qurban.buyerRequired'))
      return
    }
    await changeReservation(() => api.reserveQurban(id, {
      planId: selected.id,
      animalId: candidate.animalId,
      buyerName: buyerName.trim(),
      buyerContact: buyerContact.trim() || null,
    }))
  }

  const changeReservation = async (send: () => Promise<unknown>) => {
    setSaving(true)
    setErr('')
    try {
      await send()
      setLoading(true)
      setReload((n) => n + 1)
    } catch (e) { setErr(message(e)) } finally { setSaving(false) }
  }

  return (
    <>
    <div className="px-6 pt-4"><img className="page-photo" src={tab === 'colonies' ? honeycomb : goats} alt="" /></div>
    <div className="page">
      <SegmentedTabs<LivestockTab> label={t(locale, 'nav.livestock')} value={tab} onChange={(next) => {
        if (next === 'vaccination' && tab !== next) setVaccinationVisits((n) => n + 1)
        setTab(next)
      }} tabs={[
        { id: 'herds', label: t(locale, 'herd.tabHerds') },
        { id: 'pens', label: t(locale, 'herd.tabPens') },
        { id: 'insights', label: t(locale, 'lvsInsights.tab') },
        { id: 'vaccination', label: t(locale, 'vaccine.heading') },
        { id: 'parasiteControl', label: t(locale, 'parasite.tab') },
        { id: 'colonies', label: t(locale, 'colony.tab') },
        { id: 'trips', label: t(locale, 'trip.tab') },
        { id: 'operations', label: t(locale, 'livestock.operations') },
        { id: 'qurban', label: t(locale, 'qurban.heading') },
        { id: 'manure', label: t(locale, 'manure.heading') },
        ...(healthBiosecurityEnabled ? [{ id: 'vetVisits' as const, label: t(locale, 'livestock.vetVisits') }] : []),
      ]} />
    </div>
    {/* hidden, not removed: an open shot form and its retry id must survive a look at another tab */}
    <div hidden={tab !== 'vaccination'}><VaccinationPanel farm={farm} locale={locale} refresh={vaccinationVisits} /></div>
    {tab === 'vaccination' ? null
      : tab === 'parasiteControl' ? <ParasiteControlPanel farm={farm} locale={locale} />
      : tab === 'colonies' ? <ColonyPanel key={farm.id} farm={farm} locale={locale} />
      : tab === 'trips' ? <TripsPanel farm={farm} locale={locale} />
      : tab === 'herds' || tab === 'pens' ? <HerdIntelligence farm={farm} tab={tab} locale={locale} costEnabled={costEnabled} />
      : tab === 'insights' ? <LivestockInsightsCard farm={farm} locale={locale} />
      : tab === 'manure' ? <ManurePanel key={farm.id} farm={farm} locale={locale} />
      : tab === 'vetVisits' && healthBiosecurityEnabled ? <section className="page"><VetVisitsSection key={farm.id} farm={farm} locale={locale} /></section>
      : tab === 'operations' ? <LivestockOperations farm={farm} locale={locale} /> : <section className="page">
      <h2>{t(locale, 'qurban.heading')}</h2>
      <p className="muted">{t(locale, 'qurban.help')}</p>
      {err && <Notice tone="error">{err} <Button disabled={loading || saving} onClick={() => setReload((n) => n + 1)}>{t(locale, 'sensors.retry')}</Button></Notice>}
      {loading && <p role="status">{t(locale, 'ui.loading')}</p>}

      {canManage && <Card className="mb-4">
        <h3>{t(locale, 'qurban.createPlan')}</h3>
        <form className="grid gap-3 md:grid-cols-3" onSubmit={createPlan}>
          <label>{t(locale, 'qurban.planName')}<input value={name} onChange={(e) => setName(e.target.value)} maxLength={120} required /></label>
          <label>{t(locale, 'qurban.targetDate')}<input type="date" value={targetDate} onChange={(e) => setTargetDate(e.target.value)} required /></label>
          <label>{t(locale, 'qurban.species')}<select value={species} onChange={(e) => setSpecies(e.target.value)}>
            <option value="goat">{t(locale, 'qurban.species.goat')}</option>
            <option value="sheep">{t(locale, 'qurban.species.sheep')}</option>
            <option value="cattle">{t(locale, 'qurban.species.cattle')}</option>
            <option value="buffalo">{t(locale, 'qurban.species.buffalo')}</option>
          </select></label>
          <label>{t(locale, 'qurban.minAge')}<input type="number" min="0" value={minAge} onChange={(e) => setMinAge(e.target.value)} required /></label>
          <label>{t(locale, 'qurban.minWeight')}<input type="number" min="0.001" step="0.001" value={minWeight} onChange={(e) => setMinWeight(e.target.value)} required /></label>
          <label>{t(locale, 'qurban.adg')}<input type="number" min="0" step="0.0001" value={adg} onChange={(e) => setAdg(e.target.value)} required /></label>
          <div><Button variant="primary" type="submit" disabled={loading || saving}>{t(locale, 'qurban.calculate')}</Button></div>
        </form>
      </Card>}

      {plans.length > 0 && (
        <div className="mb-3">
          <label>{t(locale, 'qurban.plan')}
            <select value={selected?.id ?? ''} onChange={(e) => setSelectedId(e.target.value)}>
              {plans.map((p) => <option key={p.id} value={p.id}>{p.name} · {fmtDate(p.targetDate, locale)}</option>)}
            </select>
          </label>
        </div>
      )}

      {selected ? (
        <>
          {canManage && <Card className="mb-4">
            <h3>{t(locale, 'qurban.reservation')}</h3>
            <div className="grid gap-3 md:grid-cols-2">
              <label>{t(locale, 'qurban.buyerName')}<input value={buyerName} maxLength={120} onChange={(e) => setBuyerName(e.target.value)} /></label>
              <label>{t(locale, 'qurban.buyerContact')}<input value={buyerContact} maxLength={120} onChange={(e) => setBuyerContact(e.target.value)} /></label>
            </div>
          </Card>}

          {selected.candidates.length === 0 ? <EmptyState>{t(locale, 'qurban.noAnimals')}</EmptyState> : (
            <TableCard>
              <thead><tr>
                <th>{t(locale, 'qurban.animal')}</th><th>{t(locale, 'qurban.age')}</th>
                <th>{t(locale, 'qurban.currentWeight')}</th><th>{t(locale, 'qurban.projectedWeight')}</th>
                <th>{t(locale, 'qurban.status')}</th><th>{t(locale, 'qurban.action')}</th>
              </tr></thead>
              <tbody>
                {selected.candidates.map((candidate) => {
                  const reservationId = candidate.reservationId
                  return (
                  <tr key={candidate.animalId}>
                    <td>{candidate.tag}</td>
                    <td>{candidate.ageMonths == null ? '—' : `${candidate.ageMonths} ${t(locale, 'qurban.months')}`}</td>
                    <td>
                      {candidate.currentWeightKg == null ? '—' : `${fmtNum(candidate.currentWeightKg, locale)} kg`}
                      {candidate.weighedOn && <><br /><span className="muted">{fmtDate(candidate.weighedOn, locale)}</span></>}
                    </td>
                    <td>{candidate.projectedWeightKg == null ? '—' : `${fmtNum(candidate.projectedWeightKg, locale)} kg`}</td>
                    <td>
                      <Badge tone={candidate.fit ? 'ok' : 'bad'}>{t(locale, candidate.fit ? 'qurban.fit' : 'qurban.notFit')}</Badge>
                    </td>
                    <td>
                      {reservationId ? (
                        <>
                          <span>{t(locale, 'qurban.reserved')}: {candidate.buyerName}</span>
                          {canManage && <Button className="ml-2" disabled={loading || saving} onClick={() => {
                            if (window.confirm(t(locale, 'qurban.confirmCancel'))) {
                              void changeReservation(() => api.cancelQurban(id, reservationId))
                            }
                          }}>{t(locale, 'qurban.cancel')}</Button>}
                        </>
                      ) : canManage && <Button disabled={loading || saving || !candidate.fit} onClick={() => void reserve(candidate)}>{t(locale, 'qurban.reserve')}</Button>}
                    </td>
                  </tr>
                )})}
              </tbody>
            </TableCard>
          )}
        </>
      ) : !loading && !err && <EmptyState>{t(locale, 'qurban.nonePlans')}</EmptyState>}
    </section>}
    </>
  )
}
