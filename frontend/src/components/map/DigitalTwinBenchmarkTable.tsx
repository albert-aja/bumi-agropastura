import { t, type Locale } from '../../i18n'
import type { DigitalTwinBenchmark } from '../../types/api'

const DECIMALS: Record<string, number> = {
  zones: 0,
  mappedAreaHa: 2,
  alertsPer100Ha: 2,
  meanNdvi: 3,
}

const DASH = '—'

/** Display one benchmark cell: value plus rank ("0.25 (#1)"); unknown values (null/undefined/NaN) are an em dash. */
export function formatBenchmarkCell(kpi: string, value: number | null | undefined, rank: number | null | undefined): string {
  if (value === null || value === undefined || !Number.isFinite(value)) return DASH
  const digits = DECIMALS[kpi] ?? 2
  const text = kpi === 'zones' && !Number.isInteger(value) ? value.toFixed(1) : value.toFixed(digits)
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
      <table className="hyd-table bench-table">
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
                <td key={k}>{formatBenchmarkCell(k, f.kpis[k], f.ranks[k])}</td>
              ))}
            </tr>
          ))}
          <tr className="bench-median">
            <td>{t(locale, 'gis.twin.bench.median')}</td>
            {kpis.map((k) => (
              <td key={k}>{formatBenchmarkCell(k, benchmark.medians[k], null)}</td>
            ))}
          </tr>
        </tbody>
      </table>
    </div>
  )
}
