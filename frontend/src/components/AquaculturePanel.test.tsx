import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { MissingLimitsNotice, eventTypesFor, hasWaterQualityLimits, num, strictestWaterBand, waterValueStatus } from './AquaculturePanel'
import type { AquaCohort, AquaProfile } from '../types/api'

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

describe('water-quality band check', () => {
  it('picks the strictest band across live cohorts and ignores null values', () => {
    const p1 = { ...EMPTY_PROFILE, id: 'p1', versionId: 'v1', doMinMgL: 3, phMin: 6, phMax: 8.5 } as AquaProfile
    const p2 = { ...EMPTY_PROFILE, id: 'p2', versionId: 'v2', doMinMgL: 5, phMin: 6.5, phMax: 8 } as AquaProfile
    const c1 = { id: 'c1', waterUnitId: 'u1', profileVersionId: 'v1', status: 'active' } as AquaCohort
    const c2 = { id: 'c2', waterUnitId: 'u1', profileVersionId: 'v2', status: 'quarantined' } as AquaCohort
    const c3 = { id: 'c3', waterUnitId: 'u1', profileVersionId: 'v2', status: 'harvested' } as AquaCohort

    const band = strictestWaterBand([c1, c2, c3], [p1, p2], 'u1')
    expect(band.doMgL).toEqual({ min: 5, max: null })
    expect(band.ph).toEqual({ min: 6.5, max: 8 })
    expect(waterValueStatus(4, band.doMgL)).toBe('low')
    expect(waterValueStatus(5, band.doMgL)).toBe('ok')
    expect(waterValueStatus(null, band.doMgL)).toBe('ok')
    expect(waterValueStatus(8.2, band.ph)).toBe('high')
  })
})
