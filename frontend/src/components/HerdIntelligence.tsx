import { atLeast } from '../lib/roles'
import HerdCycleSection from './cycles/HerdCycleSection'
import { useEffect, useState, type FormEvent, type ReactNode } from 'react'
import { AlertTriangle, Beef, Lock, Plus, Warehouse } from 'lucide-react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import {
  canManageHerds, hasWithdrawalConflict, herdKpis, penIsHot, rationState, SPECIES, WITHDRAWAL_CONFLICT,
  type HerdKpiValues,
} from '../lib/herd'
import { fmtDate, fmtNum } from '../lib/locale'
import type {
  Alert, AnimalGroup, Farm, GroupAnalytics, HerdPerformance, InvItem, LivestockEvent, Pen, PenAnalytics,
  QuarantineHold, Ration, SpeciesProfileOption,
} from '../types/api'
import TraceDrawer from './TraceDrawer'
import { PassportButton } from './AssetPassportDrawer'
import UnconfirmedNotice from './UnconfirmedNotice'
import { Badge, Button, EmptyState, KpiCard, Notice, Progress, SlideOverDrawer, TableCard, useConfirm } from './ui'
import { AddPhotoButton, LossStatusBadge } from './LossPhoto'
import { farmTodayIso } from '../lib/farmDate'

const message = (e: unknown) => (e instanceof Error ? e.message : String(e))
const dash = (v: number | null, locale: Locale) => (v === null ? '—' : fmtNum(v, locale))

export function HerdKpis({ kpis, locale }: { kpis: HerdKpiValues; locale: Locale }) {
  return (
    <div className="kpi-grid">
      <KpiCard icon={Beef} label={t(locale, 'herd.kpiHerds')} value={dash(kpis.herds, locale)} />
      <KpiCard icon={Warehouse} label={t(locale, 'herd.kpiHeads')} value={dash(kpis.heads, locale)} />
      <KpiCard icon={Lock} tone="warn" label={t(locale, 'herd.kpiHeld')} value={dash(kpis.held, locale)} />
      <KpiCard icon={AlertTriangle} tone="bad" label={t(locale, 'herd.kpiAlerting')} value={dash(kpis.alerting, locale)} />
    </div>
  )
}

/** A badge that opens the calculation trace behind it, when there is one. */
function TracePill({ runId, tone, onTrace, children }: {
  runId: string | null | undefined; tone: string; onTrace: (runId: string) => void; children: ReactNode
}) {
  const badge = <Badge tone={tone}>{children}</Badge>
  if (!runId) return badge
  return <button type="button" className="map-link-btn" onClick={() => onTrace(runId)}>{badge}</button>
}

const PILL_TONE = { nodata: 'nodata', alert: 'STRESS', incomplete: 'nodata', ok: 'OK' } as const

function RationPill({ row, locale, onTrace }: {
  row: GroupAnalytics | undefined; locale: Locale; onTrace: (runId: string) => void
}) {
  const state = rationState(row)
  const text = state === 'alert' ? row!.activeCodes.map((c) => t(locale, `alertCode.${c}`)).join(', ')
    : t(locale, `herd.ration.${state}`)
  return (
    <>
      <TracePill runId={row?.runId} tone={PILL_TONE[state]} onTrace={onTrace}>{text}</TracePill>
      {row?.moduleVersion != null && <NutrientBadges row={row} locale={locale} onTrace={onTrace} />}
    </>
  )
}

