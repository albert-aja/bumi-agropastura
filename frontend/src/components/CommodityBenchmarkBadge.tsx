import { t, type Locale } from '../i18n'
import { fmtDate, fmtNum } from '../lib/locale'
import type { CommodityBenchmark } from '../types/api'
import { Badge } from './ui'

const AGENCY: Record<string, string> = { pihps_bi: 'PIHPS BI', kemendag_sp2kp: 'SP2KP' }

export const agencyName = (code: string) => AGENCY[code] ?? code

/** One government price, read-only. A missing price is "—", never zero. */
export function CommodityBenchmarkBadge({ benchmark, locale }: {
  benchmark: CommodityBenchmark | null | undefined
  locale: Locale
}) {
  if (!benchmark || benchmark.priceIdr == null) return <span className="muted tabular-nums">—</span>
  const region = benchmark.isNationalFallback
    ? t(locale, benchmark.priceTier === 'retail_hnt' ? 'price.nationalHnt' : 'price.national')
    : benchmark.regionLabel
  return (
    <span className="inline-flex flex-wrap items-center gap-2 tabular-nums">
      <strong>
        Rp {fmtNum(benchmark.priceIdr, locale, 0)} / {t(locale, `price.unit.${benchmark.unit}`)}
      </strong>
      <span className="muted text-sm">
        {t(locale, `price.tier.${benchmark.priceTier}`)} · {agencyName(benchmark.sourceAgency ?? '')} · {region} ·{' '}
        {t(locale, 'price.asOf', { date: fmtDate(benchmark.effectiveDate, locale) })}
      </span>
      {benchmark.isStale && <Badge tone="warn">{t(locale, 'price.stale')}</Badge>}
    </span>
  )
}
