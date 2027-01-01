import { useCallback, useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { downloadCsv } from '../lib/csv'
import { fmtDate, fmtNum } from '../lib/locale'
import { atLeast } from '../lib/roles'
import type { Farm, ManagerDashboard, OwnerDashboard, PenHeatCard, Role, SupervisorDashboard } from '../types/api'
import { AlertTriangle, BellRing, ClipboardList, Coins, PackageCheck, ThermometerSun, TrendingUp, Users, Wallet, Wrench } from 'lucide-react'
import { Badge, Button, Card, EmptyState, KpiCard, Notice, SectionHeader, SegmentedTabs, TableCard } from './ui'
import { farmTodayIso } from '../lib/farmDate'
import { addDays } from '../lib/dates'
import { createLatest } from '../lib/loads'

export type RoleDashTab = 'owner' | 'manager' | 'supervisor'
const message = (e: unknown) => (e instanceof Error ? e.message : String(e))
const defaultRange = (timeZone?: string) => {
  const to = farmTodayIso(timeZone)
  return { from: addDays(to, -29), to }
}
const money = (v: number | null, currency: string, locale: Locale) =>
  v === null ? '—' : `${fmtNum(v, locale, 0)} ${currency}`

function PenHeatTable({ pens, locale }: { pens: PenHeatCard[]; locale: Locale }) {
  return (
    <div className="space-y-2">
      <SectionHeader title={t(locale, 'roledash.penHeatTitle')} />
      {pens.length === 0 ? <EmptyState icon={ThermometerSun}>{t(locale, 'roledash.noPens')}</EmptyState> : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'roledash.pen')}</th>
              <th>{t(locale, 'roledash.maxThi')}</th>
              <th>{t(locale, 'roledash.hoursMildCrit')}</th>
              <th>{t(locale, 'roledash.heads')}</th>
              <th>{t(locale, 'roledash.stocking')}</th>
              <th>{t(locale, 'roledash.status')}</th>
            </tr>
          </thead>
          <tbody>
            {pens.map((p) => {
              const hasHeatData = p.maxThi != null || p.hoursMild != null || p.hoursCritical != null
              return (
                <tr key={p.penId}>
                  <td><strong>{p.penCode}</strong><div className="muted text-xs">{p.penName}</div></td>
                  <td>{p.maxThi == null ? '—' : fmtNum(p.maxThi, locale, 1)}</td>
                  <td>{hasHeatData ? `${p.hoursMild ?? '—'} / ${p.hoursCritical ?? '—'}` : '—'}</td>
                  <td>{p.totalHeads ?? '—'}</td>
                  <td>{p.stockingUtilization == null ? '—' : `${fmtNum(p.stockingUtilization * 100, locale, 0)}%`}</td>
                  <td>
                    {hasHeatData ? (
                      <Badge tone={p.heatAlertActive ? 'warn' : 'ok'}>
                        {t(locale, p.heatAlertActive ? 'roledash.heatAlert' : 'roledash.heatNormal')}
                      </Badge>
                    ) : (
                      <Badge tone="muted">—</Badge>
                    )}
                  </td>
                </tr>
              )
            })}
          </tbody>
        </TableCard>
      )}
    </div>
  )
}