/** Which ration model judged the herd and, for dry matter runs, actual against planned supply. */
export function NutrientBadges({ row, locale, onTrace }: {
  row: GroupAnalytics; locale: Locale; onTrace: (runId: string) => void
}) {
  const figure = (v: number | null) => (v == null ? '—' : fmtNum(v, locale, 1))
  const balance = (key: string, actual: number | null, target: number | null, short: string) =>
    target == null ? null : (
      <Badge tone={row.activeCodes.includes(short) ? 'STRESS' : 'nodata'}>
        {t(locale, `herd.nutrient.${key}`, { actual: figure(actual), target: figure(target) })}
      </Badge>
    )
  const badges = (
    <span className="flex flex-wrap gap-1">
      <Badge tone="nodata">{t(locale, row.moduleVersion === 2 || (row.moduleVersion === 3 && row.targetDmiKg != null) ? 'herd.nutrient.v2' : 'herd.nutrient.v1')}</Badge>
      {balance('dmi', row.dmiKg, row.targetDmiKg, 'DMI_DEFICIT')}
      {balance('cp', row.cpKg, row.targetCpKg, 'PROTEIN_DEFICIT')}
      {balance(row.energyBasis === 'TDN' ? 'tdn' : 'me', row.energy, row.targetEnergy, 'ENERGY_DEFICIT')}
    </span>
  )
  return row.runId
    ? <button type="button" className="map-link-btn" onClick={() => onTrace(row.runId!)}>{badges}</button>
    : badges
}

function HoldBadges({ group, alerts, locale }: { group: AnimalGroup; alerts: Alert[]; locale: Locale }) {
  return (
    <>
      {group.quarantined && <Badge tone="STRESS">{t(locale, 'herd.quarantine')}</Badge>}
      {group.withdrawalUntil && (
        <Badge tone="STRESS">{t(locale, 'herd.withdrawalUntil', { date: fmtDate(group.withdrawalUntil, locale) })}</Badge>
      )}
      {hasWithdrawalConflict(group.id, alerts) && (
        <Badge tone="CRITICAL">{t(locale, `alertCode.${WITHDRAWAL_CONFLICT}`)}</Badge>
      )}
    </>
  )
}

export function HerdsTable({ farmId, groups, analytics, pens, alerts, locale, onOpen, onTrace }: {
  farmId?: string; groups: AnimalGroup[]; analytics: GroupAnalytics[]; pens: PenAnalytics[]; alerts: Alert[]; locale: Locale
  onOpen: (groupId: string) => void; onTrace: (runId: string) => void
}) {
  if (groups.length === 0) return <EmptyState icon={Beef}>{t(locale, 'herd.noHerds')}</EmptyState>
  return (
    <TableCard className="bench-table">
      <thead>
        <tr>{['herd', 'species', 'pen', 'head', 'holds', 'rationStatus'].map((k) => <th key={k}>{t(locale, `herd.${k}`)}</th>)}<th /></tr>
      </thead>
      <tbody>
        {groups.map((g) => (
          <tr key={g.id}>
            <td><button type="button" className="map-link-btn" onClick={() => onOpen(g.id)}>{g.code} · {g.name}</button></td>
            <td>{t(locale, `herd.speciesName.${g.species}`)}</td>
            <td>{pens.find((p) => p.penId === g.penId)?.code ?? '—'}</td>
            <td>{fmtNum(g.headCount, locale)}</td>
            <td><HoldBadges group={g} alerts={alerts} locale={locale} /></td>
            <td><RationPill row={analytics.find((a) => a.groupId === g.id)} locale={locale} onTrace={onTrace} /></td>
            <td className="text-right">{farmId && <PassportButton farmId={farmId} assetType="herd" assetId={g.id} locale={locale} />}</td>
          </tr>
        ))}
      </tbody>
    </TableCard>
  )
}

