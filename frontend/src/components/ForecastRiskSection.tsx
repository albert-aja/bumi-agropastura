import { useCallback, useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { downloadCsv } from '../lib/csv'
import { fmtDate, fmtNum } from '../lib/locale'
import { atLeast } from '../lib/roles'
import type { Farm, ForecastRiskSummary } from '../types/api'
import { AlertTriangle, TrendingUp } from 'lucide-react'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, TableCard } from './ui'

const HORIZONS = [14, 30, 60, 90] as const
const message = (e: unknown) => (e instanceof Error ? e.message : String(e))

/** Pure presentational view exported for SSR tests. */
export function ForecastRiskView({
  locale,
  summary,
  onExport,
}: {
  locale: Locale
  summary: ForecastRiskSummary
  onExport?: () => void
}) {
  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <Notice tone="warn">{t(locale, 'forecast.advisory')}</Notice>
        {onExport && <Button onClick={onExport}>{t(locale, 'forecast.exportCsv')}</Button>}
      </div>

      <SectionHeader title={t(locale, 'forecast.streamsTitle', { days: summary.horizonDays })} />
      <TableCard>
        <thead>
          <tr>
            <th>{t(locale, 'forecast.stream')}</th>
            <th>{t(locale, 'forecast.status')}</th>
            <th>{t(locale, 'forecast.range')}</th>
            <th>{t(locale, 'forecast.weeklyAvg')}</th>
            <th>{t(locale, 'forecast.trend')}</th>
            <th>{t(locale, 'forecast.history')}</th>
          </tr>
        </thead>
        <tbody>
          {summary.forecasts.map((f) => (
            <tr key={f.stream}>
              <td><strong>{t(locale, `forecast.stream.${f.stream}`)}</strong></td>
              <td>
                <Badge tone={f.sufficientData ? 'ok' : 'warn'}>
                  {t(locale, f.sufficientData ? 'forecast.ready' : 'forecast.insufficient')}
                </Badge>
              </td>
              <td>
                {f.sufficientData && f.lowEstimate != null && f.midEstimate != null && f.highEstimate != null
                  ? `${fmtNum(f.lowEstimate, locale, 0)}–${fmtNum(f.highEstimate, locale, 0)} ${f.unit} (${fmtNum(f.midEstimate, locale, 0)})`
                  : '—'}
              </td>
              <td>{f.recentWeeklyAvg == null ? '—' : `${fmtNum(f.recentWeeklyAvg, locale, 1)} ${f.unit}`}</td>
              <td>
                {f.trendPct == null ? '—' : `${f.trendPct > 0 ? '+' : ''}${fmtNum(f.trendPct, locale, 1)}%`}
              </td>
              <td>{f.sampleCount} · {f.spanDays}d</td>
            </tr>
          ))}
        </tbody>
      </TableCard>

      <SectionHeader title={t(locale, 'forecast.flagsTitle', { crit: summary.criticalFlagCount, warn: summary.warningFlagCount })} />
      {summary.flags.length === 0 ? (
        <EmptyState icon={TrendingUp}>{t(locale, 'forecast.noFlags')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'forecast.date')}</th>
              <th>{t(locale, 'forecast.severity')}</th>
              <th>{t(locale, 'forecast.flag')}</th>
              <th>{t(locale, 'forecast.entity')}</th>
              <th>{t(locale, 'forecast.observed')}</th>
              <th>{t(locale, 'forecast.expected')}</th>
            </tr>
          </thead>
          <tbody>
            {summary.flags.map((flag) => (
              <tr key={flag.flagId}>
                <td>{fmtDate(flag.observedOn, locale)}</td>
                <td>
                  <Badge tone={flag.severity === 'CRITICAL' ? 'bad' : 'warn'}>
                    <AlertTriangle size={12} aria-hidden /> {flag.severity}
                  </Badge>
                </td>
                <td>{t(locale, `forecast.code.${flag.code}`)}</td>
                <td>{flag.entityLabel}</td>
                <td>{flag.observedValue == null ? '—' : `${fmtNum(flag.observedValue, locale, 1)} ${flag.unit}`}</td>
                <td>{flag.expectedRange}</td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}
    </div>
  )
}

export default function ForecastRiskSection({ farms, locale }: { farms: Farm[]; locale: Locale }) {
  const farm = farms[0]
  const [horizonDays, setHorizonDays] = useState<number>(30)
  const [summary, setSummary] = useState<ForecastRiskSummary | null>(null)
  const [error, setError] = useState('')

  const load = useCallback(async () => {
    if (!farm || !atLeast(farm.role, 'supervisor')) return
    setError('')
    try {
      setSummary(await api.forecastSummary(farm.id, 180, horizonDays))
    } catch (e) {
      setError(message(e))
    }
  }, [farm, horizonDays])

  useEffect(() => { void load() }, [load])

  if (!farm || !atLeast(farm.role, 'supervisor')) return null

  const exportCsv = () => {
    if (!summary) return
    downloadCsv(`forecasts-risk-${farm.code}-${horizonDays}d.csv`, summary.forecasts.map((f) => ({
      stream: f.stream,
      unit: f.unit,
      sufficientData: f.sufficientData ? 'yes' : 'no',
      lowEstimate: f.lowEstimate,
      midEstimate: f.midEstimate,
      highEstimate: f.highEstimate,
      recentWeeklyAvg: f.recentWeeklyAvg,
      trendPct: f.trendPct,
      sampleCount: f.sampleCount,
      spanDays: f.spanDays,
    })))
  }

  return (
    <Card className="mb-4 space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <SectionHeader title={t(locale, 'forecast.heading')} />
        <label className="text-sm">
          {t(locale, 'forecast.horizon')}{' '}
          <select value={horizonDays} onChange={(e) => setHorizonDays(Number(e.target.value))}>
            {HORIZONS.map((d) => <option key={d} value={d}>{d}d</option>)}
          </select>
        </label>
      </div>
      {error && <Notice tone="error">{error}</Notice>}
      {summary && <ForecastRiskView locale={locale} summary={summary} onExport={exportCsv} />}
    </Card>
  )
}
