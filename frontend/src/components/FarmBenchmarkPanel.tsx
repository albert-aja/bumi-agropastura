import { useEffect, useMemo, useState } from 'react'
import { CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { buildBenchmarkCsv } from '../lib/benchmarkCsv'
import { fmtFixed } from '../lib/locale'
import { palette } from '../theme/colors'

const SERIES_COLORS = [palette.green800, palette.sky700, palette.amber600, palette.purple400, palette.red800, palette.cyan500]
import type { FarmBenchmark, FarmBenchmarkTrends } from '../types/api'
import { Button, Card, CardTable, EmptyState, Notice, SegmentedTabs } from './ui'

type TrendMetric = 'alertsPer100Ha' | 'waterStressPct' | 'sensorStalenessPct' | 'completenessPct'

const METRIC_UNIT: Record<TrendMetric, string> = {
  alertsPer100Ha: '',
  waterStressPct: '%',
  sensorStalenessPct: '%',
  completenessPct: '%',
}

function fmtNum(v: number | null | undefined, locale: Locale, digits = 2, suffix = ''): string {
  if (v === null || v === undefined || !Number.isFinite(v)) return '—'
  return `${fmtFixed(v, locale, digits)}${suffix}`
}

export function FarmBenchmarkPanel({ locale }: { locale: Locale }) {
  const [granularity, setGranularity] = useState<'weekly' | 'seasonal'>('weekly')
  const [metric, setMetric] = useState<TrendMetric>('waterStressPct')
  const [benchmark, setBenchmark] = useState<FarmBenchmark | null>(null)
  const [trends, setTrends] = useState<FarmBenchmarkTrends | null>(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')

  useEffect(() => {
    let active = true
    setLoading(true)
    setError('')
    const weeks = granularity === 'seasonal' ? 52 : 12
    Promise.all([
      api.farmsBenchmark(),
      api.farmsBenchmarkTrends(granularity, weeks),
    ])
      .then(([b, tr]) => {
        if (!active) return
        setBenchmark(b)
        setTrends(tr)
      })
      .catch((e: unknown) => {
        if (active) setError(e instanceof Error ? e.message : String(e))
      })
      .finally(() => {
        if (active) setLoading(false)
      })
    return () => { active = false }
  }, [granularity])

  const { chartData, farmSeries } = useMemo(() => {
    const series = trends?.series ?? []
    const farmsMap = new Map<string, string>()
    const bucketsMap = new Map<string, Record<string, string | number | null>>()
    for (const row of series) {
      farmsMap.set(row.farmCode, row.farmName)
      let point = bucketsMap.get(row.bucketLabel)
      if (!point) {
        point = { label: row.bucketLabel }
        bucketsMap.set(row.bucketLabel, point)
      }
      point[row.farmCode] = row[metric] ?? null
    }
    return {
      chartData: [...bucketsMap.values()],
      farmSeries: [...farmsMap.entries()].map(([code, name]) => ({ code, name })),
    }
  }, [trends, metric])

  const handleExportCsv = () => {
    const csv = buildBenchmarkCsv(benchmark?.farms ?? [], trends?.series ?? [], granularity)
    const blob = new Blob([csv], { type: 'text/csv;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `bumi-farm-benchmark-${granularity}.csv`
    document.body.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
  }

  return (
    <section className="space-y-3 mt-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="text-lg font-semibold m-0">{t(locale, 'compare.bench.heading')}</h2>
          <p className="muted text-sm m-0">{t(locale, 'compare.bench.help')}</p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <SegmentedTabs
            label={t(locale, 'compare.bench.granularity')}
            value={granularity}
            onChange={setGranularity}
            tabs={[
              { id: 'weekly', label: t(locale, 'compare.bench.weekly') },
              { id: 'seasonal', label: t(locale, 'compare.bench.seasonal') },
            ]}
          />
          <Button type="button" onClick={handleExportCsv} disabled={!benchmark?.farms.length && !trends?.series.length}>
            {t(locale, 'compare.bench.exportCsv')}
          </Button>
        </div>
      </div>

      {error && <Notice tone="error">{error}</Notice>}
      {loading && <p className="muted">{t(locale, 'compare.bench.loading')}</p>}

      {!loading && (!benchmark || benchmark.farms.length === 0) ? (
        <EmptyState>{t(locale, 'compare.bench.empty')}</EmptyState>
      ) : benchmark && (
        <Card>
          <div className="overflow-x-auto">
            <CardTable>
              <thead>
                <tr>
                  <th>{t(locale, 'compare.bench.colFarm')}</th>
                  <th>{t(locale, 'compare.bench.colZones')}</th>
                  <th>{t(locale, 'compare.bench.colArea')}</th>
                  <th>{t(locale, 'compare.bench.colAlerts')}</th>
                  <th>{t(locale, 'compare.bench.colStress')}</th>
                  <th>{t(locale, 'compare.bench.colStale')}</th>
                  <th>{t(locale, 'compare.bench.colComplete')}</th>
                </tr>
              </thead>
              <tbody>
                {benchmark.farms.map((f) => (
                  <tr key={f.farmId}>
                    <td>
                      <strong>{f.farmName}</strong>
                      <div className="muted text-xs">{f.farmCode}</div>
                    </td>
                    <td className="tabular-nums">{f.zones}</td>
                    <td className="tabular-nums">{fmtNum(f.mappedAreaHa, locale, 2)}</td>
                    <td className="tabular-nums">{fmtNum(f.alertsPer100Ha, locale, 2)}</td>
                    <td className="tabular-nums">{fmtNum(f.waterStressPct, locale, 2, '%')}</td>
                    <td className="tabular-nums">{fmtNum(f.sensorStalenessPct, locale, 2, '%')}</td>
                    <td className="tabular-nums">{fmtNum(f.completenessPct, locale, 2, '%')}</td>
                  </tr>
                ))}
              </tbody>
            </CardTable>
          </div>
        </Card>
      )}

      <Card>
        <div className="flex flex-wrap items-center justify-between gap-2 mb-3">
          <label className="flex items-center gap-2 text-sm">
            <span>{t(locale, 'compare.bench.metricLabel')}</span>
            <select value={metric} onChange={(e) => setMetric(e.target.value as TrendMetric)}>
              <option value="alertsPer100Ha">{t(locale, 'compare.bench.colAlerts')}</option>
              <option value="waterStressPct">{t(locale, 'compare.bench.colStress')}</option>
              <option value="sensorStalenessPct">{t(locale, 'compare.bench.colStale')}</option>
              <option value="completenessPct">{t(locale, 'compare.bench.colComplete')}</option>
            </select>
          </label>
          <span className="muted text-xs tabular-nums">
            {trends ? `${trends.fromDate} – ${trends.toDate}` : '—'}
          </span>
        </div>

        {chartData.length === 0 ? (
          <EmptyState>{t(locale, 'compare.bench.trendsEmpty')}</EmptyState>
        ) : (
          <ResponsiveContainer width="100%" height={280}>
            <LineChart data={chartData} margin={{ top: 10, right: 16, bottom: 4, left: 0 }}>
              <CartesianGrid stroke="var(--c-line)" vertical={false} />
              <XAxis dataKey="label" />
              <YAxis unit={METRIC_UNIT[metric]} />
              <Tooltip />
              {farmSeries.map((fs, idx) => (
                <Line
                  key={fs.code}
                  type="monotone"
                  dataKey={fs.code}
                  name={fs.name}
                  stroke={SERIES_COLORS[idx % SERIES_COLORS.length]}
                  strokeWidth={2}
                  connectNulls={false}
                  dot={false}
                  isAnimationActive={false}
                />
              ))}
            </LineChart>
          </ResponsiveContainer>
        )}
      </Card>
    </section>
  )
}