export function PensTable({ pens, groups, quarantinePens, canManage, locale, onTrace, onEditArea }: {
  pens: PenAnalytics[]; groups: AnimalGroup[]; quarantinePens: Set<string>; canManage: boolean; locale: Locale
  onTrace: (runId: string) => void; onEditArea: (pen: PenAnalytics) => void
}) {
  if (pens.length === 0) return <EmptyState icon={Warehouse}>{t(locale, 'herd.noPens')}</EmptyState>
  return (
    <TableCard className="bench-table">
      <thead>
        <tr>{['pen', 'area', 'occupants', 'heat', 'space'].map((k) => <th key={k}>{t(locale, `herd.${k}`)}</th>)}</tr>
      </thead>
      <tbody>
        {pens.map((p) => {
          const use = p.stocking?.utilizationRatio ?? null
          return (
            <tr key={p.penId}>
              <td>
                {p.code} · {p.name}{' '}
                {quarantinePens.has(p.penId) && <Badge tone="STRESS">{t(locale, 'herd.quarantinePen')}</Badge>}
              </td>
              <td>
                {p.areaM2 === null ? '—' : `${fmtNum(p.areaM2, locale)} m²`}{' '}
                {canManage && <Button onClick={() => onEditArea(p)}>{t(locale, 'herd.editArea')}</Button>}
              </td>
              <td>{groups.filter((g) => g.penId === p.penId && g.headCount > 0).map((g) => g.code).join(', ') || '—'}</td>
              <td>
                <TracePill runId={p.thi?.runId} onTrace={onTrace}
                  tone={p.sensorAttached === false ? 'nodata' : p.thi?.maxThi == null ? 'nodata' : penIsHot(p) ? 'STRESS' : 'OK'}>
                  {p.sensorAttached === false
                    ? t(locale, 'herd.sensorDetached')
                    : p.thi?.maxThi == null ? t(locale, 'herd.ration.nodata') : `THI ${fmtNum(p.thi.maxThi, locale, 1)}`}
                </TracePill>
                {p.forecastWarning && (
                  <span title={t(locale, 'herd.forecastWarnTitle')
                    .replace('{thi}', fmtNum(p.forecastWarning.projectedThi, locale, 1))
                    .replace('{threshold}', fmtNum(p.forecastWarning.thresholdThi, locale, 1))
                    .replace('{date}', fmtDate(p.forecastWarning.forecastDate, locale))}>
                    {' '}
                    <Badge tone={p.forecastWarning.severity === 'CRITICAL' ? 'STRESS' : 'WARNING'}>
                      {t(locale, 'herd.forecastWarn')
                        .replace('{date}', fmtDate(p.forecastWarning.forecastDate, locale))
                        .replace('{thi}', fmtNum(p.forecastWarning.projectedThi, locale, 1))}
                    </Badge>
                  </span>
                )}
              </td>
              <td className="w-48">
                <TracePill runId={p.stocking?.runId} onTrace={onTrace}
                  tone={use === null ? 'nodata' : use > 1 ? 'STRESS' : 'OK'}>
                  {use === null ? t(locale, 'herd.ration.nodata') : `${Math.round(use * 100)}%`}
                </TracePill>
                {use !== null && <Progress label={t(locale, 'herd.space')} tone={use > 1 ? 'bad' : 'ok'} value={Math.min(use, 1)} />}
              </td>
            </tr>
          )
        })}
      </tbody>
    </TableCard>
  )
}

export function HerdTimeline({ events, locale, farmId }: { events: LivestockEvent[]; locale: Locale; farmId?: string }) {
  if (events.length === 0) return <p className="muted">{t(locale, 'herd.noEvents')}</p>
  return (
    <ul>
      {events.map((e) => (
        <li key={e.id}>
          <strong>{t(locale, `herd.event.${e.type}`)}</strong> · {fmtDate(e.observedAt, locale)}
          {e.head !== null && ` · ${fmtNum(e.head, locale)} ${t(locale, 'herd.headUnit')}`}
          {e.quantity !== null && ` · ${fmtNum(e.quantity, locale)} ${e.uom ?? ''}`}
          {e.item && ` · ${e.item}`}
          {e.lossStatus && <> <LossStatusBadge status={e.lossStatus} locale={locale} /></>}
          {farmId && e.type === 'mortality' && (
            <> <AddPhotoButton farmId={farmId} subjectType="livestock_event" recordId={e.id} locale={locale} /></>
          )}
        </li>
      ))}
    </ul>
  )
}

interface Detail {
  events: LivestockEvent[]; holds: QuarantineHold[]; ration: Ration[]; performance: HerdPerformance | null
}

