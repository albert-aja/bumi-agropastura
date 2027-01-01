import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { REFERENCE_COMMODITIES } from '../lib/referenceCommodities'
import type { CommodityBenchmarks } from '../types/api'
import { agencyName, CommodityBenchmarkBadge } from './CommodityBenchmarkBadge'
import { Card, SectionHeader } from './ui'

const commodityName = (locale: Locale, code: string) =>
  (REFERENCE_COMMODITIES as readonly string[]).includes(code) ? t(locale, `price.item.${code}`) : code

export function ReferencePriceView({ data, commodityCode, fixed, failed, onCommodity, locale }: {
  data: CommodityBenchmarks | null
  commodityCode: string
  /** The surface already knows the commodity, so there is nothing to choose. */
  fixed?: boolean
  failed?: boolean
  onCommodity?: (code: string) => void
  locale: Locale
}) {
  const rows = data?.benchmarks.filter((b) => b.commodityCode === commodityCode && b.priceIdr != null) ?? []
  const problems = data?.syncHealth.filter((h) => h.status !== 'success') ?? []
  return (
    <Card className="mb-4">
      <SectionHeader title={t(locale, 'price.title')} description={t(locale, 'price.advisory')} />
      {fixed ? (
        <div className="kpi-label">{commodityName(locale, commodityCode)}</div>
      ) : (
        <label>{t(locale, 'price.commodity')}
          <select value={commodityCode} onChange={(e) => onCommodity?.(e.target.value)}>
            {REFERENCE_COMMODITIES.map((code) => <option key={code} value={code}>{commodityName(locale, code)}</option>)}
          </select>
        </label>
      )}
      <div className="mt-2 flex flex-col gap-1">
        {rows.length === 0
          ? <CommodityBenchmarkBadge benchmark={null} locale={locale} />
          : rows.map((b) => <CommodityBenchmarkBadge key={b.priceTier} benchmark={b} locale={locale} />)}
      </div>
      {data && !data.farmProvinceCode && (
        <p className="muted text-sm mt-2">{t(locale, 'price.setProvincePrompt')}</p>
      )}
      {failed && <p className="muted text-sm mt-2">{t(locale, 'price.loadError')}</p>}
      {problems.map((h) => (
        <p key={h.sourceAgency} className="muted text-sm mt-2">
          {t(locale, 'price.feedProblem', { agency: agencyName(h.sourceAgency) })}
        </p>
      ))}
    </Card>
  )
}

/** Read-only comparison against government prices. Pass commodityCode when the surface knows it. */
export function ReferencePriceCard({ farmId, commodityCode, initialCode = 'RICE', locale }: {
  farmId: string
  commodityCode?: string
  initialCode?: string
  locale: Locale
}) {
  const [data, setData] = useState<CommodityBenchmarks | null>(null)
  const [failed, setFailed] = useState(false)
  const [chosen, setChosen] = useState(initialCode)

  useEffect(() => {
    let current = true
    setData(null)
    setFailed(false)
    api.referencePriceBenchmarks(farmId)
      .then((next) => { if (current) setData(next) })
      .catch(() => { if (current) setFailed(true) })
    return () => { current = false }
  }, [farmId])

  return (
    <ReferencePriceView
      data={data}
      commodityCode={commodityCode ?? chosen}
      fixed={commodityCode != null}
      failed={failed}
      onCommodity={setChosen}
      locale={locale}
    />
  )
}
