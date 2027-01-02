import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { fmtDate, fmtNum } from '../lib/locale'
import { t, type Locale } from '../i18n'
import { palette, ui } from '../theme/colors'
import type { AnimalGroup, Farm, ForageBudget, PaddockRest, ProductionCurve, TargetWeightPlan } from '../types/api'
import { ForageForms } from './ForageForms'
import { Badge, Button, Card, EmptyState, Notice, TableCard } from './ui'

const message = (e: unknown) => (e instanceof Error ? e.message : String(e))

function CurveSparkline({ curve }: { curve: ProductionCurve }) {
  const valid = curve.points.filter((p) => p.ratePerHead != null)
  if (valid.length === 0) return <span className="muted">—</span>
  const max = Math.max(...valid.map((p) => p.ratePerHead as number), curve.baselineRate ?? 0, 1)
  const w = 220
  const h = 48
  const step = curve.points.length > 1 ? w / (curve.points.length - 1) : w
  const pts = curve.points
    .map((p, i) => (p.ratePerHead == null ? null : `${(i * step).toFixed(1)},${(h - 4 - ((p.ratePerHead / max) * (h - 10))).toFixed(1)}`))
    .filter((v): v is string => v != null)
    .join(' ')
  const baseY = curve.baselineRate == null ? null : h - 4 - ((curve.baselineRate / max) * (h - 10))
  return (
    <svg width={w} height={h} viewBox={`0 0 ${w} ${h}`} aria-label={curve.product}>
      {baseY != null && (
        <line x1="0" y1={baseY} x2={w} y2={baseY} stroke={ui.line} strokeDasharray="3 3" />
      )}
      <polyline fill="none" stroke={palette.green800} strokeWidth="2" points={pts} />
    </svg>
  )
}

export function ProductionCurveView({ curve, locale }: { curve: ProductionCurve; locale: Locale }) {
  const tone = curve.alertAction === 'OPEN' ? 'bad' : curve.alertAction === 'RESOLVE' ? 'ok' : 'info'
  const label = curve.alertAction === 'OPEN'
    ? t(locale, 'lvsInsights.alertDrop')
    : curve.alertAction === 'RESOLVE'
      ? t(locale, 'lvsInsights.alertNormal')
      : t(locale, 'lvsInsights.alertNoData')
  return (
    <div className="flex flex-wrap items-center gap-4">
      <CurveSparkline curve={curve} />
      <div>
        <Badge tone={tone}>{label}</Badge>
        <div className="muted mt-1">
          {t(locale, 'lvsInsights.baseline')}: {curve.baselineRate == null ? '—' : `${fmtNum(curve.baselineRate, locale, 2)} ${curve.unit}`}
          {' · '}
          {t(locale, 'lvsInsights.latest')}: {curve.latestRate == null ? '—' : `${fmtNum(curve.latestRate, locale, 2)} ${curve.unit}`}
          {' · '}
          {t(locale, 'lvsInsights.drop')}: {curve.dropPct == null ? '—' : `${fmtNum(curve.dropPct, locale, 1)}%`}
        </div>
      </div>
    </div>
  )
}

export function TargetWeightPlanView({ plan, locale }: { plan: TargetWeightPlan; locale: Locale }) {
  const statusLabel = {
    on_track: t(locale, 'lvsInsights.statusOnTrack'),
    ready: t(locale, 'lvsInsights.statusReady'),
    no_recent_sample: t(locale, 'lvsInsights.statusStale'),
    no_gain: t(locale, 'lvsInsights.statusNoGain'),
    no_target: t(locale, 'lvsInsights.statusNoTarget'),
  }[plan.status]
  const tone = plan.status === 'ready' ? 'ok' : plan.status === 'on_track' ? 'info' : 'warn'
  return (
    <div className="flex flex-wrap items-center gap-4">
      <Badge tone={tone}>{statusLabel}</Badge>
      <span className="muted">
        {t(locale, 'lvsInsights.adg')}: {plan.adgKgDay == null ? '—' : fmtNum(plan.adgKgDay, locale, 4)}
      </span>
      <span className="muted">
        {t(locale, 'lvsInsights.daysToTarget')}: {plan.daysToTarget == null ? '—' : fmtNum(plan.daysToTarget, locale, 0)}
      </span>
      <span className="muted">
        {t(locale, 'lvsInsights.projectedDate')}: {plan.projectedSaleDate ? fmtDate(plan.projectedSaleDate, locale) : '—'}
      </span>
    </div>
  )
}