function HerdDrawer({ farm, group, canManage, canSeeCost, alerts, locale, onClose, onChanged }: {
  farm: Farm; group: AnimalGroup; canManage: boolean; canSeeCost: boolean; alerts: Alert[]; locale: Locale
  onClose: () => void; onChanged: () => void
}) {
  const [ask, dialog] = useConfirm(locale)
  const [detail, setDetail] = useState<Detail | null>(null)
  const [items, setItems] = useState<InvItem[]>([])
  const [reason, setReason] = useState('')
  const [itemId, setItemId] = useState('')
  const [kg, setKg] = useState('')
  const [validFrom, setValidFrom] = useState(() => new Date().toLocaleDateString('en-CA', { timeZone: farm.timezone }))
  const [err, setErr] = useState('')
  const [busy, setBusy] = useState(false)
  const [revision, setRevision] = useState(0)
  const editable = canManage && !group.closedOn
  const open = detail?.holds.find((h) => h.releasedAt === null)

  useEffect(() => {
    let current = true
    Promise.all([api.groupEvents(farm.id, group.id), api.groupHolds(farm.id, group.id),
      api.groupRation(farm.id, group.id), api.groupPerformance(farm.id, group.id)])
      .then(([events, holds, ration, performance]) => { if (current) setDetail({ events, holds, ration, performance }) })
      .catch((e) => { if (current) setErr(message(e)) })
    return () => { current = false }
  }, [farm.id, group.id, revision])

  useEffect(() => {
    if (!canManage) return
    // without the inventory module there are no feed items to choose from; the rest of the drawer still works
    api.invItems(farm.id).then((rows) => setItems(rows.filter((i) => i.category === 'feed'))).catch(() => setItems([]))
  }, [farm.id, canManage])

  const act = async (work: () => Promise<unknown>) => {
    setBusy(true)
    setErr('')
    try {
      await work()
      setReason('')
      setKg('')
      setRevision((n) => n + 1)
      onChanged()
    } catch (e) { setErr(message(e)) } finally { setBusy(false) }
  }
  const submit = (event: FormEvent, work: () => Promise<unknown>) => {
    event.preventDefault()
    void act(work)
  }
  const now = () => new Date().toISOString()
  const perf = detail?.performance

  return (
    <SlideOverDrawer title={`${group.code} · ${group.name}`} closeLabel={t(locale, 'common.close')} onClose={onClose}>
      {err && <Notice tone="error">{err}</Notice>}
      <HoldBadges group={group} alerts={alerts} locale={locale} />

      <h4>{t(locale, 'herd.quarantine')}</h4>
      {open && <p>{open.reason} · {fmtDate(open.startsAt, locale)}</p>}
      {editable && detail && (open ? (
        <Button disabled={busy} onClick={async () => {
          if (await ask(t(locale, 'ui.confirmReleaseQuarantine', { name: group.code }))) await act(() => api.releaseQuarantine(farm.id, group.id, { at: now() }))
        }}>
          {t(locale, 'herd.release')}
        </Button>
      ) : (
        <form className="form-grid" onSubmit={(e) => submit(e, () => api.quarantine(farm.id, group.id, { reason: reason.trim(), at: now() }))}>
          <label>{t(locale, 'herd.reason')}<input required maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} /></label>
          <Button type="submit" disabled={busy || !reason.trim()}>{t(locale, 'herd.hold')}</Button>
        </form>
      ))}

      <h4>{t(locale, 'herd.activeRation')}</h4>
      {detail && (detail.ration.length === 0 ? <p className="muted">{t(locale, 'herd.noRation')}</p> : (
        <ul>
          {detail.ration.map((r) => (
            <li key={r.itemId}>
              {r.itemCode}: {fmtNum(r.kgPerHeadDay, locale)} kg/{t(locale, 'herd.headUnit')} · {fmtNum(r.kgPerDay, locale)} kg/{t(locale, 'herd.day')} · {fmtDate(r.validFrom, locale)}
            </li>
          ))}
        </ul>
      ))}
      {editable && items.length > 0 && (
        <form className="form-grid" onSubmit={(e) => submit(e, () => api.planLivestockRation(farm.id,
          { groupId: group.id, itemId, kgPerHeadDay: Number(kg), validFrom }))}>
          <label>{t(locale, 'herd.feedItem')}
            <select required value={itemId} onChange={(e) => setItemId(e.target.value)}>
              <option value="">—</option>
              {items.map((i) => <option key={i.id} value={i.id}>{i.code} · {i.name}</option>)}
            </select>
          </label>
          <label>{t(locale, 'herd.kgPerHeadDay')}<input type="number" min="0" step="0.0001" required value={kg} onChange={(e) => setKg(e.target.value)} /></label>
          <label>{t(locale, 'herd.validFrom')}<input type="date" required value={validFrom} onChange={(e) => setValidFrom(e.target.value)} /></label>
          <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'herd.setRation')}</Button>
        </form>
      )}

      <h4>{t(locale, 'herd.performance')}</h4>
      {perf && (
        <p>
          ADG: {perf.adgKg === null ? '—' : `${fmtNum(perf.adgKg, locale, 3)} kg/${t(locale, 'herd.day')}`} ·
          {' '}FCR: {perf.fcr === null ? '—' : fmtNum(perf.fcr, locale)}
        </p>
      )}

      <HerdCycleSection farmId={farm.id} group={group} canManage={canManage} canSeeCost={canSeeCost}
        timeZone={farm.timezone} locale={locale} onClosed={onChanged} />

      <h4>{t(locale, 'herd.timeline')}</h4>
      {detail && <HerdTimeline events={detail.events} locale={locale} farmId={farm.id} />}
      {dialog}
    </SlideOverDrawer>
  )
}