/** Pure presentational view exported for SSR tests. Supervisor tab shows zero money fields. */
export function RoleDashboardView({
  locale,
  tab,
  owner,
  manager,
  supervisor,
  onExport,
}: {
  locale: Locale
  tab: RoleDashTab
  owner: OwnerDashboard | null
  manager: ManagerDashboard | null
  supervisor: SupervisorDashboard | null
  onExport?: () => void
}) {
  return (
    <div className="space-y-4">
      {onExport && (
        <div className="flex justify-end">
          <Button onClick={onExport}>{t(locale, 'roledash.exportCsv')}</Button>
        </div>
      )}

      {tab === 'owner' && owner && (
        <div className="space-y-4">
          {owner.incomplete && <Notice tone="warn">{t(locale, 'roledash.incompleteOrgWarn')}</Notice>}
          <div className="kpi-grid">
            <KpiCard icon={TrendingUp} tone="ok" label={t(locale, 'roledash.kpiIncome')} value={money(owner.totalIncomeIdr, owner.currency, locale)} />
            <KpiCard icon={Wallet} label={t(locale, 'roledash.kpiKnownCost')} value={money(owner.knownTotalCostIdr, owner.currency, locale)} />
            <KpiCard
              icon={owner.incomplete ? AlertTriangle : Coins}
              tone={owner.incomplete ? 'warn' : (owner.marginIdr ?? 0) >= 0 ? 'ok' : 'bad'}
              label={t(locale, 'roledash.kpiMargin')}
              value={owner.incomplete ? t(locale, 'roledash.incomplete') : money(owner.marginIdr, owner.currency, locale)}
            />
            <KpiCard icon={PackageCheck} label={t(locale, 'roledash.kpiLots')} value={`${owner.totalLotsInPeriod} (${fmtNum(owner.totalWeightKg, locale, 0)} kg)`} />
            <KpiCard icon={BellRing} tone={owner.totalCriticalAlerts > 0 ? 'bad' : 'ok'} label={t(locale, 'roledash.kpiCriticalAlerts')} value={owner.totalCriticalAlerts} />
            <KpiCard icon={ThermometerSun} tone={owner.totalHeatStressPens > 0 ? 'warn' : 'ok'} label={t(locale, 'roledash.kpiHeatPens')} value={owner.totalHeatStressPens} />
          </div>
          <SectionHeader title={t(locale, 'roledash.orgFarmsTitle')} />
          <TableCard>
            <thead>
              <tr>
                <th>{t(locale, 'roledash.farm')}</th>
                <th>{t(locale, 'roledash.kpiLots')}</th>
                <th>{t(locale, 'roledash.kpiIncome')}</th>
                <th>{t(locale, 'roledash.kpiTotalCost')}</th>
                <th>{t(locale, 'roledash.kpiMargin')}</th>
                <th>{t(locale, 'roledash.overBudget')}</th>
                <th>{t(locale, 'roledash.kpiCriticalAlerts')}</th>
                <th>{t(locale, 'roledash.kpiHeatPens')}</th>
              </tr>
            </thead>
            <tbody>
              {owner.farms.map((f) => (
                <tr key={f.farmId}>
                  <td><strong>{f.farmCode}</strong> · {f.farmName}</td>
                  <td>{f.lotsInPeriod} ({fmtNum(f.lotsWeightKg, locale, 0)} kg)</td>
                  <td>{money(f.totalIncomeIdr, owner.currency, locale)}</td>
                  <td>{f.incomplete ? <Badge tone="warn">{t(locale, 'roledash.incomplete')}</Badge> : money(f.totalCostIdr, owner.currency, locale)}</td>
                  <td>{f.incomplete ? <Badge tone="warn">{t(locale, 'roledash.incomplete')}</Badge> : money(f.marginIdr, owner.currency, locale)}</td>
                  <td>{f.overBudgetCount}</td>
                  <td>{f.criticalAlerts}</td>
                  <td>{f.heatStressPens}</td>
                </tr>
              ))}
            </tbody>
          </TableCard>
        </div>
      )}

      {tab === 'manager' && manager && (
        <div className="space-y-4">
          {!manager.finance.enabled && <Notice tone="warn">{t(locale, 'roledash.financeDisabled')}</Notice>}
          {manager.finance.enabled && manager.finance.incomplete && <Notice tone="warn">{t(locale, 'roledash.incompleteFarmWarn')}</Notice>}
          <div className="kpi-grid">
            {manager.finance.enabled && (
              <>
                <KpiCard icon={TrendingUp} tone="ok" label={t(locale, 'roledash.kpiIncome')} value={money(manager.finance.totalIncomeIdr, manager.finance.currency, locale)} />
                <KpiCard icon={Wallet} label={t(locale, 'roledash.kpiKnownCost')} value={money(manager.finance.knownTotalCostIdr, manager.finance.currency, locale)} />
                <KpiCard
                  icon={manager.finance.incomplete ? AlertTriangle : Coins}
                  tone={manager.finance.incomplete ? 'warn' : (manager.finance.marginIdr ?? 0) >= 0 ? 'ok' : 'bad'}
                  label={t(locale, 'roledash.kpiMargin')}
                  value={manager.finance.incomplete ? t(locale, 'roledash.incomplete') : money(manager.finance.marginIdr, manager.finance.currency, locale)}
                />
                <KpiCard
                  icon={AlertTriangle}
                  tone={manager.finance.overBudgetCount > 0 ? 'bad' : 'ok'}
                  label={t(locale, 'roledash.overBudget')}
                  value={`${manager.finance.overBudgetCount} / ${manager.finance.activeBudgets}`}
                />
              </>
            )}
            <KpiCard icon={PackageCheck} label={t(locale, 'roledash.kpiLots')} value={`${manager.lotsInPeriod} (${fmtNum(manager.lotsWeightKg, locale, 0)} kg)`} />
            <KpiCard icon={Users} label={t(locale, 'roledash.kpiWorkers')} value={`${manager.activeWorkers} (${manager.incompleteWorkerRates} ${t(locale, 'roledash.missingRates')})`} />
            <KpiCard icon={Wrench} tone={manager.breakdownsInPeriod > 0 ? 'warn' : 'ok'} label={t(locale, 'roledash.kpiBreakdowns')} value={manager.breakdownsInPeriod} />
            <KpiCard icon={ClipboardList} tone={manager.overdueWorkOrders > 0 ? 'warn' : 'ok'} label={t(locale, 'roledash.kpiWorkOrders')} value={`${manager.openWorkOrders} (${manager.overdueWorkOrders} ${t(locale, 'roledash.overdue')})`} />
          </div>
          <PenHeatTable pens={manager.penHeat} locale={locale} />
        </div>
      )}

      {tab === 'supervisor' && supervisor && (
        <div className="space-y-4">
          <div className="kpi-grid">
            <KpiCard icon={Users} label={t(locale, 'roledash.kpiAttendance')} value={`${supervisor.presentToday} / ${supervisor.activeWorkers}`} />
            <KpiCard icon={ClipboardList} tone={supervisor.overdueWorkOrders > 0 ? 'warn' : 'ok'} label={t(locale, 'roledash.kpiWorkOrders')} value={`${supervisor.openWorkOrders} (${supervisor.overdueWorkOrders} ${t(locale, 'roledash.overdue')})`} />
            <KpiCard icon={PackageCheck} label={t(locale, 'roledash.kpiLots7d')} value={`${supervisor.lotsLast7d} (${supervisor.quarantinedLots} ${t(locale, 'roledash.quarantined')})`} />
            <KpiCard icon={Wrench} tone={supervisor.downEquipmentCount > 0 ? 'warn' : 'ok'} label={t(locale, 'roledash.kpiDownEquip')} value={supervisor.downEquipmentCount} />
            <KpiCard icon={PackageCheck} tone={(supervisor.lowStockItems?.length ?? 0) > 0 ? 'warn' : 'ok'} label={t(locale, 'dash.lowStock')} value={supervisor.lowStockItems?.length ?? 0} hint={t(locale, 'dash.lowStockHint')} />
            <KpiCard icon={BellRing} tone={supervisor.criticalAlerts > 0 ? 'bad' : 'ok'} label={t(locale, 'roledash.kpiCriticalAlerts')} value={supervisor.criticalAlerts} />
          </div>
          <SectionHeader title={t(locale, 'roledash.upcomingWoTitle')} />
          {supervisor.upcomingWorkOrders.length === 0 ? (
            <EmptyState icon={ClipboardList}>{t(locale, 'roledash.noWorkOrders')}</EmptyState>
          ) : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'roledash.woTitle')}</th>
                  <th>{t(locale, 'roledash.woZone')}</th>
                  <th>{t(locale, 'roledash.woPriority')}</th>
                  <th>{t(locale, 'roledash.woDue')}</th>
                  <th>{t(locale, 'roledash.status')}</th>
                </tr>
              </thead>
              <tbody>
                {supervisor.upcomingWorkOrders.map((w) => (
                  <tr key={w.id}>
                    <td>{w.title}</td>
                    <td>{w.zoneCode ?? '—'}</td>
                    <td><Badge tone={w.priority === 'high' ? 'bad' : w.priority === 'normal' ? 'warn' : 'muted'}>{t(locale, `work.priorityValue.${w.priority}`)}</Badge></td>
                    <td>{w.dueDate ? fmtDate(w.dueDate, locale) : '—'}</td>
                    <td>{t(locale, `work.status.${w.status}`)}</td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}
          <PenHeatTable pens={supervisor.penHeat} locale={locale} />
        </div>
      )}
    </div>
  )
}

function tabsForRole(role: Role): RoleDashTab[] {
  if (role === 'owner') return ['owner', 'manager', 'supervisor']
  if (role === 'manager') return ['manager', 'supervisor']
  if (role === 'supervisor') return ['supervisor']
  return []
}

export default function RoleDashboardSection({ farms, locale }: { farms: Farm[]; locale: Locale }) {
  const farm = farms[0]
  const allowed = farm ? tabsForRole(farm.role) : []
  const init = defaultRange(farm?.timezone)
  const [tab, setTab] = useState<RoleDashTab>(() => allowed[0] ?? 'supervisor')
  const [from, setFrom] = useState(init.from)
  const [to, setTo] = useState(init.to)
  const [day, setDay] = useState(init.to)
  const [owner, setOwner] = useState<OwnerDashboard | null>(null)
  const [manager, setManager] = useState<ManagerDashboard | null>(null)
  const [supervisor, setSupervisor] = useState<SupervisorDashboard | null>(null)
  const [error, setError] = useState('')

  const activeTab = allowed.includes(tab) ? tab : allowed[0]

  // a refresh of the farms or a new date starts another load while an older one may still be on its way
  const [requests] = useState(createLatest)

  const load = useCallback(async () => {
    if (!farm || !activeTab) return
    const isLatest = requests.next()
    setError('')
    try {
      if (activeTab === 'owner' && atLeast(farm.role, 'owner')) {
        const answer = await api.ownerDashboard(farm.id, from, to)
        if (isLatest()) setOwner(answer)
      } else if (activeTab === 'manager' && atLeast(farm.role, 'manager')) {
        const answer = await api.managerDashboard(farm.id, from, to)
        if (isLatest()) setManager(answer)
      } else if (activeTab === 'supervisor' && atLeast(farm.role, 'supervisor')) {
        const answer = await api.supervisorDashboard(farm.id, day)
        if (isLatest()) setSupervisor(answer)
      }
    } catch (e) {
      if (isLatest()) setError(message(e))
    }
  }, [farm, activeTab, from, to, day, requests])

  useEffect(() => { void load() }, [load])

  if (!farm || allowed.length === 0) return null

  const exportCsv = () => {
    if (activeTab === 'owner' && owner) {
      downloadCsv(`owner-dashboard-${from}-${to}.csv`, owner.farms.map((f) => ({
        farmCode: f.farmCode,
        farmName: f.farmName,
        lotsInPeriod: f.lotsInPeriod,
        lotsWeightKg: f.lotsWeightKg,
        totalIncomeIdr: f.totalIncomeIdr,
        totalCostIdr: f.totalCostIdr,
        marginIdr: f.marginIdr,
        incomplete: f.incomplete ? 'yes' : 'no',
        overBudgetCount: f.overBudgetCount,
        criticalAlerts: f.criticalAlerts,
        heatStressPens: f.heatStressPens,
      })))
    } else if (activeTab === 'manager' && manager) {
      downloadCsv(`manager-pens-${farm.code}-${from}-${to}.csv`, manager.penHeat.map((p) => ({
        penCode: p.penCode,
        penName: p.penName,
        maxThi: p.maxThi,
        hoursMild: p.hoursMild,
        hoursCritical: p.hoursCritical,
        totalHeads: p.totalHeads,
        stockingUtilization: p.stockingUtilization,
        heatAlertActive: p.heatAlertActive ? 'yes' : 'no',
      })))
    } else if (activeTab === 'supervisor' && supervisor) {
      downloadCsv(`supervisor-workorders-${farm.code}-${day}.csv`, supervisor.upcomingWorkOrders.map((w) => ({
        title: w.title,
        zoneCode: w.zoneCode,
        priority: t(locale, `work.priorityValue.${w.priority}`),
        dueDate: w.dueDate,
        status: t(locale, `work.status.${w.status}`),
      })))
    }
  }

  return (
    <Card className="mb-4 space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <SectionHeader title={t(locale, 'roledash.heading')} />
        <SegmentedTabs<RoleDashTab>
          label={t(locale, 'roledash.heading')}
          value={activeTab}
          onChange={setTab}
          tabs={allowed.map((id) => ({ id, label: t(locale, `roledash.tab.${id}`) }))}
        />
      </div>
      <div className="filter-row">
        {activeTab === 'supervisor' ? (
          <label>{t(locale, 'roledash.date')}<input type="date" value={day} onChange={(e) => setDay(e.target.value)} /></label>
        ) : (
          <>
            <label>{t(locale, 'roledash.from')}<input type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></label>
            <label>{t(locale, 'roledash.to')}<input type="date" value={to} onChange={(e) => setTo(e.target.value)} /></label>
          </>
        )}
      </div>
      {error && <Notice tone="error">{error}</Notice>}
      <RoleDashboardView
        locale={locale}
        tab={activeTab}
        owner={owner}
        manager={manager}
        supervisor={supervisor}
        onExport={exportCsv}
      />
    </Card>
  )
}