function GrazingDaysLeft({ budget, locale }: { budget?: ForageBudget; locale: Locale }) {
  if (budget?.daysLeft == null) {
    return <>—{budget?.missing && <><br /><span className="muted">{t(locale, `forage.missing.${budget.missing}`)}</span></>}</>
  }
  return (
    <>
      <strong>{fmtNum(budget.daysLeft, locale, 1)}</strong>
      {budget.measuredOn && <><br /><span className="muted">{t(locale, 'forage.measured', { date: fmtDate(budget.measuredOn, locale) })}</span></>}
    </>
  )
}

export function PaddockRestTable({ paddocks, budgets, locale }: {
  paddocks: PaddockRest[]
  budgets: ForageBudget[]
  locale: Locale
}) {
  if (paddocks.length === 0) return <EmptyState>{t(locale, 'lvsInsights.noPaddocks')}</EmptyState>
  return (
    <>
    <p className="muted mb-3">{t(locale, 'forage.help')}</p>
    <TableCard>
      <thead>
        <tr>
          <th>{t(locale, 'lvsInsights.colBlock')}</th>
          <th>{t(locale, 'lvsInsights.colStatus')}</th>
          <th>{t(locale, 'lvsInsights.colLastExit')}</th>
          <th>{t(locale, 'lvsInsights.colDaysRested')}</th>
          <th>{t(locale, 'lvsInsights.colResidual')}</th>
          <th>{t(locale, 'forage.colDaysLeft')}</th>
        </tr>
      </thead>
      <tbody>
        {paddocks.map((p) => (
          <tr key={p.blockId}>
            <td>
              <strong>{p.blockCode}</strong>
              <br />
              <span className="muted">{p.blockName}</span>
            </td>
            <td>
              <Badge tone={p.status === 'READY' ? 'ok' : p.status === 'RESTING' ? 'warn' : 'info'}>
                {p.occupied
                  ? t(locale, 'lvsInsights.restOccupied')
                  : p.status === 'READY'
                    ? t(locale, 'lvsInsights.restReady')
                    : p.status === 'RESTING'
                      ? t(locale, 'lvsInsights.restResting')
                      : t(locale, 'lvsInsights.restNoHistory')}
              </Badge>
            </td>
            <td>{p.lastExitedOn ? fmtDate(p.lastExitedOn, locale) : '—'}</td>
            <td>
              {p.daysRested == null ? '—' : fmtNum(p.daysRested, locale, 0)}
              {' / '}
              {p.restTargetDays == null ? '—' : fmtNum(p.restTargetDays, locale, 0)}
            </td>
            <td>{p.residualForageKgDmHa == null ? '—' : fmtNum(p.residualForageKgDmHa, locale, 1)}</td>
            <td><GrazingDaysLeft budget={budgets.find((b) => b.blockId === p.blockId)} locale={locale} /></td>
          </tr>
        ))}
      </tbody>
    </TableCard>
    </>
  )
}

