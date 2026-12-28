import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { downloadCsv } from '../lib/csv'
import { formatEnumLabel } from '../lib/format'
import { fmtNum } from '../lib/locale'
import type { EquipmentCostSummary } from '../types/api'
import { AlertTriangle, Coins, Fuel, Wrench } from 'lucide-react'
import { Badge, Button, Card, EmptyState, KpiCard, Notice, SectionHeader, TableCard } from './ui'
import { farmTodayIso } from '../lib/farmDate'

const message = (e: unknown) => (e instanceof Error ? e.message : String(e))
const defaultRange = (timeZone?: string) => {
  const to = farmTodayIso(timeZone)
  return { from: `${to.slice(0, 7)}-01`, to }
}

export function EquipmentCostView({ summary, locale, onExport }: {
  summary: EquipmentCostSummary
  locale: Locale
  onExport?: () => void
}) {
  const money = (v: number | null) => (v === null ? '—' : `${fmtNum(v, locale)} ${summary.currency}`)
  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="muted text-sm">{t(locale, 'work.machineCosts.help')}</p>
        {onExport && (
          <Button disabled={summary.units.length === 0} onClick={onExport}>
            {t(locale, 'work.machineCosts.exportCsv')}
          </Button>
        )}
      </div>

      {summary.incompleteCount > 0 && (
        <Notice tone="warn">
          {t(locale, 'work.machineCosts.incompleteWarn', { count: summary.incompleteCount })}
        </Notice>
      )}

      <div className="kpi-grid">
        <KpiCard icon={Fuel} label={t(locale, 'work.machineCosts.fuelCost')} value={money(summary.knownFuelCostIdr)} />
        <KpiCard icon={Wrench} label={t(locale, 'work.machineCosts.repairCost')} value={money(summary.knownRepairCostIdr)} />
        <KpiCard icon={Coins} label={t(locale, 'work.machineCosts.partsCost')} value={money(summary.knownPartsCostIdr)} />
        <KpiCard icon={AlertTriangle} tone={summary.incompleteCount > 0 ? 'warn' : 'ok'} label={t(locale, 'work.machineCosts.incompleteUnits')} value={summary.incompleteCount} />
      </div>

      {summary.units.length === 0 ? <EmptyState>{t(locale, 'work.noEquipment')}</EmptyState> : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'work.equipment')}</th>
              <th>{t(locale, 'work.machineCosts.fuelLitres')}</th>
              <th>{t(locale, 'work.machineCosts.fuelCost')}</th>
              <th>{t(locale, 'work.machineCosts.repairCost')}</th>
              <th>{t(locale, 'work.machineCosts.partsCost')}</th>
              <th>{t(locale, 'work.machineCosts.totalCost')}</th>
              <th>{t(locale, 'work.machineCosts.costPerHour')}</th>
            </tr>
          </thead>
          <tbody>
            {summary.units.map((u) => (
              <tr key={u.equipmentId}>
                <td><strong>{u.code}</strong> · {u.name} <span className="muted">({formatEnumLabel(u.category, locale)})</span></td>
                <td>{fmtNum(u.totalFuelLitres, locale)}</td>
                <td>{money(u.knownFuelCostIdr)}</td>
                <td>{money(u.knownMaintenanceRepairCostIdr)}</td>
                <td>{money(u.knownPartsCostIdr)}</td>
                <td>
                  {u.incomplete
                    ? <Badge tone="warn">{t(locale, 'work.machineCosts.incomplete')}</Badge>
                    : money(u.totalCostIdr)}
                </td>
                <td>{money(u.costPerHourIdr)}</td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}
    </div>
  )
}

export default function EquipmentCostSection({ farmId, locale, revision, timeZone }: {
  farmId: string
  locale: Locale
  revision: number
  timeZone?: string
}) {
  const init = defaultRange(timeZone)
  const [from, setFrom] = useState(init.from)
  const [to, setTo] = useState(init.to)
  const [summary, setSummary] = useState<EquipmentCostSummary | null>(null)
  const [err, setErr] = useState('')

  useEffect(() => {
    if (!farmId || !from || !to) return
    let current = true
    setErr('')
    api.equipmentCostSummary(farmId, from, to)
      .then((res) => { if (current) setSummary(res) })
      .catch((e) => { if (current) setErr(message(e)) })
    return () => { current = false }
  }, [farmId, from, to, revision])

  const exportCsv = () => {
    if (!summary) return
    downloadCsv(`equipment-cost-${from}-${to}.csv`, summary.units.map((u) => ({
      code: u.code,
      name: u.name,
      category: u.category,
      fuelLitres: u.totalFuelLitres,
      hoursLogged: u.hoursLogged,
      knownFuelCostIdr: u.knownFuelCostIdr,
      knownMaintenanceRepairCostIdr: u.knownMaintenanceRepairCostIdr,
      knownPartsCostIdr: u.knownPartsCostIdr,
      knownTotalCostIdr: u.knownTotalCostIdr,
      totalCostIdr: u.totalCostIdr,
      costPerHourIdr: u.costPerHourIdr,
      incomplete: u.incomplete ? 'yes' : 'no',
    })))
  }

  return (
    <Card className="mt-4">
      <SectionHeader title={t(locale, 'work.machineCosts.title')} />
      <div className="filter-row mb-3">
        <label>{t(locale, 'alerts.fromDate')}<input type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></label>
        <label>{t(locale, 'alerts.toDate')}<input type="date" value={to} onChange={(e) => setTo(e.target.value)} /></label>
      </div>
      {err && <Notice tone="error">{err}</Notice>}
      {summary && <EquipmentCostView summary={summary} locale={locale} onExport={exportCsv} />}
    </Card>
  )
}
