import { useEffect, useState } from 'react'
import { AlertTriangle, Calendar, Clock, Truck, Users } from 'lucide-react'
import { api } from '../api/client'
import { farmTodayIso } from '../lib/farmDate'
import { fmtDate, fmtNum } from '../lib/locale'
import { t, type Locale } from '../i18n'
import type { Farm, HarvestPlan, HarvestPlanStatus } from '../types/api'
import { Badge, Button, Card, EmptyState, KpiCard, Notice, TableCard } from './ui'

const message = (e: unknown) => (e instanceof Error ? e.message : String(e))

function statusTone(status: HarvestPlanStatus): 'bad' | 'warn' | 'ok' | 'info' {
  switch (status) {
    case 'OVERDUE':
      return 'bad'
    case 'DUE_SOON':
      return 'warn'
    case 'ON_TRACK':
      return 'ok'
    case 'NO_HISTORY':
      return 'info'
  }
}

function statusLabel(status: HarvestPlanStatus, locale: Locale): string {
  switch (status) {
    case 'OVERDUE':
      return t(locale, 'palm.plannerStatusOverdue')
    case 'DUE_SOON':
      return t(locale, 'palm.plannerStatusDueSoon')
    case 'ON_TRACK':
      return t(locale, 'palm.plannerStatusOnTrack')
    case 'NO_HISTORY':
      return t(locale, 'palm.plannerStatusNoHistory')
  }
}

export function HarvestRoundPlannerView({
  plan,
  locale,
}: {
  plan: HarvestPlan
  locale: Locale
}) {
  return (
    <>
      {plan.isPlaceholder && (
        <div className="mb-3">
          <Notice tone="warn">
            <Badge tone="warn">{t(locale, 'palm.plannerPlaceholderBadge')}</Badge>{' '}
            {t(locale, 'palm.plannerPlaceholderNote')}
          </Notice>
        </div>
      )}

      <div className="kpi-grid mb-4">
        <KpiCard
          icon={AlertTriangle}
          tone={plan.totals.overdueCount > 0 ? 'bad' : undefined}
          label={t(locale, 'palm.plannerKpiOverdue')}
          value={fmtNum(plan.totals.overdueCount, locale, 0)}
        />
        <KpiCard
          icon={Clock}
          tone={plan.totals.dueSoonCount > 0 ? 'warn' : undefined}
          label={t(locale, 'palm.plannerKpiDueSoon')}
          value={fmtNum(plan.totals.dueSoonCount, locale, 0)}
        />
        <KpiCard
          icon={Calendar}
          label={t(locale, 'palm.plannerKpiFfb')}
          value={fmtNum(plan.totals.totalEstimatedFfbKg, locale, 1)}
        />
        <KpiCard
          icon={Users}
          label={t(locale, 'palm.plannerKpiCrew')}
          value={fmtNum(plan.totals.totalSuggestedCrewCount, locale, 0)}
        />
        <KpiCard
          icon={Truck}
          label={t(locale, 'palm.plannerKpiTrips')}
          value={fmtNum(plan.totals.totalSuggestedTruckTrips, locale, 0)}
        />
      </div>

      {plan.blocks.length === 0 ? (
        <EmptyState>{t(locale, 'palm.plannerNoBlocks')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'palm.colBlock')}</th>
              <th>{t(locale, 'palm.plannerColStatus')}</th>
              <th>{t(locale, 'palm.plannerColLastHarvest')}</th>
              <th>{t(locale, 'palm.plannerColNextRound')}</th>
              <th>{t(locale, 'palm.plannerColCycle')}</th>
              <th>{t(locale, 'palm.plannerColEstFfb')}</th>
              <th>{t(locale, 'palm.plannerColCrew')}</th>
              <th>{t(locale, 'palm.plannerColTrips')}</th>
            </tr>
          </thead>
          <tbody>
            {plan.blocks.map((b) => (
              <tr key={b.blockId}>
                <td>
                  <strong>{b.blockCode}</strong>
                  <br />
                  <span className="muted">{b.blockName}</span>
                </td>
                <td>
                  <Badge tone={statusTone(b.status)}>{statusLabel(b.status, locale)}</Badge>
                </td>
                <td>{b.lastHarvestDate ? fmtDate(b.lastHarvestDate, locale) : '—'}</td>
                <td className="tabular-nums">{b.nextHarvestDate ? fmtDate(b.nextHarvestDate, locale) : '—'}</td>
                <td>
                  {b.daysSinceLastHarvest == null ? '—' : fmtNum(b.daysSinceLastHarvest, locale, 0)}
                  {' / '}
                  {fmtNum(b.targetRotationDays, locale, 0)}
                </td>
                <td>
                  {b.estimatedFfbKg == null ? '—' : fmtNum(b.estimatedFfbKg, locale, 1)}
                  {b.yieldBasis != null && (
                    <>
                      <br />
                      <span className="muted">
                        {t(locale, b.yieldBasis === 'yield_per_ha' ? 'palm.plannerBasisHa' : 'palm.plannerBasisPalm')}
                      </span>
                    </>
                  )}
                </td>
                <td>{b.suggestedCrewCount == null ? '—' : fmtNum(b.suggestedCrewCount, locale, 0)}</td>
                <td>{b.suggestedTruckTrips == null ? '—' : fmtNum(b.suggestedTruckTrips, locale, 0)}</td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}
    </>
  )
}

export default function HarvestRoundPlannerCard({ farm, locale }: { farm: Farm; locale: Locale }) {
  const [asOf, setAsOf] = useState(() => farmTodayIso(farm.timezone))
  const [appliedAsOf, setAppliedAsOf] = useState(() => farmTodayIso(farm.timezone))
  const [plan, setPlan] = useState<HarvestPlan | null>(null)
  const [loading, setLoading] = useState(true)
  const [err, setErr] = useState('')
  const [reload, setReload] = useState(0)

  useEffect(() => {
    let active = true
    setLoading(true)
    setErr('')
    api.harvestPlan(farm.id, appliedAsOf)
      .then((res) => {
        if (active) setPlan(res)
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
  }, [farm.id, appliedAsOf, reload])

  return (
    <Card>
      <h3>{t(locale, 'palm.plannerHeading')}</h3>
      <p className="muted mb-3">{t(locale, 'palm.plannerHelp')}</p>

      <div className="mb-4 flex flex-wrap items-end gap-3">
        <label>
          {t(locale, 'palm.plannerAsOf')}
          <input type="date" value={asOf} onChange={(e) => setAsOf(e.target.value)} />
        </label>
        <Button
          onClick={() => {
            setAppliedAsOf(asOf)
            setReload((n) => n + 1)
          }}
          disabled={loading}
        >
          {t(locale, 'palm.plannerRefresh')}
        </Button>
      </div>

      {err && <Notice tone="error">{err}</Notice>}
      {loading && <p role="status">{t(locale, 'ui.loading')}</p>}
      {plan && !loading && <HarvestRoundPlannerView plan={plan} locale={locale} />}
    </Card>
  )
}