interface Data { groups: AnimalGroup[]; analytics: GroupAnalytics[]; pens: PenAnalytics[]; penRows: Pen[]; alerts: Alert[] }
const EMPTY: Data = { groups: [], analytics: [], pens: [], penRows: [], alerts: [] }
type Form = { kind: 'group' } | { kind: 'pen' } | { kind: 'area'; pen: PenAnalytics }

export function SpeciesProfileSelect({
  profiles,
  species,
  value,
  locale,
  onChange,
}: {
  profiles: SpeciesProfileOption[]
  species: string
  value: string
  locale: Locale
  onChange: (versionId: string) => void
}) {
  const matching = profiles.filter((p) => p.speciesKey === species)
  return (
    <label>
      {t(locale, 'herd.profile')} ({t(locale, 'common.optional')})
      <select value={value} onChange={(e) => onChange(e.target.value)}>
        <option value="">{t(locale, 'herd.profileNotSet')}</option>
        {matching.map((p) => (
          <option key={p.versionId} value={p.versionId}>
            {p.name} (v{p.version})
          </option>
        ))}
      </select>
    </label>
  )
}

function SetupDrawer({ farmId, timeZone, form, pens, locale, onClose, onSaved }: {
  farmId: string; timeZone?: string; form: Form; pens: PenAnalytics[]; locale: Locale; onClose: () => void; onSaved: () => void
}) {
  const [values, setValues] = useState<Record<string, string>>(
    form.kind === 'area' ? { areaM2: form.pen.areaM2 === null ? '' : String(form.pen.areaM2) } : { species: 'cattle', profileVersionId: '' })
  const [profileOptions, setProfileOptions] = useState<SpeciesProfileOption[]>([])
  const [err, setErr] = useState('')
  const [busy, setBusy] = useState(false)
  useEffect(() => {
    if (form.kind !== 'group') return
    let active = true
    api.livestockProfiles(farmId)
      .then((list) => { if (active) setProfileOptions(list) })
      .catch(() => { if (active) setProfileOptions([]) })
    return () => { active = false }
  }, [farmId, form.kind])
  const field = (key: string, type = 'text', required = true) => (
    <label key={key}>{t(locale, `herd.${key}`)}
      <input type={type} required={required} min={type === 'number' ? '0' : undefined} step={type === 'number' ? 'any' : undefined}
        value={values[key] ?? ''} onChange={(e) => setValues((v) => ({ ...v, [key]: e.target.value }))} />
    </label>
  )
  const save = async (event: FormEvent) => {
    event.preventDefault()
    setBusy(true)
    setErr('')
    try {
      if (form.kind === 'area') await api.setPenArea(farmId, form.pen.penId, { areaM2: Number(values.areaM2) })
      else if (form.kind === 'pen') {
        await api.createPen(farmId, {
          code: values.code, name: values.name, quarantine: values.quarantine === 'true',
          areaM2: values.areaM2 ? Number(values.areaM2) : null,
        })
      } else {
        const created = await api.createGroup(farmId, {
          code: values.code, name: values.name, species: values.species, penId: values.penId,
          initialHead: Number(values.initialHead),
          placedOn: values.species === 'poultry' && values.placedOn ? values.placedOn : null,
          hatchSetOn: values.species === 'poultry' && values.hatchSetOn ? values.hatchSetOn : null,
        })
        if (values.species === 'poultry' && values.placedOn && created?.id) {
          await api.setGroupPlacement(farmId, created.id, {
            placedOn: values.placedOn, placedAgeDays: values.placedAgeDays ? Number(values.placedAgeDays) : null,
          })
        }
        if (values.profileVersionId && created?.id) {
          await api.assignHerdProfile(farmId, created.id, {
            speciesProfileVersionId: values.profileVersionId,
            effectiveFrom: farmTodayIso(timeZone),
          })
        }
      }
      onSaved()
      onClose()
    } catch (e) { setErr(message(e)) } finally { setBusy(false) }
  }
  const title = t(locale, form.kind === 'area' ? 'herd.editArea' : form.kind === 'pen' ? 'herd.addPen' : 'herd.addHerd')
  return (
    <SlideOverDrawer title={title} closeLabel={t(locale, 'common.close')} onClose={onClose}>
      {err && <Notice tone="error">{err}</Notice>}
      <form onSubmit={(e) => void save(e)}>
        {form.kind !== 'area' && [field('code'), field('name')]}
        {form.kind === 'group' && (
          <>
            <label>{t(locale, 'herd.species')}
              <select value={values.species} onChange={(e) => setValues((v) => ({ ...v, species: e.target.value, profileVersionId: '' }))}>
                {SPECIES.map((s) => <option key={s} value={s}>{t(locale, `herd.speciesName.${s}`)}</option>)}
              </select>
            </label>
            <SpeciesProfileSelect
              profiles={profileOptions}
              species={values.species}
              value={values.profileVersionId ?? ''}
              locale={locale}
              onChange={(versionId) => setValues((v) => ({ ...v, profileVersionId: versionId }))}
            />
            <label>{t(locale, 'herd.pen')}
              <select required value={values.penId ?? ''} onChange={(e) => setValues((v) => ({ ...v, penId: e.target.value }))}>
                <option value="">—</option>
                {pens.map((p) => <option key={p.penId} value={p.penId}>{p.code} · {p.name}</option>)}
              </select>
            </label>
            {field('initialHead', 'number')}
            {values.species === 'poultry' && (
              <>
                {field('placedOn', 'date', false)}
                {field('hatchSetOn', 'date', false)}
              </>
            )}
          </>
        )}
        {form.kind !== 'group' && field('areaM2', 'number', form.kind === 'area')}
        {form.kind === 'pen' && (
          <label>
            <input type="checkbox" checked={values.quarantine === 'true'}
              onChange={(e) => setValues((v) => ({ ...v, quarantine: String(e.target.checked) }))} />
            {t(locale, 'herd.quarantinePen')}
          </label>
        )}
        <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'common.save')}</Button>
      </form>
    </SlideOverDrawer>
  )
}

