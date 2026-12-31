import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { en } from '../i18n/en'
import { id } from '../i18n/id'
import type { ZoneAgronomy, ZoneSummary } from '../types/api'
import { ZoneAgronomyBody } from './ZoneAgronomyCard'

const zone: ZoneSummary = {
  id: 'z1', farmId: 'f1', farmName: 'Alpha', code: 'Z1', name: 'Corn',
  areaM2: 1000, soilCode: 'loam', fieldCapacityMm: 150, wiltingPointMm: 60,
  cropCode: 'CORN', stage: 'growing', latestSnapshotId: null, latestRunId: null,
  latestSnapshotDate: null, latestClosingMm: null, latestWaterStatus: null,
  openAlertCount: 0, activePhiUntilDate: null,
}

const sample: ZoneAgronomy = {
  zoneId: 'z1', batchId: 'b1', placeholder: true,
  gdd: { runId: 'r1', date: '2027-01-03', skipped: false, incomplete: false, gddDay: 14.5, gddCum: 420, targetGdd: 1200, remainingGdd: 780, estimatedHarvestDate: '2027-02-26', flags: ['STAGE_TRANSITION_DUE'], missing: [] },
  vpd: { runId: 'r2', date: '2027-01-03', incomplete: false, esKpa: 3.1, eaKpa: 2.1, vpdKpa: 1.0, resultQuality: 'estimated', flags: ['VPD_RH_MEAN_FALLBACK'], missing: [] },
  disease: { runId: 'r3', date: '2027-01-03', skipped: false, incomplete: false, profileCode: 'BLIGHT', riskIndex: 8.5, wetHours: 10, validHours: 48, flags: [], missing: [] },
  yield: { runId: null, date: null, incomplete: true, relativeYieldRatio: null, forecastYieldKgHa: null, forecastTotalYieldKg: null, heatPenaltyFraction: null, flags: [], missing: ['water_balance_v2_transpiration'] },
}

describe('ZoneAgronomyBody', () => {
  it('renders estimated VPD badge, non-diagnostic disclaimer, and v2 yield note in EN and ID', () => {
    const enHtml = renderToStaticMarkup(<ZoneAgronomyBody zone={zone} data={sample} locale="en" />)
    expect(enHtml).toContain('Estimated (RH mean fallback)')
    expect(enHtml).toContain('not a plant disease diagnosis')
    expect(enHtml).toContain('water_balance@2')
    expect(enHtml).toContain('Placeholder parameters')

    const idHtml = renderToStaticMarkup(<ZoneAgronomyBody zone={zone} data={sample} locale="id" />)
    expect(idHtml).toContain('Perkiraan (cadangan RH rata-rata)')
    expect(idHtml).toContain('bukan diagnosis penyakit tanaman')
    expect(idHtml).toContain('water_balance@2')
  })

  it('has 100% EN/ID key parity for agro.* keys', () => {
    const enKeys = Object.keys(en).filter((k) => k.startsWith('agro.')).sort()
    const idKeys = Object.keys(id).filter((k) => k.startsWith('agro.')).sort()
    expect(idKeys).toEqual(enKeys)
    expect(enKeys.length).toBeGreaterThanOrEqual(20)
  })
})
