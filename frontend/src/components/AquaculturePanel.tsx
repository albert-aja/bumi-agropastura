import { ReferencePriceCard } from './ReferencePriceCard'
import { useCallback, useEffect, useMemo, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { createLatest } from '../lib/loads'
import { t, type Locale } from '../i18n'
import { fmtDate, fmtNum } from '../lib/locale'
import { atLeast } from '../lib/roles'
import { makeIdempotencyKey } from '../lib/wizard'
import type { AquaCohort, AquaProfile, AquaUnsettledFeedingsResponse, CohortEvent, Farm, InvItem, WaterReading, WaterUnit } from '../types/api'
import { AquaStockBadge, AquaUnsettledFeedingsView } from './aquaculture/AquaUnsettledFeedings'
import CohortPerformanceCard from './aquaculture/CohortPerformance'
import CycleScorecard from './cycles/CycleScorecard'
import CycleTargetsForm from './cycles/CycleTargetsForm'
import PondPrepLogSection from './aquaculture/PondPrepLogSection'
import AquaHealthVisitsSection from './aquaculture/AquaHealthVisitsSection'
import ProfileLimits from './aquaculture/ProfileLimits'
import WaterUnitChart from './aquaculture/WaterUnitChart'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, SegmentedTabs, TableCard } from './ui'
import { AddPhotoButton, LossStatusBadge } from './LossPhoto'
import { PassportButton } from './AssetPassportDrawer'

const UNIT_TYPES = ['earthen_pond', 'biofloc_tank', 'ras_tank', 'marine_cage', 'raft_rack', 'longline_plot']
const WATER_TYPES = ['freshwater', 'brackish', 'marine']
const SOURCES = ['manual', 'iot_sensor', 'lab', 'imported', 'simulated']
const QUALITIES = ['measured', 'imported', 'estimated']
const EVENT_TYPES = ['stocking', 'sampling', 'mortality', 'feeding', 'treatment', 'cutting_harvest', 'full_harvest', 'drying_yield']
const NEXT: Record<string, string[]> = {
  planned: ['active', 'cancelled'],
  active: ['quarantined', 'harvested', 'cancelled'],
  quarantined: ['active', 'cancelled'],
}
const MEASURES = [['tempC', 'aqua.temp'], ['doMgL', 'aqua.do'], ['ph', 'aqua.ph'], ['salinityPsu', 'aqua.salinity'], ['nh3MgL', 'aqua.nh3'], ['tanMgL', 'aqua.tan']] as const

/** A blank field stays absent: it is never sent as zero. */
export const num = (v: string | undefined) => (v === undefined || v.trim() === '' ? undefined : Number(v))

export const eventTypesFor = (cohort: Pick<AquaCohort, 'usesFeed' | 'commodityGroup'> | undefined) =>
  EVENT_TYPES.filter((e) => (e !== 'feeding' || cohort?.usesFeed !== false)
    && (e !== 'drying_yield' || cohort?.commodityGroup === 'macroalgae'))

const nowLocal = () => {
  const d = new Date()
  return new Date(d.getTime() - d.getTimezoneOffset() * 60_000).toISOString().slice(0, 16)
}
const message = (e: unknown) => (e instanceof Error ? e.message : String(e))

type Values = Record<string, string>
type Tab = 'units' | 'water' | 'prep' | 'health' | 'events' | 'profiles'

export const WATER_LIMIT_FIELDS = [
  'tempMinC',
  'tempMaxC',
  'doMinMgL',
  'phMin',
  'phMax',
  'salinityMinPsu',
  'salinityMaxPsu',
  'nh3MaxMgL',
] as const

export type AquaLimitValues = Partial<Pick<AquaProfile, (typeof WATER_LIMIT_FIELDS)[number]>>

/** Returns true when at least one water-quality limit bound is configured on the profile. */
export function hasWaterQualityLimits(profile: AquaLimitValues | null | undefined): boolean {
  if (!profile) return false
  return WATER_LIMIT_FIELDS.some((key) => profile[key] != null)
}

export function MissingLimitsNotice({ profiles, locale }: {
  profiles: Pick<AquaProfile, 'code' | 'name' | (typeof WATER_LIMIT_FIELDS)[number]>[]
  locale: Locale
}) {
  const missing = profiles.filter((p) => !hasWaterQualityLimits(p))
  if (missing.length === 0) return null
  const names = [...new Set(missing.map((p) => p.name || p.code))].join(', ')
  return <Notice tone="warn">{t(locale, 'aqua.missingLimits', { profiles: names })}</Notice>
}

export type WaterBand = Partial<Record<(typeof MEASURES)[number][0], { min: number | null; max: number | null }>>

const METRIC_BOUNDS: Record<(typeof MEASURES)[number][0], { min?: keyof AquaProfile; max?: keyof AquaProfile }> = {
  tempC: { min: 'tempMinC', max: 'tempMaxC' },
  doMgL: { min: 'doMinMgL' },
  ph: { min: 'phMin', max: 'phMax' },
  salinityPsu: { min: 'salinityMinPsu', max: 'salinityMaxPsu' },
  nh3MgL: { max: 'nh3MaxMgL' },
  tanMgL: {},
}