export default function HerdIntelligence({ farm, tab, locale, costEnabled = false }: {
  farm: Farm; tab: 'herds' | 'pens'; locale: Locale; costEnabled?: boolean
}) {
  const [data, setData] = useState<Data>(EMPTY)
  const [scopes, setScopes] = useState<string[]>([])
  const [openId, setOpenId] = useState('')
  const [form, setForm] = useState<Form | null>(null)
  const [runId, setRunId] = useState('')
  const [err, setErr] = useState('')
  const [loading, setLoading] = useState(true)
  const [revision, setRevision] = useState(0)
  const canManage = canManageHerds(farm.role, scopes)
  const changed = () => setRevision((n) => n + 1)

  useEffect(() => {
    // a failed lookup only hides the buttons; the server checks every change anyway
    api.bootstrap().then((b) => setScopes(b.farms.find((f) => f.id === farm.id)?.scopes ?? [])).catch(() => setScopes([]))
  }, [farm.id])

  useEffect(() => {
    let current = true
    setErr('')
    Promise.all([api.animalGroups(farm.id), api.groupAnalytics(farm.id), api.penAnalytics(farm.id),
      api.pens(farm.id), api.alerts(farm.id)])
      .then(([groups, analytics, pens, penRows, alerts]) => {
        if (current) setData({ groups, analytics, pens, penRows, alerts })
      })
      .catch((e) => { if (current) setErr(message(e)) })
      .finally(() => { if (current) setLoading(false) })
    return () => { current = false }
  }, [farm.id, revision])

  const open = data.groups.find((g) => g.id === openId)
  const active = data.groups.filter((g) => !g.closedOn)
  const closed = data.groups.filter((g) => g.closedOn)
  return (
    <section className="page">
      <UnconfirmedNotice farmIds={[farm.id]} prefixes={['fauna.']} locale={locale} />
      {err && <Notice tone="error">{err}</Notice>}
      {loading ? <p className="muted">{t(locale, 'common.loading')}</p> : tab === 'herds' ? (
        <>
          <HerdKpis kpis={herdKpis(active, data.analytics, data.pens, data.alerts)} locale={locale} />
          {canManage && <Button icon={Plus} onClick={() => setForm({ kind: 'group' })}>{t(locale, 'herd.addHerd')}</Button>}
          <HerdsTable farmId={farm.id} groups={active} analytics={data.analytics} pens={data.pens} alerts={data.alerts}
            locale={locale} onOpen={setOpenId} onTrace={setRunId} />
          {closed.length > 0 && (
            <>
              <h3>{t(locale, 'cycle.closed.title')}</h3>
              <ul>
                {closed.map((g) => (
                  <li key={g.id}>
                    <button type="button" className="map-link-btn" onClick={() => setOpenId(g.id)}>{g.code} · {g.name}</button>
                    {' '}<span className="muted text-xs">{fmtDate(g.closedOn!, locale)}</span>
                  </li>
                ))}
              </ul>
            </>
          )}
        </>
      ) : (
        <>
          {canManage && <Button icon={Plus} onClick={() => setForm({ kind: 'pen' })}>{t(locale, 'herd.addPen')}</Button>}
          <PensTable pens={data.pens} groups={data.groups} canManage={canManage} locale={locale} onTrace={setRunId}
            quarantinePens={new Set(data.penRows.filter((p) => p.quarantine).map((p) => p.id))}
            onEditArea={(pen) => setForm({ kind: 'area', pen })} />
        </>
      )}
      {open && (
        <HerdDrawer key={open.id} farm={farm} group={open} canManage={canManage} alerts={data.alerts} locale={locale}
          canSeeCost={costEnabled && atLeast(farm.role, 'manager')}
          onClose={() => setOpenId('')} onChanged={changed} />
      )}
      {form && (
        <SetupDrawer farmId={farm.id} timeZone={farm.timezone} form={form} pens={data.pens} locale={locale} onClose={() => setForm(null)}
          onSaved={changed} />
      )}
      {runId && <TraceDrawer farmId={farm.id} runId={runId} locale={locale} onClose={() => setRunId('')} />}
    </section>
  )
}
