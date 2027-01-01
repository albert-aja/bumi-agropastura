import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { CommodityBenchmark } from '../types/api'
import { CommodityBenchmarkBadge } from './CommodityBenchmarkBadge'
import { ReferencePriceView } from './ReferencePriceCard'

const price: CommodityBenchmark = {
  commodityCode: 'EGG', priceIdr: 29500, unit: 'kg', priceTier: 'retail_hnt', provinceCode: '12',
  regionLabel: 'Sumatera Utara', isNationalFallback: false, sourceAgency: 'kemendag_sp2kp',
  effectiveDate: '2026-12-31', isStale: false,
}

describe('CommodityBenchmarkBadge', () => {
  it('shows price, unit, tier, agency, region and date', () => {
    const html = renderToStaticMarkup(<CommodityBenchmarkBadge benchmark={price} locale="en" />)
    for (const part of ['Rp 29,500 / kg', 'Retail', 'SP2KP', 'Sumatera Utara', 'as of 31 Dec 2026', 'tabular-nums']) {
      expect(html).toContain(part)
    }
    expect(html).not.toContain('Older than 7 days')
  })

  it('uses Indonesian wording, units and number format', () => {
    const html = renderToStaticMarkup(<CommodityBenchmarkBadge benchmark={{ ...price, unit: 'head' }} locale="id" />)
    expect(html).toContain('Rp 29.500 / ekor')
    expect(html).toContain('Eceran')
  })

  it('marks stale and national fallback prices', () => {
    const html = renderToStaticMarkup(
      <CommodityBenchmarkBadge benchmark={{ ...price, isStale: true, isNationalFallback: true, sourceAgency: 'pihps_bi' }} locale="en" />,
    )
    expect(html).toContain('Older than 7 days')
    expect(html).toContain('National (HNT)')
    expect(html).toContain('PIHPS BI')

    const idHtml = renderToStaticMarkup(
      <CommodityBenchmarkBadge benchmark={{ ...price, isNationalFallback: true, priceTier: 'retail_hnt' }} locale="id" />,
    )
    expect(idHtml).toContain('Nasional (HNT)')

    const wholesaleFallback = renderToStaticMarkup(
      <CommodityBenchmarkBadge benchmark={{ ...price, isNationalFallback: true, priceTier: 'wholesale' }} locale="en" />,
    )
    expect(wholesaleFallback).toContain('National price')
  })

  it('prompts to set farm province when unset', () => {
    const card = renderToStaticMarkup(
      <ReferencePriceView
        data={{ asOf: '2026-12-31', farmProvinceCode: null, benchmarks: [{ ...price, isNationalFallback: true }], syncHealth: [] }}
        commodityCode="EGG"
        fixed
        locale="en"
      />,
    )
    expect(card).toContain('National (HNT)')
    expect(card).toContain('Set farm province in Setup to compare local prices.')

    const idCard = renderToStaticMarkup(
      <ReferencePriceView
        data={{ asOf: '2026-12-31', farmProvinceCode: null, benchmarks: [{ ...price, isNationalFallback: true }], syncHealth: [] }}
        commodityCode="EGG"
        fixed
        locale="id"
      />,
    )
    expect(idCard).toContain('Nasional (HNT)')
    expect(idCard).toContain('Atur provinsi kebun di Pengaturan untuk membandingkan harga lokal.')
  })

  it('shows a dash, never zero, when there is no price', () => {
    for (const benchmark of [null, { ...price, priceIdr: null }]) {
      const html = renderToStaticMarkup(<CommodityBenchmarkBadge benchmark={benchmark} locale="en" />)
      expect(html).toContain('—')
      expect(html).not.toContain('Rp')
    }
    const card = renderToStaticMarkup(
      <ReferencePriceView data={{ asOf: '2026-12-31', farmProvinceCode: '12', benchmarks: [price], syncHealth: [] }} commodityCode="OIL_PALM_FFB" fixed locale="en" />,
    )
    expect(card).toContain('—')
    expect(card).not.toContain('Rp')
  })
})
