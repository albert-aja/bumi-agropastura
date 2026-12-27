import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { MissingLimitsNotice, eventTypesFor, hasWaterQualityLimits, num } from './AquaculturePanel'

const EMPTY_PROFILE = {
  code: 'tilapia-pond',
  name: 'Tilapia Pond',
  tempMinC: null,
  tempMaxC: null,
  doMinMgL: null,
  phMin: null,
  phMax: null,
  salinityMinPsu: null,
  salinityMaxPsu: null,
  nh3MaxMgL: null,
}

describe('aquaculture form rules', () => {
  it('offers no feeding where nothing is fed, and drying only for seaweed', () => {
    const seaweed = eventTypesFor({ usesFeed: false, commodityGroup: 'macroalgae' })
    expect(seaweed).not.toContain('feeding')
    expect(seaweed).toContain('drying_yield')
    const fish = eventTypesFor({ usesFeed: true, commodityGroup: 'finfish_marine' })
    expect(fish).toContain('feeding')
    expect(fish).not.toContain('drying_yield')
  })

  it('never turns a blank field into zero', () => {
    expect(num('')).toBeUndefined()
    expect(num('  ')).toBeUndefined()
    expect(num('0')).toBe(0)
  })
})

describe('aquaculture missing water-quality limits notice', () => {
  it('shows advisory warning when all water-quality limits are null/empty', () => {
    expect(hasWaterQualityLimits(EMPTY_PROFILE)).toBe(false)

    const enHtml = renderToStaticMarkup(<MissingLimitsNotice profiles={[EMPTY_PROFILE]} locale="en" />)
    expect(enHtml).toContain('Tilapia Pond')
    expect(enHtml).toContain('out-of-range checks are not active')

    const idHtml = renderToStaticMarkup(<MissingLimitsNotice profiles={[EMPTY_PROFILE]} locale="id" />)
    expect(idHtml).toContain('Tilapia Pond')
    expect(idHtml).toContain('pemeriksaan di luar batas belum aktif')
  })

  it('hides the notice when at least one limit band is configured', () => {
    const configured = { ...EMPTY_PROFILE, doMinMgL: 4 }
    expect(hasWaterQualityLimits(configured)).toBe(true)

    const html = renderToStaticMarkup(<MissingLimitsNotice profiles={[configured]} locale="en" />)
    expect(html).toBe('')
  })
})
