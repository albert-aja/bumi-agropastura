import { CardTable } from '../ui'
import { fmtFixed } from '../../lib/locale'
import { t, type Locale } from '../../i18n'
import type { DigitalTwinBenchmark } from '../../types/api'

const DECIMALS: Record<string, number> = {
  zones: 0,
  mappedAreaHa: 2,
  alertsPer100Ha: 2,
  meanNdvi: 3,
}

/** Fractions (0..1, 4 dp on the wire) shown as percentages with 2 dp so the displayed precision matches the ranking. */
const PERCENT_KPIS = new Set([
  'attentionShare',
  'watchShare',
  'optimalShare',
  'noDataShare',
  'waterStressShare',
  'hydraulicCoverage',
  'floraCoverage',
])

const DASH = '—'

/** Display one benchmark cell: value plus rank ("0.25 (#1)"); unknown values (null/undefined/NaN) are an em dash. */
export function formatBenchmarkCell(kpi: string, value: number | null | undefined, rank: number | null | undefined, locale: Locale = 'en'): string {
  if (value === null || value === undefined || !Number.isFinite(value)) return DASH
  const digits = DECIMALS[kpi] ?? 2
  const text = PERCENT_KPIS.has(kpi)
    ? `${fmtFixed(value * 100, locale, 2)}%`
    : kpi === 'zones' && !Number.isInteger(value)
      ? fmtFixed(value, locale, 1)
      : fmtFixed(value, locale, digits)
  return rank !== null && rank !== undefined && Number.isFinite(rank) ? `${text} (#${rank})` : text
}

interface DigitalTwinBenchmarkTableProps {
  locale: Locale
  benchmark: DigitalTwinBenchmark
}

export default function DigitalTwinBenchmarkTable({ locale, benchmark }: DigitalTwinBenchmarkTableProps) {
  const kpis = benchmark.kpiOrder
  return (
    <div className="bench-wrap">
      {benchmark.truncated && (
        <p className="muted text-[0.75rem] [margin:0_0_6px]">
          {t(locale, 'gis.twin.bench.truncated', { shown: benchmark.farms.length, total: benchmark.totalPeerFarms })}
        </p>
      )}
      <CardTable className="hyd-table bench-table">
        <thead>
          <tr>
            <th>{t(locale, 'gis.twin.bench.farm')}</th>
            {kpis.map((k) => {
              const dir = benchmark.kpiDirection[k] ?? 'info'
              return (
                <th key={k} title={t(locale, `gis.twin.bench.dir.${dir}`)}>
                  {t(locale, `gis.twin.bench.kpi.${k}`)} {dir === 'higher' ? '↑' : dir === 'lower' ? '↓' : ''}
                </th>
              )
            })}
          </tr>
        </thead>
        <tbody>
          {benchmark.farms.map((f) => (
            <tr key={f.farmId} className={f.reference ? 'bench-ref' : undefined} data-reference={f.reference ? 'true' : 'false'}>
              <td>
                <strong>{f.farmName}</strong>
                <div className="meta">
                  {f.farmCode}
                  {f.reference ? ` · ${t(locale, 'gis.twin.bench.you')}` : ''}
                </div>
              </td>
              {kpis.map((k) => (
                <td key={k}>{formatBenchmarkCell(k, f.kpis[k], f.ranks[k], locale)}</td>
              ))}
            </tr>
          ))}
          <tr className="bench-median">
            <td>{t(locale, 'gis.twin.bench.median')}</td>
            {kpis.map((k) => (
              <td key={k}>{formatBenchmarkCell(k, benchmark.medians[k], null, locale)}</td>
            ))}
          </tr>
        </tbody>
      </CardTable>
    </div>
  )
}
