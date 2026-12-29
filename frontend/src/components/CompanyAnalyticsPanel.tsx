import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { AlertTriangle, BarChart3, Droplets, Leaf, SlidersHorizontal, Wrench } from 'lucide-react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { downloadCsv, type CsvRow } from '../lib/csv'
import { fmtNum } from '../lib/locale'
import { atLeast } from '../lib/roles'
import type {
  DigestDelivery,
  DigestSchedule,
  Farm,
  MachineRiskReport,
  SeasonComparison,
  SustainabilityReport,
  WhatIfPreset,
  WhatIfResult,
} from '../types/api'
import { DigestSchedulesView, type NewDigestInput } from './DigestSchedulesSection'
import { WhatIfPresetsBar, applyPresetParams } from './WhatIfPresetsBar'
import { Badge, Button, Card, EmptyState, KpiCard, Notice, PageHeader, SectionHeader, SegmentedTabs, TableCard } from './ui'
import { farmTodayIso } from '../lib/farmDate'
import { addDays } from '../lib/dates'

export type CompanyTab = 'seasons' | 'whatif' | 'machines' | 'sustainability' | 'digests'

const msgOf = (e: unknown) => (e instanceof Error ? e.message : String(e))

function fmtMoney(v: number | null, currency: string, locale: Locale): string {
  return v === null ? '—' : `${fmtNum(v, locale, 0)} ${currency}`
}

function fmtPct(v: number | null, locale: Locale): string {
  return v === null ? '—' : `${v > 0 ? '+' : ''}${fmtNum(v, locale, 1)}%`
}

function fmtMetric(v: number | null, locale: Locale, digits = 2, suffix = ''): string {
  return v === null ? '—' : `${fmtNum(v, locale, digits)}${suffix}`
}

const isoDaysAgo = (days: number, timeZone?: string) => addDays(farmTodayIso(timeZone), -days)