/** Strictest water-quality band across all live (active/quarantined) cohorts in a water unit. */
export function strictestWaterBand(cohorts: AquaCohort[], profiles: AquaProfile[], unitId: string): WaterBand {
  const byVersion = new Map(profiles.map((p) => [p.versionId, p]))
  const live = cohorts.filter((c) => c.waterUnitId === unitId && (c.status === 'active' || c.status === 'quarantined'))
  const band: WaterBand = {}
  for (const [metric] of MEASURES) {
    const keys = METRIC_BOUNDS[metric]
    let min: number | null = null
    let max: number | null = null
    for (const c of live) {
      const p = byVersion.get(c.profileVersionId)
      if (!p) continue
      const pMin = keys.min ? (p[keys.min] as number | null) : null
      const pMax = keys.max ? (p[keys.max] as number | null) : null
      if (pMin != null) min = min == null ? pMin : Math.max(min, pMin)
      if (pMax != null) max = max == null ? pMax : Math.min(max, pMax)
    }
    if (min != null || max != null) band[metric] = { min, max }
  }
  return band
}

export function waterValueStatus(
  value: number | null,
  bounds: { min: number | null; max: number | null } | undefined,
): 'ok' | 'low' | 'high' {
  if (value == null || !bounds) return 'ok'
  if (bounds.min != null && value < bounds.min) return 'low'
  if (bounds.max != null && value > bounds.max) return 'high'
  return 'ok'
}

export default function AquaculturePanel({ farm, locale, costEnabled = false }: {
  farm: Farm
  locale: Locale
  /** The business module is on; cost targets also need a manager. */
  costEnabled?: boolean
}) {
  const [tab, setTab] = useState<Tab>('units')
  const [units, setUnits] = useState<WaterUnit[]>([])
  const [cohorts, setCohorts] = useState<AquaCohort[]>([])
  const [profiles, setProfiles] = useState<AquaProfile[]>([])
  const [err, setErr] = useState('')
  const canManage = atLeast(farm.role, 'supervisor')

  const load = useCallback(async () => {
    const [u, c, p] = await Promise.all([api.waterUnits(farm.id), api.aquaCohorts(farm.id), api.aquaProfiles(farm.id)])
    setUnits(u)
    setCohorts(c)
    setProfiles(p)
  }, [farm.id])

  useEffect(() => {
    load().catch((e) => setErr(message(e)))
  }, [load])

  const run = async (work: () => Promise<unknown>) => {
    setErr('')
    try {
      await work()
      await load()
      return true
    } catch (e) {
      setErr(message(e))
      return false
    }
  }

  const activeProfileCodes = new Set(cohorts.filter((c) => c.status === 'active').map((c) => c.profileCode))
  const relevantProfiles = activeProfileCodes.size > 0
    ? profiles.filter((p) => activeProfileCodes.has(p.code))
    : profiles

  return (
    <div className="space-y-4">
      <p className="muted text-sm">{t(locale, 'aqua.advisory')}</p>
      <MissingLimitsNotice profiles={relevantProfiles} locale={locale} />
      <SegmentedTabs<Tab> label={t(locale, 'nav.aquaculture')} value={tab} onChange={(v) => { setErr(''); setTab(v) }}
        tabs={(['units', 'water', 'prep', 'health', 'events', 'profiles'] as const).map((id) => ({ id, label: t(locale, `aqua.tab.${id}`) }))} />
      {err && <Notice tone="error">{err}</Notice>}
      {tab === 'units' && <UnitsTab farm={farm} locale={locale} units={units} cohorts={cohorts} profiles={profiles} canManage={canManage} run={run} />}
      {tab === 'water' && <WaterTab farm={farm} locale={locale} units={units} cohorts={cohorts} profiles={profiles} onError={setErr} />}
      {tab === 'prep' && <PondPrepLogSection farm={farm} locale={locale} units={units} cohorts={cohorts} onError={setErr} />}
      {tab === 'health' && <AquaHealthVisitsSection farm={farm} locale={locale} units={units} cohorts={cohorts} onError={setErr} />}
      {tab === 'events' && <EventsTab farm={farm} locale={locale} cohorts={cohorts} canManage={canManage} canSeeCost={costEnabled && atLeast(farm.role, 'manager')} run={run} onError={setErr} />}
      {tab === 'profiles' && <ProfileLimits farm={farm} locale={locale} profiles={profiles} onChanged={load} />}
    </div>
  )
}

type Run = (work: () => Promise<unknown>) => Promise<boolean>