export default function LivestockInsightsCard({ farm, locale }: { farm: Farm; locale: Locale }) {
  const [groups, setGroups] = useState<AnimalGroup[]>([])
  const [groupId, setGroupId] = useState('')
  const [product, setProduct] = useState<'milk' | 'egg'>('milk')
  const [targetWeight, setTargetWeight] = useState('35')
  const [curve, setCurve] = useState<ProductionCurve | null>(null)
  const [salePlan, setSalePlan] = useState<TargetWeightPlan | null>(null)
  const [paddocks, setPaddocks] = useState<PaddockRest[]>([])
  const [budgets, setBudgets] = useState<ForageBudget[]>([])
  const [err, setErr] = useState('')
  const [loading, setLoading] = useState(true)

  useEffect(() => {
    let active = true
    setLoading(true)
    setErr('')
    Promise.all([api.animalGroups(farm.id), api.paddockRest(farm.id), api.forageBudget(farm.id)])
      .then(([herds, rest, forage]) => {
        if (!active) return
        setGroups(herds)
        setPaddocks(rest)
        setBudgets(forage)
        setGroupId((old) => (herds.some((h) => h.id === old) ? old : herds[0]?.id ?? ''))
      })
      .catch((e) => {
        if (active) setErr(message(e))
      })
      .finally(() => {
        if (active) setLoading(false)
      })
    return () => {
      active = false
    }
  }, [farm.id])

  useEffect(() => {
    if (!groupId) {
      setCurve(null)
      return
    }
    let active = true
    api.productionCurve(farm.id, groupId, product, 14)
      .then((res) => { if (active) setCurve(res) })
      .catch((e) => { if (active) setErr(message(e)) })
    return () => { active = false }
  }, [farm.id, groupId, product])

  const reloadForage = () => {
    api.forageBudget(farm.id)
      .then(setBudgets)
      .catch((e) => setErr(message(e)))
  }

  const loadSalePlan = () => {
    const kg = Number(targetWeight)
    if (!groupId || !Number.isFinite(kg) || kg <= 0) return
    setErr('')
    api.salePlan(farm.id, groupId, kg)
      .then(setSalePlan)
      .catch((e) => setErr(message(e)))
  }

  return (
    <section className="page">
      {err && <Notice tone="error">{err}</Notice>}
      {loading && <p role="status">{t(locale, 'ui.loading')}</p>}

      <Card className="mb-4">
        <h3>{t(locale, 'lvsInsights.curveHeading')}</h3>
        <p className="muted mb-3">{t(locale, 'lvsInsights.curveHelp')}</p>
        <div className="mb-3 flex flex-wrap gap-3">
          <select value={groupId} onChange={(e) => setGroupId(e.target.value)}>
            {groups.filter((g) => !g.closedOn).map((g) => <option key={g.id} value={g.id}>{g.code} · {g.name}</option>)}
          </select>
          <select value={product} onChange={(e) => setProduct(e.target.value as 'milk' | 'egg')}>
            <option value="milk">{t(locale, 'lvsInsights.productMilk')}</option>
            <option value="egg">{t(locale, 'lvsInsights.productEgg')}</option>
          </select>
        </div>
        {curve && <ProductionCurveView curve={curve} locale={locale} />}
      </Card>

      <Card className="mb-4">
        <h3>{t(locale, 'lvsInsights.saleHeading')}</h3>
        <p className="muted mb-3">{t(locale, 'lvsInsights.saleHelp')}</p>
        <div className="mb-3 flex flex-wrap items-end gap-3">
          <label>
            {t(locale, 'lvsInsights.targetWeight')}
            <input type="number" min="1" step="0.5" value={targetWeight} onChange={(e) => setTargetWeight(e.target.value)} />
          </label>
          <Button onClick={loadSalePlan} disabled={!groupId}>{t(locale, 'lvsInsights.calculate')}</Button>
        </div>
        {salePlan && <TargetWeightPlanView plan={salePlan} locale={locale} />}
      </Card>

      <Card>
        <h3>{t(locale, 'lvsInsights.restHeading')}</h3>
        <p className="muted mb-3">{t(locale, 'lvsInsights.restHelp')}</p>
        <PaddockRestTable paddocks={paddocks} budgets={budgets} locale={locale} />
      </Card>
      <ForageForms farm={farm} paddocks={paddocks} budgets={budgets} groups={groups} locale={locale} onSaved={reloadForage} />
    </section>
  )
}