/** Pure presentational view exported for SSR tests. */
export function CompanyAnalyticsView({
  locale,
  tab,
  isManager,
  seasons,
  whatIf,
  machines,
  sustainability,
  error,
  onTab,
  onExportSeasons,
  onExportMachines,
  onExportSustainability,
  children,
}: {
  locale: Locale
  tab: CompanyTab
  isManager: boolean
  seasons: SeasonComparison | null
  whatIf: WhatIfResult | null
  machines: MachineRiskReport | null
  sustainability: SustainabilityReport | null
  error?: string
  onTab: (next: CompanyTab) => void
  onExportSeasons?: () => void
  onExportMachines?: () => void
  onExportSustainability?: () => void
  children?: React.ReactNode
}) {
  const tabs: { id: CompanyTab; label: string }[] = isManager
    ? [
        { id: 'seasons', label: t(locale, 'h6.tab.seasons') },
        { id: 'whatif', label: t(locale, 'h6.tab.whatif') },
        { id: 'machines', label: t(locale, 'h6.tab.machines') },
        { id: 'sustainability', label: t(locale, 'h6.tab.sustainability') },
        { id: 'digests', label: t(locale, 'h6.tab.digests') },
      ]
    : [{ id: 'machines', label: t(locale, 'h6.tab.machines') }]

  return (
    <section className="page">
      <PageHeader title={t(locale, 'h6.title')} description={t(locale, 'h6.subtitle')} />
      <Notice tone="warn">{t(locale, 'h6.disclaimer')}</Notice>
      {error && <Notice tone="error">{t(locale, 'h6.error', { msg: error })}</Notice>}

      <div className="mb-4">
        <SegmentedTabs<CompanyTab> label={t(locale, 'h6.title')} value={tab} onChange={onTab} tabs={tabs} />
      </div>

      {children}

      {tab === 'seasons' && isManager && (
        <div className="stack">
          {seasons && (seasons.orgSeasonA.incomplete || seasons.orgSeasonB.incomplete) && (
            <Notice tone="warn">{t(locale, 'h6.incompleteNotice')}</Notice>
          )}
          {seasons && (
            <>
              <div className="kpi-grid mb-4">
                <KpiCard icon={BarChart3} label={`${t(locale, 'h6.seasonB')} · ${t(locale, 'h6.yieldKg')}`} value={fmtNum(seasons.orgSeasonB.yieldKg, locale, 1)} />
                <KpiCard icon={BarChart3} label={t(locale, 'h6.yieldDelta')} value={fmtPct(seasons.orgYieldDeltaPct, locale)} />
                <KpiCard icon={BarChart3} label={t(locale, 'h6.costDelta')} value={fmtPct(seasons.orgCostDeltaPct, locale)} />
                <KpiCard
                  icon={BarChart3}
                  tone={seasons.orgSeasonB.incomplete ? 'warn' : 'ok'}
                  label={`${t(locale, 'h6.seasonB')} · ${t(locale, 'h6.margin')}`}
                  value={seasons.orgSeasonB.incomplete ? t(locale, 'h6.incomplete') : fmtMoney(seasons.orgSeasonB.marginIdr, seasons.currency, locale)}
                />
              </div>
              <SectionHeader
                title={t(locale, 'h6.tab.seasons')}
                actions={onExportSeasons ? <Button variant="secondary" onClick={onExportSeasons}>{t(locale, 'h6.exportCsv')}</Button> : undefined}
              />
              {seasons.farms.length === 0 ? (
                <EmptyState>{t(locale, 'h6.empty')}</EmptyState>
              ) : (
                <TableCard>
                  <thead>
                    <tr>
                      <th>{t(locale, 'h6.farm')}</th>
                      <th>{t(locale, 'h6.seasonA')} ({t(locale, 'h6.yieldKg')})</th>
                      <th>{t(locale, 'h6.seasonB')} ({t(locale, 'h6.yieldKg')})</th>
                      <th>{t(locale, 'h6.yieldDelta')}</th>
                      <th>{t(locale, 'h6.seasonB')} ({t(locale, 'h6.totalCost')})</th>
                      <th>{t(locale, 'h6.seasonB')} ({t(locale, 'h6.margin')})</th>
                      <th>{t(locale, 'h6.marginDelta')}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {seasons.farms.map((f) => (
                      <tr key={f.farmId}>
                        <td><strong>{f.farmCode}</strong> · {f.farmName}</td>
                        <td>{fmtNum(f.seasonA.yieldKg, locale, 1)}</td>
                        <td>{fmtNum(f.seasonB.yieldKg, locale, 1)}</td>
                        <td>{fmtPct(f.yieldDeltaPct, locale)}</td>
                        <td>{f.seasonB.incomplete ? <Badge tone="warn">{t(locale, 'h6.incomplete')}</Badge> : fmtMoney(f.seasonB.totalCostIdr, seasons.currency, locale)}</td>
                        <td>{f.seasonB.incomplete ? <Badge tone="warn">{t(locale, 'h6.incomplete')}</Badge> : fmtMoney(f.seasonB.marginIdr, seasons.currency, locale)}</td>
                        <td>{f.marginDeltaIdr === null ? '—' : fmtMoney(f.marginDeltaIdr, seasons.currency, locale)}</td>
                      </tr>
                    ))}
                  </tbody>
                </TableCard>
              )}
            </>
          )}
        </div>
      )}

      {tab === 'whatif' && isManager && whatIf && (
        <div className="stack">
          {whatIf.incomplete && <Notice tone="warn">{t(locale, 'h6.incompleteNotice')}</Notice>}
          <div className="kpi-grid mb-4">
            <KpiCard icon={SlidersHorizontal} label={`${t(locale, 'h6.projected')} · ${t(locale, 'h6.income')}`} value={fmtMoney(whatIf.projectedIncomeIdr, whatIf.currency, locale)} />
            <KpiCard icon={SlidersHorizontal} label={`${t(locale, 'h6.projected')} · ${t(locale, 'h6.knownCost')}`} value={fmtMoney(whatIf.projectedKnownCostIdr, whatIf.currency, locale)} />
            <KpiCard
              icon={SlidersHorizontal}
              tone={whatIf.incomplete ? 'warn' : 'ok'}
              label={`${t(locale, 'h6.projected')} · ${t(locale, 'h6.margin')}`}
              value={whatIf.incomplete ? t(locale, 'h6.incomplete') : fmtMoney(whatIf.projectedMarginIdr, whatIf.currency, locale)}
            />
            <KpiCard
              icon={SlidersHorizontal}
              tone={whatIf.incomplete ? 'warn' : undefined}
              label={t(locale, 'h6.marginDelta')}
              value={whatIf.marginDeltaIdr === null ? '—' : fmtMoney(whatIf.marginDeltaIdr, whatIf.currency, locale)}
            />
          </div>
          <TableCard>
            <thead>
              <tr>
                <th></th>
                <th>{t(locale, 'h6.baseline')}</th>
                <th>{t(locale, 'h6.projected')}</th>
                <th>{t(locale, 'h6.delta')}</th>
              </tr>
            </thead>
            <tbody>
              <tr>
                <td><strong>{t(locale, 'h6.income')}</strong></td>
                <td>{fmtMoney(whatIf.baselineIncomeIdr, whatIf.currency, locale)}</td>
                <td>{fmtMoney(whatIf.projectedIncomeIdr, whatIf.currency, locale)}</td>
                <td>{fmtMoney(whatIf.incomeDeltaIdr, whatIf.currency, locale)}</td>
              </tr>
              <tr>
                <td>{t(locale, 'h6.waterCost')}</td>
                <td>{fmtMoney(whatIf.baselineWaterCostIdr, whatIf.currency, locale)}</td>
                <td>{fmtMoney(whatIf.projectedWaterCostIdr, whatIf.currency, locale)}</td>
                <td>{fmtMoney(whatIf.projectedWaterCostIdr - whatIf.baselineWaterCostIdr, whatIf.currency, locale)}</td>
              </tr>
              <tr>
                <td>{t(locale, 'h6.feedCost')}</td>
                <td>{fmtMoney(whatIf.baselineFeedCostIdr, whatIf.currency, locale)}</td>
                <td>{fmtMoney(whatIf.projectedFeedCostIdr, whatIf.currency, locale)}</td>
                <td>{fmtMoney(whatIf.projectedFeedCostIdr - whatIf.baselineFeedCostIdr, whatIf.currency, locale)}</td>
              </tr>
              <tr>
                <td>{t(locale, 'h6.otherCost')}</td>
                <td>{fmtMoney(whatIf.baselineOtherCostIdr, whatIf.currency, locale)}</td>
                <td>{fmtMoney(whatIf.projectedOtherCostIdr, whatIf.currency, locale)}</td>
                <td>{fmtMoney(0, whatIf.currency, locale)}</td>
              </tr>
              <tr>
                <td><strong>{t(locale, 'h6.knownCost')}</strong></td>
                <td>{fmtMoney(whatIf.baselineKnownCostIdr, whatIf.currency, locale)}</td>
                <td>{fmtMoney(whatIf.projectedKnownCostIdr, whatIf.currency, locale)}</td>
                <td>{fmtMoney(whatIf.knownCostDeltaIdr, whatIf.currency, locale)}</td>
              </tr>
              <tr>
                <td><strong>{t(locale, 'h6.margin')}</strong></td>
                <td>{whatIf.incomplete ? <Badge tone="warn">{t(locale, 'h6.incomplete')}</Badge> : fmtMoney(whatIf.baselineMarginIdr, whatIf.currency, locale)}</td>
                <td>{whatIf.incomplete ? <Badge tone="warn">{t(locale, 'h6.incomplete')}</Badge> : fmtMoney(whatIf.projectedMarginIdr, whatIf.currency, locale)}</td>
                <td>{whatIf.marginDeltaIdr === null ? '—' : fmtMoney(whatIf.marginDeltaIdr, whatIf.currency, locale)}</td>
              </tr>
            </tbody>
          </TableCard>
        </div>
      )}

      {tab === 'machines' && (
        <div className="stack">
          <Notice tone="warn">{t(locale, 'h6.machineAdvisory')}</Notice>
          {machines && (
            <>
              <div className="kpi-grid mb-4">
                <KpiCard icon={AlertTriangle} tone={machines.highRiskCount > 0 ? 'warn' : 'ok'} label={t(locale, 'h6.highRisk')} value={machines.highRiskCount} />
                <KpiCard icon={Wrench} tone={machines.currentlyDownCount > 0 ? 'warn' : 'ok'} label={t(locale, 'h6.downNow')} value={machines.currentlyDownCount} />
                <KpiCard icon={Wrench} label={t(locale, 'h6.mediumRisk')} value={machines.mediumRiskCount} />
                <KpiCard icon={Wrench} label={t(locale, 'h6.insufficient')} value={machines.insufficientHistoryCount} />
              </div>
              <SectionHeader
                title={t(locale, 'h6.tab.machines')}
                actions={onExportMachines ? <Button variant="secondary" onClick={onExportMachines}>{t(locale, 'h6.exportCsv')}</Button> : undefined}
              />
              {machines.machines.length === 0 ? (
                <EmptyState>{t(locale, 'h6.empty')}</EmptyState>
              ) : (
                <TableCard>
                  <thead>
                    <tr>
                      <th>{t(locale, 'h6.machine')}</th>
                      <th>{t(locale, 'h6.category')}</th>
                      <th>{t(locale, 'h6.hours')}</th>
                      <th>{t(locale, 'h6.breakdowns')}</th>
                      <th>{t(locale, 'h6.downtimeH')}</th>
                      <th>{t(locale, 'h6.daysMaint')}</th>
                      <th>{t(locale, 'h6.risk')}</th>
                      <th>{t(locale, 'h6.reasons')}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {machines.machines.map((m) => (
                      <tr key={m.equipmentId}>
                        <td><strong>{m.code}</strong> · {m.name}</td>
                        <td>{m.category}</td>
                        <td>{fmtNum(m.hoursInWindow, locale, 1)}</td>
                        <td>{m.breakdownCount}</td>
                        <td>{fmtNum(m.estimatedDowntimeHours, locale, 1)}</td>
                        <td>{m.daysSinceLastMaintenance ?? '—'}</td>
                        <td>
                          <Badge tone={m.riskLevel === 'high' || m.riskLevel === 'medium' ? 'warn' : m.riskLevel === 'low' ? 'ok' : 'neutral'}>
                            {t(locale, `h6.level.${m.riskLevel}`)}{m.riskLevel !== 'insufficient_data' ? ` (${m.riskScore})` : ''}
                          </Badge>
                        </td>
                        <td>{m.reasonCodes.length === 0 ? '—' : m.reasonCodes.map((r) => t(locale, `h6.reason.${r}`)).join(' · ')}</td>
                      </tr>
                    ))}
                  </tbody>
                </TableCard>
              )}
            </>
          )}
        </div>
      )}

      {tab === 'sustainability' && isManager && sustainability && (
        <div className="stack">
          {sustainability.incomplete && <Notice tone="warn">{t(locale, 'h6.incompleteNotice')}</Notice>}
          <div className="kpi-grid mb-4">
            <KpiCard icon={Droplets} label={t(locale, 'h6.waterM3T')} value={fmtMetric(sustainability.orgWaterM3PerTonne, locale, 2)} />
            <KpiCard icon={Leaf} label={t(locale, 'h6.purchasedNpkT')} value={fmtMetric(sustainability.orgPurchasedNutrientKgPerTonne, locale, 2)} />
            <KpiCard icon={Leaf} label={t(locale, 'h6.reusedNpkT')} value={fmtMetric(sustainability.orgReusedNutrientKgPerTonne, locale, 2)} />
            <KpiCard icon={Leaf} tone="ok" label={t(locale, 'h6.reuseShare')} value={fmtMetric(sustainability.orgNutrientReuseSharePct, locale, 1, '%')} />
            <KpiCard icon={Leaf} label={t(locale, 'h6.circularKgT')} value={fmtMetric(sustainability.orgCircularReuseKgPerTonne, locale, 2)} />
          </div>
          <SectionHeader
            title={t(locale, 'h6.tab.sustainability')}
            actions={onExportSustainability ? <Button variant="secondary" onClick={onExportSustainability}>{t(locale, 'h6.exportCsv')}</Button> : undefined}
          />
          {sustainability.farms.length === 0 ? (
            <EmptyState>{t(locale, 'h6.empty')}</EmptyState>
          ) : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'h6.farm')}</th>
                  <th>{t(locale, 'h6.outputT')}</th>
                  <th>{t(locale, 'h6.waterM3T')}</th>
                  <th>{t(locale, 'h6.purchasedNpkT')}</th>
                  <th>{t(locale, 'h6.reusedNpkT')}</th>
                  <th>{t(locale, 'h6.circularKgT')}</th>
                  <th>{t(locale, 'h6.reuseShare')}</th>
                  <th>{t(locale, 'h6.transfers')}</th>
                </tr>
              </thead>
              <tbody>
                {sustainability.farms.map((f) => (
                  <tr key={f.farmId}>
                    <td><strong>{f.farmCode}</strong> · {f.farmName}</td>
                    <td>{fmtNum(f.outputTonnes, locale, 2)}</td>
                    <td>{fmtMetric(f.waterM3PerTonne, locale, 2)}</td>
                    <td>{fmtMetric(f.purchasedNutrientKgPerTonne, locale, 2)}</td>
                    <td>{fmtMetric(f.reusedNutrientKgPerTonne, locale, 2)}</td>
                    <td>{fmtMetric(f.circularReuseKgPerTonne, locale, 2)}</td>
                    <td>{fmtMetric(f.nutrientReuseSharePct, locale, 1, '%')}</td>
                    <td>{f.circularTransferCount}</td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}
        </div>
      )}
    </section>
  )
}

export default function CompanyAnalyticsPanel({ farm, locale }: { farm: Farm; locale: Locale }) {
  const isManager = atLeast(farm.role, 'manager')
  const [tab, setTab] = useState<CompanyTab>(isManager ? 'seasons' : 'machines')

  const [aFrom, setAFrom] = useState(() => isoDaysAgo(180, farm.timezone))
  const [aTo, setATo] = useState(() => isoDaysAgo(91, farm.timezone))
  const [bFrom, setBFrom] = useState(() => isoDaysAgo(90, farm.timezone))
  const [bTo, setBTo] = useState(() => isoDaysAgo(0, farm.timezone))

  const [wfFrom, setWfFrom] = useState(() => isoDaysAgo(90, farm.timezone))
  const [wfTo, setWfTo] = useState(() => isoDaysAgo(0, farm.timezone))
  const [waterPct, setWaterPct] = useState('0')
  const [feedPct, setFeedPct] = useState('0')
  const [pricePct, setPricePct] = useState('0')
  const [yieldPct, setYieldPct] = useState('0')
  const [includeOrg, setIncludeOrg] = useState(true)

  const [lookback, setLookback] = useState(365)

  const [susFrom, setSusFrom] = useState(() => isoDaysAgo(180, farm.timezone))
  const [susTo, setSusTo] = useState(() => isoDaysAgo(0, farm.timezone))

  const [seasons, setSeasons] = useState<SeasonComparison | null>(null)
  const [whatIf, setWhatIf] = useState<WhatIfResult | null>(null)
  const [machines, setMachines] = useState<MachineRiskReport | null>(null)
  const [sustainability, setSustainability] = useState<SustainabilityReport | null>(null)
  const [presets, setPresets] = useState<WhatIfPreset[]>([])
  const [selectedPresetId, setSelectedPresetId] = useState('')
  const [digests, setDigests] = useState<DigestSchedule[]>([])
  const [deliveries, setDeliveries] = useState<DigestDelivery[]>([])
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  const loadSeasons = useCallback(async () => {
    if (!isManager) return
    try {
      setSeasons(await api.companySeasonComparison(farm.id, aFrom, aTo, bFrom, bTo))
      setError('')
    } catch (e) { setError(msgOf(e)) }
  }, [farm.id, isManager, aFrom, aTo, bFrom, bTo])

  const runWhatIf = useCallback(async () => {
    if (!isManager) return
    try {
      setWhatIf(await api.companyWhatIf(farm.id, {
        from: wfFrom,
        to: wfTo,
        waterCostDeltaPct: Number(waterPct || '0'),
        feedCostDeltaPct: Number(feedPct || '0'),
        priceDeltaPct: Number(pricePct || '0'),
        yieldDeltaPct: Number(yieldPct || '0'),
        includeOrgFarms: includeOrg,
      }))
      setError('')
    } catch (e) { setError(msgOf(e)) }
  }, [farm.id, isManager, wfFrom, wfTo, waterPct, feedPct, pricePct, yieldPct, includeOrg])

  const loadMachines = useCallback(async () => {
    try {
      setMachines(await api.companyMachineRisk(farm.id, undefined, lookback))
      setError('')
    } catch (e) { setError(msgOf(e)) }
  }, [farm.id, lookback])

  const loadSustainability = useCallback(async () => {
    if (!isManager) return
    try {
      setSustainability(await api.companySustainability(farm.id, susFrom, susTo))
      setError('')
    } catch (e) { setError(msgOf(e)) }
  }, [farm.id, isManager, susFrom, susTo])

  const loadPresets = useCallback(async () => {
    if (!isManager) return
    try {
      setPresets(await api.whatIfPresets(farm.organizationId))
    } catch (e) { setError(msgOf(e)) }
  }, [farm.organizationId, isManager])

  const loadDigests = useCallback(async () => {
    if (!isManager) return
    try {
      const list = await api.digestSchedules(farm.organizationId)
      setDigests(list)
      if (list.length > 0) {
        setDeliveries(await api.digestDeliveries(farm.organizationId, list[0].id))
      } else {
        setDeliveries([])
      }
    } catch (e) { setError(msgOf(e)) }
  }, [farm.organizationId, isManager])

  useEffect(() => {
    if (tab === 'seasons') void loadSeasons()
    if (tab === 'whatif') { void runWhatIf(); void loadPresets() }
    if (tab === 'machines') void loadMachines()
    if (tab === 'sustainability') void loadSustainability()
    if (tab === 'digests') void loadDigests()
  }, [tab, loadSeasons, runWhatIf, loadPresets, loadMachines, loadSustainability, loadDigests])

  const handleSelectPreset = (presetId: string) => {
    setSelectedPresetId(presetId)
    const found = presets.find((p) => p.id === presetId)
    if (!found) return
    const next = applyPresetParams(found.params)
    setWaterPct(next.waterPct)
    setFeedPct(next.feedPct)
    setPricePct(next.pricePct)
    setYieldPct(next.yieldPct)
    setIncludeOrg(next.includeOrg)
  }

  const handleSavePreset = async (name: string, notes: string) => {
    setBusy(true); setError('')
    try {
      const saved = await api.createWhatIfPreset(farm.organizationId, {
        name,
        notes: notes || null,
        params: {
          waterCostDeltaPct: Number(waterPct || '0'),
          feedCostDeltaPct: Number(feedPct || '0'),
          priceDeltaPct: Number(pricePct || '0'),
          yieldDeltaPct: Number(yieldPct || '0'),
          includeOrgFarms: includeOrg,
        },
      })
      setPresets((old) => [saved, ...old])
      setSelectedPresetId(saved.id)
    } catch (e) { setError(msgOf(e)) } finally { setBusy(false) }
  }

  const handleArchivePreset = async (presetId: string) => {
    setBusy(true); setError('')
    try {
      await api.deleteWhatIfPreset(farm.organizationId, presetId)
      setPresets((old) => old.filter((p) => p.id !== presetId))
      setSelectedPresetId('')
    } catch (e) { setError(msgOf(e)) } finally { setBusy(false) }
  }

  const handleCreateDigest = async (input: NewDigestInput) => {
    setBusy(true); setError('')
    try {
      await api.createDigestSchedule(farm.organizationId, {
        farmId: input.thisFarmOnly ? farm.id : null,
        name: input.name,
        format: input.format,
        cadence: input.cadence,
        sendHourLocal: input.sendHourLocal,
        dayOfWeek: input.dayOfWeek,
        recipientEmails: input.recipientEmails,
        enabled: true,
      })
      await loadDigests()
    } catch (e) { setError(msgOf(e)) } finally { setBusy(false) }
  }

  const handleToggleDigest = async (s: DigestSchedule) => {
    setBusy(true); setError('')
    try {
      await api.updateDigestSchedule(farm.organizationId, s.id, { enabled: !s.enabled })
      await loadDigests()
    } catch (e) { setError(msgOf(e)) } finally { setBusy(false) }
  }

  const handleRunDigestNow = async (scheduleId: string) => {
    setBusy(true); setError('')
    try {
      const delivery = await api.runDigestNow(farm.organizationId, scheduleId)
      setDeliveries((old) => [delivery, ...old])
      await loadDigests()
    } catch (e) { setError(msgOf(e)) } finally { setBusy(false) }
  }

  const handleDeleteDigest = async (scheduleId: string) => {
    setBusy(true); setError('')
    try {
      await api.deleteDigestSchedule(farm.organizationId, scheduleId)
      await loadDigests()
    } catch (e) { setError(msgOf(e)) } finally { setBusy(false) }
  }

  const exportSeasons = () => {
    if (!seasons) return
    const rows: CsvRow[] = seasons.farms.map((f) => ({
      farm_code: f.farmCode,
      farm_name: f.farmName,
      season_a_yield_kg: f.seasonA.yieldKg,
      season_b_yield_kg: f.seasonB.yieldKg,
      yield_delta_pct: f.yieldDeltaPct,
      season_b_total_cost_idr: f.seasonB.totalCostIdr,
      season_b_margin_idr: f.seasonB.marginIdr,
      margin_delta_idr: f.marginDeltaIdr,
      season_b_incomplete: f.seasonB.incomplete ? 'yes' : 'no',
    }))
    downloadCsv(`season-comparison-${bFrom}-${bTo}.csv`, rows)
  }

  const exportMachines = () => {
    if (!machines) return
    const rows: CsvRow[] = machines.machines.map((m) => ({
      code: m.code,
      name: m.name,
      category: m.category,
      hours_in_window: m.hoursInWindow,
      breakdowns: m.breakdownCount,
      downtime_hours: m.estimatedDowntimeHours,
      days_since_maint: m.daysSinceLastMaintenance,
      risk_score: m.riskScore,
      risk_level: m.riskLevel,
      currently_down: m.currentlyDown ? 'yes' : 'no',
      reasons: m.reasonCodes.join('; '),
    }))
    downloadCsv(`machine-risk-${machines.asOf}.csv`, rows)
  }

  const exportSustainability = () => {
    if (!sustainability) return
    const rows: CsvRow[] = sustainability.farms.map((f) => ({
      farm_code: f.farmCode,
      farm_name: f.farmName,
      output_tonnes: f.outputTonnes,
      water_m3_per_t: f.waterM3PerTonne,
      purchased_npk_kg_per_t: f.purchasedNutrientKgPerTonne,
      reused_npk_kg_per_t: f.reusedNutrientKgPerTonne,
      circular_reuse_kg_per_t: f.circularReuseKgPerTonne,
      nutrient_reuse_share_pct: f.nutrientReuseSharePct,
      circular_transfers: f.circularTransferCount,
      incomplete: f.incomplete ? 'yes' : 'no',
    }))
    downloadCsv(`sustainability-${susFrom}-${susTo}.csv`, rows)
  }

  return (
    <CompanyAnalyticsView
      locale={locale}
      tab={tab}
      isManager={isManager}
      seasons={seasons}
      whatIf={whatIf}
      machines={machines}
      sustainability={sustainability}
      error={error}
      onTab={setTab}
      onExportSeasons={exportSeasons}
      onExportMachines={exportMachines}
      onExportSustainability={exportSustainability}
    >
      {tab === 'seasons' && isManager && (
        <Card className="mb-4">
          <form className="form-row" onSubmit={(e: FormEvent) => { e.preventDefault(); void loadSeasons() }}>
            <label>{t(locale, 'h6.seasonA')} {t(locale, 'h6.from')} <input type="date" value={aFrom} onChange={(e) => setAFrom(e.target.value)} /></label>
            <label>{t(locale, 'h6.seasonA')} {t(locale, 'h6.to')} <input type="date" value={aTo} onChange={(e) => setATo(e.target.value)} /></label>
            <label>{t(locale, 'h6.seasonB')} {t(locale, 'h6.from')} <input type="date" value={bFrom} onChange={(e) => setBFrom(e.target.value)} /></label>
            <label>{t(locale, 'h6.seasonB')} {t(locale, 'h6.to')} <input type="date" value={bTo} onChange={(e) => setBTo(e.target.value)} /></label>
            <Button type="submit">{t(locale, 'h6.compare')}</Button>
          </form>
        </Card>
      )}
      {tab === 'whatif' && isManager && (
        <>
          <WhatIfPresetsBar
            locale={locale}
            presets={presets}
            selectedId={selectedPresetId}
            busy={busy}
            onSelect={handleSelectPreset}
            onSave={(n, nt) => void handleSavePreset(n, nt)}
            onArchive={(id) => void handleArchivePreset(id)}
          />
          <Card className="mb-4">
            <form className="form-row" onSubmit={(e: FormEvent) => { e.preventDefault(); void runWhatIf() }}>
              <label>{t(locale, 'h6.from')} <input type="date" value={wfFrom} onChange={(e) => setWfFrom(e.target.value)} /></label>
              <label>{t(locale, 'h6.to')} <input type="date" value={wfTo} onChange={(e) => setWfTo(e.target.value)} /></label>
              <label>{t(locale, 'h6.waterPct')} <input type="number" step="1" min="-80" max="300" value={waterPct} onChange={(e) => setWaterPct(e.target.value)} /></label>
              <label>{t(locale, 'h6.feedPct')} <input type="number" step="1" min="-80" max="300" value={feedPct} onChange={(e) => setFeedPct(e.target.value)} /></label>
              <label>{t(locale, 'h6.pricePct')} <input type="number" step="1" min="-80" max="300" value={pricePct} onChange={(e) => setPricePct(e.target.value)} /></label>
              <label>{t(locale, 'h6.yieldPct')} <input type="number" step="1" min="-80" max="200" value={yieldPct} onChange={(e) => setYieldPct(e.target.value)} /></label>
              <label><input type="checkbox" checked={includeOrg} onChange={(e) => setIncludeOrg(e.target.checked)} /> {t(locale, 'h6.orgWide')}</label>
              <Button type="submit">{t(locale, 'h6.runScenario')}</Button>
            </form>
          </Card>
        </>
      )}
      {tab === 'digests' && isManager && (
        <DigestSchedulesView
          locale={locale}
          schedules={digests}
          deliveries={deliveries}
          busy={busy}
          onCreate={(input) => void handleCreateDigest(input)}
          onToggle={(s) => void handleToggleDigest(s)}
          onRunNow={(id) => void handleRunDigestNow(id)}
          onDelete={(id) => void handleDeleteDigest(id)}
        />
      )}
      {tab === 'machines' && (
        <Card className="mb-4">
          <form className="form-row" onSubmit={(e: FormEvent) => { e.preventDefault(); void loadMachines() }}>
            <label>{t(locale, 'h6.lookback')}
              <select value={lookback} onChange={(e) => setLookback(Number(e.target.value))}>
                <option value={180}>180d</option>
                <option value={365}>365d</option>
                <option value={730}>730d</option>
              </select>
            </label>
            <Button type="submit">{t(locale, 'h6.refresh')}</Button>
          </form>
        </Card>
      )}
      {tab === 'sustainability' && isManager && (
        <Card className="mb-4">
          <form className="form-row" onSubmit={(e: FormEvent) => { e.preventDefault(); void loadSustainability() }}>
            <label>{t(locale, 'h6.from')} <input type="date" value={susFrom} onChange={(e) => setSusFrom(e.target.value)} /></label>
            <label>{t(locale, 'h6.to')} <input type="date" value={susTo} onChange={(e) => setSusTo(e.target.value)} /></label>
            <Button type="submit">{t(locale, 'h6.refresh')}</Button>
          </form>
        </Card>
      )}
    </CompanyAnalyticsView>
  )
}