function UnitsTab({ farm, locale, units, cohorts, profiles, canManage, run }: {
  farm: Farm; locale: Locale; units: WaterUnit[]; cohorts: AquaCohort[]; profiles: AquaProfile[]; canManage: boolean; run: Run
}) {
  const [unit, setUnit] = useState<Values>({})
  const [cohort, setCohort] = useState<Values>({})
  const [moving, setMoving] = useState<AquaCohort | null>(null)
  const [moveOptions, setMoveOptions] = useState<AquaProfile[]>([])
  const [moveTargetId, setMoveTargetId] = useState('')
  const [moveReason, setMoveReason] = useState('')
  const poly = cohort.cultureMode === 'polyculture'

  const openMove = async (c: AquaCohort) => {
    setMoving(c)
    setMoveTargetId('')
    setMoveReason('')
    const matching = profiles.filter((p) => p.commodityGroup === c.commodityGroup)
    const lists = await Promise.all(matching.map((p) => api.aquaProfileVersions(farm.id, p.id)))
    setMoveOptions(lists.flat().filter((v) => v.versionId !== c.profileVersionId))
  }

  const submitMove = async (e: FormEvent) => {
    e.preventDefault()
    if (!moving || !moveTargetId || !moveReason.trim()) return
    const ok = await run(() => api.moveAquaCohortProfile(farm.id, moving.id, moveTargetId, moveReason.trim()))
    if (ok) {
      setMoving(null)
      setMoveOptions([])
    }
  }
  const field = (values: Values, set: (v: Values) => void, key: string, label: string, props: Record<string, unknown> = {}) => (
    <label>{t(locale, label)}
      <input value={values[key] ?? ''} onChange={(e) => set({ ...values, [key]: e.target.value })} {...props} />
    </label>
  )

  const saveUnit = async (e: FormEvent) => {
    e.preventDefault()
    const ok = await run(() => api.createWaterUnit(farm.id, {
      code: unit.code, name: unit.name,
      unitType: unit.unitType ?? UNIT_TYPES[0], waterType: unit.waterType ?? WATER_TYPES[0],
      volumeM3: num(unit.volumeM3), areaM2: num(unit.areaM2), depthM: num(unit.depthM), lineLengthM: num(unit.lineLengthM),
    }))
    if (ok) setUnit({})
  }

  const saveCohort = async (e: FormEvent) => {
    e.preventDefault()
    const ok = await run(() => api.createAquaCohort(farm.id, {
      code: cohort.code, waterUnitId: cohort.waterUnitId, profileVersionId: cohort.profileVersionId,
      status: cohort.status ?? 'planned', cultureMode: cohort.cultureMode ?? 'monoculture',
      subSlotKey: poly ? cohort.subSlotKey : 'default',
      waterLayer: poly && cohort.waterLayer ? cohort.waterLayer : null,
      startDate: cohort.startDate,
      endDate: cohort.endDate || undefined,
      initialCount: num(cohort.initialCount), initialBiomassKg: num(cohort.initialBiomassKg),
    }))
    if (ok) setCohort({})
  }

  const positive = { type: 'number', min: '0.001', step: 'any' }
  return (
    <>
      {canManage && (
        <Card>
          <SectionHeader title={t(locale, 'aqua.newUnit')} />
          <form className="form-grid" onSubmit={(e) => void saveUnit(e)}>
            {field(unit, setUnit, 'code', 'aqua.code', { required: true, maxLength: 40 })}
            {field(unit, setUnit, 'name', 'aqua.name', { required: true, maxLength: 120 })}
            <label>{t(locale, 'aqua.unitType')}
              <select value={unit.unitType ?? UNIT_TYPES[0]} onChange={(e) => setUnit({ ...unit, unitType: e.target.value })}>
                {UNIT_TYPES.map((v) => <option key={v} value={v}>{t(locale, `aqua.unitTypeName.${v}`)}</option>)}
              </select>
            </label>
            <label>{t(locale, 'aqua.waterType')}
              <select value={unit.waterType ?? WATER_TYPES[0]} onChange={(e) => setUnit({ ...unit, waterType: e.target.value })}>
                {WATER_TYPES.map((v) => <option key={v} value={v}>{t(locale, `aqua.waterTypeName.${v}`)}</option>)}
              </select>
            </label>
            {field(unit, setUnit, 'volumeM3', 'aqua.volume', positive)}
            {field(unit, setUnit, 'areaM2', 'aqua.area', positive)}
            {field(unit, setUnit, 'depthM', 'aqua.depth', positive)}
            {field(unit, setUnit, 'lineLengthM', 'aqua.lineLength', positive)}
            <Button type="submit" variant="primary">{t(locale, 'aqua.save')}</Button>
          </form>
        </Card>
      )}

      <SectionHeader title={t(locale, 'aqua.units')} />
      {units.length === 0 ? <EmptyState>{t(locale, 'aqua.noUnits')}</EmptyState> : (
        <TableCard>
          <thead><tr>{['aqua.code', 'aqua.name', 'aqua.unitType', 'aqua.waterType'].map((k) => <th key={k}>{t(locale, k)}</th>)}<th /></tr></thead>
          <tbody>
            {units.map((u) => (
              <tr key={u.id}>
                <td>{u.code}</td><td>{u.name}</td>
                <td>{t(locale, `aqua.unitTypeName.${u.unitType}`)}</td>
                <td>{t(locale, `aqua.waterTypeName.${u.waterType}`)}</td>
                <td className="text-right">
                  <PassportButton farmId={farm.id} assetType="water_unit" assetId={u.id} locale={locale} />
                </td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}

      {canManage && units.length > 0 && (
        <Card>
          <SectionHeader title={t(locale, 'aqua.newCohort')} />
          <form className="form-grid" onSubmit={(e) => void saveCohort(e)}>
            {field(cohort, setCohort, 'code', 'aqua.code', { required: true, maxLength: 40 })}
            <label>{t(locale, 'aqua.unit')}
              <select required value={cohort.waterUnitId ?? ''} onChange={(e) => setCohort({ ...cohort, waterUnitId: e.target.value })}>
                <option value="">{t(locale, 'aqua.choose')}</option>
                {units.filter((u) => u.active).map((u) => <option key={u.id} value={u.id}>{u.code} · {u.name}</option>)}
              </select>
            </label>
            <label>{t(locale, 'aqua.profile')}
              <select required value={cohort.profileVersionId ?? ''} onChange={(e) => setCohort({ ...cohort, profileVersionId: e.target.value })}>
                <option value="">{t(locale, 'aqua.choose')}</option>
                {profiles.map((p) => <option key={p.versionId} value={p.versionId}>{p.name}</option>)}
              </select>
            </label>
            <label>{t(locale, 'aqua.mode')}
              <select value={cohort.cultureMode ?? 'monoculture'} onChange={(e) => setCohort({ ...cohort, cultureMode: e.target.value })}>
                {['monoculture', 'polyculture'].map((v) => <option key={v} value={v}>{t(locale, `aqua.modeName.${v}`)}</option>)}
              </select>
            </label>
            {poly && field(cohort, setCohort, 'subSlotKey', 'aqua.slot', { required: true, maxLength: 40 })}
            {poly && (
              <label>{t(locale, 'aqua.waterLayer')}
                <select value={cohort.waterLayer ?? ''} onChange={(e) => setCohort({ ...cohort, waterLayer: e.target.value })}>
                  <option value="">{t(locale, 'aqua.waterLayerNone')}</option>
                  {['surface', 'midwater', 'bottom'].map((v) => <option key={v} value={v}>{t(locale, `aqua.waterLayerName.${v}`)}</option>)}
                </select>
              </label>
            )}
            {field(cohort, setCohort, 'startDate', 'aqua.startDate', { type: 'date', required: true })}
            {field(cohort, setCohort, 'endDate', 'aqua.endDate', { type: 'date', min: cohort.startDate })}
            {field(cohort, setCohort, 'initialCount', 'aqua.initialCount', { type: 'number', min: '1', step: '1' })}
            {field(cohort, setCohort, 'initialBiomassKg', 'aqua.initialBiomass', positive)}
            <label>
              <input type="checkbox" checked={cohort.status === 'active'} onChange={(e) => setCohort({ ...cohort, status: e.target.checked ? 'active' : 'planned' })} />
              {t(locale, 'aqua.startNow')}
            </label>
            <Button type="submit" variant="primary">{t(locale, 'aqua.save')}</Button>
          </form>
        </Card>
      )}

      <SectionHeader title={t(locale, 'aqua.cohorts')} />
      {cohorts.length === 0 ? <EmptyState>{t(locale, 'aqua.noCohorts')}</EmptyState> : (
        <TableCard>
          <thead>
            <tr>{['aqua.code', 'aqua.unit', 'aqua.profile', 'aqua.group', 'aqua.mode', 'aqua.slot', 'aqua.status', 'aqua.plannedHarvest'].map((k) => <th key={k}>{t(locale, k)}</th>)}<th /></tr>
          </thead>
          <tbody>
            {cohorts.map((c) => {
              const profile = profiles.find((p) => p.code === c.profileCode)
              return (
              <tr key={c.id}>
                <td>{c.code}</td>
                <td>{c.waterUnitCode} · {t(locale, `aqua.unitTypeName.${c.unitType}`)}</td>
                <td>
                  {c.profileCode} v{c.profileVersionNo}
                  {profile && !hasWaterQualityLimits(profile) && (
                    <div className="text-xs"><Badge tone="warn">{t(locale, 'aqua.missingLimitsBadge')}</Badge></div>
                  )}
                </td>
                <td>{t(locale, `aqua.groupName.${c.commodityGroup}`)}</td>
                <td>{t(locale, `aqua.modeName.${c.cultureMode}`)}</td>
                <td>
                  {c.subSlotKey}
                  {c.waterLayer && <div className="muted text-xs">{t(locale, `aqua.waterLayerName.${c.waterLayer}`)}</div>}
                </td>
                <td>
                  <Badge tone={c.status === 'quarantined' ? 'warn' : 'flag'}>{t(locale, `aqua.statusName.${c.status}`)}</Badge>
                  {c.densityStatus === 'exceeded' && <div className="text-xs"><Badge tone="warn">{t(locale, 'aqua.densityExceeded')}</Badge></div>}
                  {c.withdrawalActive && c.withdrawalUntilDate && (
                    <div className="muted text-xs">{t(locale, 'aqua.withdrawalUntil', { date: fmtDate(c.withdrawalUntilDate, locale) })}</div>
                  )}
                </td>
                <td>
                  {canManage && ['planned', 'active', 'quarantined'].includes(c.status) ? (
                    <input key={c.plannedHarvestOn ?? ''} type="date" aria-label={`${t(locale, 'aqua.plannedHarvest')} ${c.code}`}
                      min={c.startDate} defaultValue={c.plannedHarvestOn ?? ''}
                      onBlur={(e) => {
                        const value = e.target.value || null
                        if (value !== c.plannedHarvestOn) void run(() => api.setAquaPlannedHarvest(farm.id, c.id, value))
                      }} />
                  ) : c.plannedHarvestOn ? fmtDate(c.plannedHarvestOn, locale) : '—'}
                </td>
                <td>
                  {canManage && (NEXT[c.status] ?? []).map((s) => (
                    <Button key={s} onClick={() => void run(() => api.setAquaCohortStatus(farm.id, c.id, s))}>{t(locale, `aqua.action.${s}`)}</Button>
                  ))}
                  {canManage && ['planned', 'active', 'quarantined'].includes(c.status) && (
                    <Button onClick={() => void openMove(c)}>{t(locale, 'aqua.moveVersion')}</Button>
                  )}
                </td>
              </tr>
              )
            })}
          </tbody>
        </TableCard>
      )}

      {canManage && moving && (
        <Card>
          <SectionHeader title={t(locale, 'aqua.moveVersionTitle', { code: moving.code })} />
          <form className="form-grid" onSubmit={(e) => void submitMove(e)}>
            <label>{t(locale, 'aqua.profile')}
              <select required value={moveTargetId} onChange={(e) => setMoveTargetId(e.target.value)}>
                <option value="">{t(locale, 'aqua.choose')}</option>
                {moveOptions.map((v) => (
                  <option key={v.versionId} value={v.versionId}>
                    {v.code} v{v.versionNo} ({v.organizationId === null ? t(locale, 'aqua.scopeGlobal') : t(locale, 'aqua.scopeOrg')})
                  </option>
                ))}
              </select>
            </label>
            <label>{t(locale, 'aqua.moveReason')}
              <input
                required
                maxLength={500}
                value={moveReason}
                onChange={(e) => setMoveReason(e.target.value)}
                placeholder={t(locale, 'aqua.moveReasonPlaceholder')}
              />
            </label>
            <div className="row gap-2">
              <Button type="submit" variant="primary">{t(locale, 'aqua.confirmMove')}</Button>
              <Button type="button" onClick={() => setMoving(null)}>{t(locale, 'aqua.cancel')}</Button>
            </div>
          </form>
        </Card>
      )}
    </>
  )
}

function WaterTab({ farm, locale, units, cohorts, profiles, onError }: {
  farm: Farm; locale: Locale; units: WaterUnit[]; cohorts: AquaCohort[]; profiles: AquaProfile[]; onError: (e: string) => void
}) {
  const [unitId, setUnitId] = useState('')
  const [rows, setRows] = useState<WaterReading[]>([])
  const [values, setValues] = useState<Values>({})
  const band = unitId ? strictestWaterBand(cohorts, profiles, unitId) : {}

  const load = useCallback(async () => {
    setRows(unitId ? await api.waterReadings(farm.id, unitId) : [])
  }, [farm.id, unitId])

  useEffect(() => {
    load().catch((e) => onError(message(e)))
  }, [load, onError])

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    onError('')
    try {
      const measured = Object.fromEntries(MEASURES.map(([k]) => [k, num(values[k])]))
      await api.addWaterReading(farm.id, unitId, {
        ...measured,
        readingAt: new Date(values.readingAt ?? nowLocal()).toISOString(),
        source: values.source ?? 'manual',
        quality: Object.values(measured).every((v) => v === undefined) ? 'missing' : values.quality ?? 'measured',
      }, makeIdempotencyKey())
      setValues({})
      await load()
    } catch (ex) {
      onError(message(ex))
    }
  }

  return (
    <>
      <Card>
        <form className="form-grid" onSubmit={(e) => void submit(e)}>
          <label>{t(locale, 'aqua.unit')}
            <select required value={unitId} onChange={(e) => setUnitId(e.target.value)}>
              <option value="">{t(locale, 'aqua.choose')}</option>
              {units.map((u) => <option key={u.id} value={u.id}>{u.code} · {u.name}</option>)}
            </select>
          </label>
          <label>{t(locale, 'aqua.readingAt')}
            <input type="datetime-local" required value={values.readingAt ?? nowLocal()} onChange={(e) => setValues({ ...values, readingAt: e.target.value })} />
          </label>
          {MEASURES.map(([k, label]) => (
            <label key={k}>{t(locale, label)}
              <input type="number" step="any" min={k === 'tempC' ? -5 : 0} value={values[k] ?? ''} onChange={(e) => setValues({ ...values, [k]: e.target.value })} />
            </label>
          ))}
          <label>{t(locale, 'aqua.source')}
            <select value={values.source ?? 'manual'} onChange={(e) => setValues({ ...values, source: e.target.value })}>
              {SOURCES.map((v) => <option key={v} value={v}>{t(locale, `aqua.sourceName.${v}`)}</option>)}
            </select>
          </label>
          <label>{t(locale, 'aqua.quality')}
            <select value={values.quality ?? 'measured'} onChange={(e) => setValues({ ...values, quality: e.target.value })}>
              {QUALITIES.map((v) => <option key={v} value={v}>{t(locale, `aqua.qualityName.${v}`)}</option>)}
            </select>
          </label>
          <p className="muted text-xs">{t(locale, 'aqua.blankHelp')}</p>
          <Button type="submit" variant="primary" disabled={!unitId}>{t(locale, 'aqua.save')}</Button>
        </form>
      </Card>
      {rows.length === 0 ? <EmptyState>{t(locale, 'aqua.noReadings')}</EmptyState> : (
        <>
          <WaterUnitChart readings={rows} band={band} locale={locale} />
          <TableCard>
          <thead>
            <tr>{['aqua.readingAt', ...MEASURES.map(([, l]) => l), 'aqua.source', 'aqua.quality'].map((k) => <th key={k}>{t(locale, k)}</th>)}</tr>
          </thead>
          <tbody>
            {rows.map((r) => (
              <tr key={r.id}>
                <td>{new Date(r.readingAt).toLocaleString(locale)}</td>
                {MEASURES.map(([k]) => {
                  const status = r.source === 'simulated' ? 'ok' : waterValueStatus(r[k], band[k])
                  return (
                    <td key={k}>
                      {r[k] === null ? '—' : fmtNum(r[k], locale)}
                      {status !== 'ok' && (
                        <div className="text-xs">
                          <Badge tone="warn">
                            {t(locale, status === 'low' ? 'aqua.belowMin' : 'aqua.aboveMax')}
                          </Badge>
                        </div>
                      )}
                    </td>
                  )
                })}
                <td>{t(locale, `aqua.sourceName.${r.source}`)}</td>
                <td>{t(locale, `aqua.qualityName.${r.quality}`)}</td>
              </tr>
            ))}
          </tbody>
        </TableCard>
        </>
      )}
    </>
  )
}

function EventsTab({ farm, locale, cohorts, canManage, canSeeCost, run, onError }: {
  farm: Farm; locale: Locale; cohorts: AquaCohort[]; canManage: boolean
  canSeeCost: boolean; run: Run; onError: (e: string) => void
}) {
  const latestLoad = useMemo(() => createLatest(), [])
  const [cohortId, setCohortId] = useState('')
  const [rows, setRows] = useState<CohortEvent[]>([])
  const [perf, setPerf] = useState<import('../types/api').CohortPerformance | null>(null)
  const [growth, setGrowth] = useState<import('../types/api').AquaGrowth | null>(null)
  const [feedItems, setFeedItems] = useState<InvItem[]>([])
  const [unsettled, setUnsettled] = useState<AquaUnsettledFeedingsResponse>({ feedings: [], unlinkedIssues: [] })
  const [values, setValues] = useState<Values>({})
  const [grades, setGrades] = useState<Array<{ sizeClass: string; weightKg: string; countQty: string }>>([])
  const [settling, setSettling] = useState(false)
  const cohort = cohorts.find((c) => c.id === cohortId)
  const types = eventTypesFor(cohort)
  const type = values.eventType && types.includes(values.eventType) ? values.eventType : types[0]
  const isHarvest = type === 'cutting_harvest' || type === 'full_harvest'

  const load = useCallback(async () => {
    const isLatest = latestLoad.next()
    if (!cohortId) {
      setRows([])
      setPerf(null)
      setGrowth(null)
      return
    }
    const [ev, pf, gr] = await Promise.all([
      api.cohortEvents(farm.id, cohortId),
      api.aquaCohortPerformance(farm.id, cohortId).catch(() => null),
      api.aquaCohortGrowth(farm.id, cohortId).catch(() => null),
    ])
    if (!isLatest()) return
    setRows(ev)
    setPerf(pf)
    setGrowth(gr)
  }, [farm.id, cohortId, latestLoad])

  const loadSupport = useCallback(async () => {
    try {
      const items = await api.invItems(farm.id)
      setFeedItems(items.filter((i) => i.category === 'feed' && i.uomCode === 'kg'))
    } catch (e) {
      setFeedItems([])
      onError(message(e))
    }
    if (canManage) {
      try {
        setUnsettled(await api.aquaUnsettledFeedings(farm.id))
      } catch (e) {
        setUnsettled({ feedings: [], unlinkedIssues: [] })
        onError(message(e))
      }
    }
  }, [farm.id, canManage, onError])

  useEffect(() => {
    load().catch((e) => onError(message(e)))
  }, [load, onError])

  useEffect(() => {
    void loadSupport()
  }, [loadSupport])

  const counted = ['stocking', 'mortality', 'cutting_harvest', 'full_harvest'].includes(type)
  const input = (key: string, label: string, props: Record<string, unknown> = {}) => (
    <label>{t(locale, label)}
      <input value={values[key] ?? ''} onChange={(e) => setValues({ ...values, [key]: e.target.value })} {...props} />
    </label>
  )

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    const weighed = counted || type === 'feeding' || type === 'drying_yield'
    const cleanGrades = isHarvest
      ? grades
          .filter((g) => g.sizeClass.trim() !== '' && g.weightKg.trim() !== '')
          .map((g) => ({
            sizeClass: g.sizeClass.trim(),
            weightKg: Number(g.weightKg),
            countQty: num(g.countQty),
          }))
      : []
    const ok = await run(() => api.addCohortEvent(farm.id, cohortId, {
      eventType: type,
      eventAt: new Date(values.eventAt ?? nowLocal()).toISOString(),
      countQty: counted ? num(values.countQty) : undefined,
      weightKg: weighed ? num(values.weightKg) : undefined,
      avgWeightG: type === 'sampling' ? num(values.avgWeightG) : undefined,
      moisturePct: type === 'drying_yield' ? num(values.moisturePct) : undefined,
      withdrawalDays: type === 'treatment' ? num(values.withdrawalDays) : undefined,
      notes: values.notes?.trim() || undefined,
      correctsEventId: values.correctsEventId || undefined,
      itemId: type === 'feeding' && values.itemId ? values.itemId : undefined,
      grades: cleanGrades.length > 0 ? cleanGrades : undefined,
    }, makeIdempotencyKey()))
    if (ok) {
      setValues({})
      setGrades([])
      await Promise.all([load(), loadSupport()]).catch((ex) => onError(message(ex)))
    }
  }

  const settle = async (eventId: string, body: Record<string, unknown>) => {
    setSettling(true)
    try {
      const ok = await run(() => api.settleAquaFeeding(farm.id, eventId, body, makeIdempotencyKey()))
      if (ok) {
        await Promise.all([load(), loadSupport()])
      }
    } finally {
      setSettling(false)
    }
  }

  const quantity = { type: 'number', min: '0', step: 'any' }
  return (
    <>
      <Card>
        <form className="form-grid" onSubmit={(e) => void submit(e)}>
          <label>{t(locale, 'aqua.cohort')}
            <select required value={cohortId} onChange={(e) => { setCohortId(e.target.value); setValues({}) }}>
              <option value="">{t(locale, 'aqua.choose')}</option>
              {cohorts.map((c) => <option key={c.id} value={c.id}>{c.code} · {c.profileCode} · {c.waterUnitCode}</option>)}
            </select>
          </label>
          <label>{t(locale, 'aqua.eventType')}
            <select value={type} disabled={!!values.correctsEventId} onChange={(e) => setValues({ ...values, eventType: e.target.value })}>
              {types.map((v) => <option key={v} value={v}>{t(locale, `aqua.eventName.${v}`)}</option>)}
            </select>
          </label>
          <label>{t(locale, 'aqua.eventAt')}
            <input type="datetime-local" required value={values.eventAt ?? nowLocal()} onChange={(e) => setValues({ ...values, eventAt: e.target.value })} />
          </label>
          {type === 'feeding' && (
            <label>{t(locale, 'aqua.feed.item')}
              <select value={values.itemId ?? ''} onChange={(e) => setValues({ ...values, itemId: e.target.value })}>
                <option value="">{t(locale, 'aqua.feed.notInList')}</option>
                {feedItems.map((item) => (
                  <option key={item.id} value={item.id}>{item.code} · {item.name}</option>
                ))}
              </select>
            </label>
          )}
          {counted && input('countQty', 'aqua.count', { type: 'number', min: '1', step: '1' })}
          {(counted || type === 'feeding' || type === 'drying_yield') && input('weightKg', 'aqua.weight', { ...quantity, required: !counted })}
          {type === 'sampling' && input('avgWeightG', 'aqua.avgWeight', { ...quantity, min: '0.001', required: true })}
          {type === 'drying_yield' && input('moisturePct', 'aqua.moisture', { ...quantity, max: '100', required: true })}
          {type === 'treatment' && input('withdrawalDays', 'aqua.withdrawalDays', { type: 'number', min: '0', step: '1', required: true })}
          {input('notes', 'aqua.notes', { maxLength: 2000, required: type === 'treatment' })}
          {isHarvest && (
            <div className="stack gap-2">
              <div className="row gap-2">
                <span className="text-sm font-medium">{t(locale, 'aqua.grades')}</span>
                <Button
                  type="button"
                  onClick={() => setGrades([...grades, { sizeClass: '', weightKg: '', countQty: '' }])}
                >
                  {t(locale, 'aqua.addGrade')}
                </Button>
              </div>
              {grades.map((g, idx) => (
                <div key={idx} className="row gap-2">
                  <input
                    placeholder={t(locale, 'aqua.gradeSize')}
                    maxLength={40}
                    value={g.sizeClass}
                    onChange={(e) => setGrades(grades.map((x, i) => (i === idx ? { ...x, sizeClass: e.target.value } : x)))}
                  />
                  <input
                    type="number"
                    step="any"
                    min="0.001"
                    placeholder={t(locale, 'aqua.weight')}
                    value={g.weightKg}
                    onChange={(e) => setGrades(grades.map((x, i) => (i === idx ? { ...x, weightKg: e.target.value } : x)))}
                  />
                  <input
                    type="number"
                    step="1"
                    min="1"
                    placeholder={t(locale, 'aqua.count')}
                    value={g.countQty}
                    onChange={(e) => setGrades(grades.map((x, i) => (i === idx ? { ...x, countQty: e.target.value } : x)))}
                  />
                  <Button type="button" onClick={() => setGrades(grades.filter((_, i) => i !== idx))}>
                    {t(locale, 'aqua.remove')}
                  </Button>
                </div>
              ))}
            </div>
          )}
          {values.correctsEventId && <Notice tone="warn">{t(locale, 'aqua.correcting')}</Notice>}
          <Button type="submit" variant="primary" disabled={!cohortId}>{t(locale, 'aqua.save')}</Button>
        </form>
      </Card>
      {cohort && <ReferencePriceCard farmId={farm.id} commodityCode={cohort.profileCode} locale={locale} />}
      {cohort && perf && (
        <CohortPerformanceCard
          cohortCode={cohort.code}
          usesFeed={cohort.usesFeed}
          data={perf}
          growth={growth}
          locale={locale}
        />
      )}
      {cohort && cohort.status !== 'cancelled' && (
        // remounted when the cohort closes, so the targets lock without a reload
        <CycleTargetsForm key={`${cohort.id}:${cohort.status}`} farmId={farm.id} type="aqua_cohort" subjectId={cohort.id}
          locale={locale} canEdit={canManage} canSeeCost={canSeeCost} />
      )}
      {cohort?.status === 'harvested' && (
        <CycleScorecard farmId={farm.id} type="aqua_cohort" subjectId={cohort.id} locale={locale} canRevise={canManage} />
      )}
      {canManage && (
        <AquaUnsettledFeedingsView
          locale={locale}
          feedings={unsettled.feedings}
          unlinkedIssues={unsettled.unlinkedIssues}
          canSettle={canManage}
          busy={settling}
          onSettle={settle}
        />
      )}
      {rows.length === 0 ? <EmptyState>{t(locale, 'aqua.noEvents')}</EmptyState> : (
        <TableCard>
          <thead>
            <tr>{['aqua.eventAt', 'aqua.eventType', 'aqua.count', 'aqua.weight', 'aqua.feed.askedIssued', 'aqua.lot', 'aqua.notes'].map((k) => <th key={k}>{t(locale, k)}</th>)}<th /></tr>
          </thead>
          <tbody>
            {rows.map((r) => {
              const gradedKg = (r.grades ?? []).reduce((sum, g) => sum + g.weightKg, 0)
              const ungradedKg = r.weightKg != null && (r.grades ?? []).length > 0
                ? Math.max(0, Math.round((r.weightKg - gradedKg) * 1000) / 1000)
                : null
              return (
              <tr key={r.id}>
                <td>{new Date(r.eventAt).toLocaleString(locale)}</td>
                <td>{t(locale, `aqua.eventName.${r.eventType}`)}</td>
                <td>{r.countQty === null ? '—' : fmtNum(r.countQty, locale)}</td>
                <td>{r.weightKg === null ? '—' : fmtNum(r.weightKg, locale)}</td>
                <td>
                  {r.eventType === 'feeding' ? (
                    <div className="stack gap-1">
                      <AquaStockBadge status={r.stockStatus} locale={locale} />
                      {r.requestedKg !== null && (
                        <span className="text-xs muted">
                          {fmtNum(r.requestedKg, locale)} / {fmtNum(r.issuedKg ?? 0, locale)} kg
                        </span>
                      )}
                    </div>
                  ) : '—'}
                </td>
                <td>
                  {r.lotCode ? (
                    <div className="stack gap-1">
                      <span className="text-sm">{r.lotCode}</span>
                      {r.lotStatus && <Badge tone={r.lotStatus === 'quarantined' ? 'warn' : 'flag'}>{r.lotStatus}</Badge>}
                      {(r.grades ?? []).length > 0 && (
                        <div className="text-xs muted">
                          {r.grades.map((g) => `${g.sizeClass}: ${fmtNum(g.weightKg, locale)} kg`).join(' · ')}
                          {ungradedKg !== null && ungradedKg > 0 && ` · ${t(locale, 'aqua.ungraded')}: ${fmtNum(ungradedKg, locale)} kg`}
                        </div>
                      )}
                    </div>
                  ) : '—'}
                </td>
                <td>{r.notes ?? '—'}</td>
                <td>
                  {r.eventType === 'mortality' && !r.superseded && (
                    <span className="inline-flex flex-wrap items-center gap-2">
                      <LossStatusBadge status={r.lossStatus} locale={locale} />
                      <AddPhotoButton farmId={farm.id} subjectType="aqua_event" recordId={r.id} locale={locale} />
                    </span>
                  )}
                  {r.superseded && <LossStatusBadge status={r.lossStatus === 'rejected' ? 'rejected' : null} locale={locale} />}
                  {r.superseded
                    ? <Badge tone="warn">{t(locale, 'aqua.superseded')}</Badge>
                    : <Button onClick={() => setValues({ correctsEventId: r.id, eventType: r.eventType })}>{t(locale, 'aqua.correct')}</Button>}
                </td>
              </tr>
              )
            })}
          </tbody>
        </TableCard>
      )}
    </>
  )
}
