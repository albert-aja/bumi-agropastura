import { describe, expect, it, vi } from 'vitest'
import { renderToString } from 'react-dom/server'
import type { ZoneNutrientBalance, ZoneSummary } from '../types/api'

vi.mock('../api/client', () => ({ api: {} }))
const { ZoneNpkBody } = await import('./ZoneNpkCard')

const zone: ZoneSummary = {
  id: 'z1', farmId: 'f1', farmName: 'Alpha', code: 'C1', name: 'Corn 1', cropCode: 'CORN', stage: 'growing',
  soilCode: 'LOAM', areaM2: 1000, fieldCapacityMm: 100, wiltingPointMm: 40, latestSnapshotId: null, latestSnapshotDate: null,
  latestClosingMm: null, latestWaterStatus: null, latestRunId: null, openAlertCount: 0, activePhiUntilDate: null,
}

const full: ZoneNutrientBalance = {
  zoneId: 'z1', date: '2027-01-10', runId: 'r1',
  nCloseKgHa: 85.5, pCloseKgHa: 30.2, kCloseKgHa: 140, nOrgCloseKgHa: null,
  actualUptakeNKgHa: 1.5, actualUptakePKgHa: 0.45, actualUptakeKKgHa: 2,
  shortfallNKgHa: 1, shortfallPKgHa: 0, shortfallKKgHa: 0,
  nLeachedKgHa: null,
  creditNKgHa: 10, creditPKgHa: 2, creditKKgHa: 4,
  appliedNKgHa: 20, appliedPKgHa: 5, appliedKKgHa: 8,
  activeFlags: ['NUTRIENT_DEFICIT'],
}

describe('ZoneNpkCard', () => {
  it('renders closing N/P/K, unknowns as dash, shortfall, flags and trace link in both languages', () => {
    for (const locale of ['en', 'id'] as const) {
      const html = renderToString(<ZoneNpkBody zone={zone} balance={full} locale={locale} />)
      expect(html).not.toMatch(/npk\.|alertCode\./)
      expect(html).toContain('—')
      expect(html).toContain('map-link-btn')
      expect(html).toContain(locale === 'en' ? 'Soil Nutrient Deficit' : 'Defisit Hara Tanah')
    }
  })

  it('renders empty state before first flora.npk run', () => {
    const empty: ZoneNutrientBalance = {
      zoneId: 'z1', date: null, runId: null,
      nCloseKgHa: null, pCloseKgHa: null, kCloseKgHa: null, nOrgCloseKgHa: null,
      actualUptakeNKgHa: null, actualUptakePKgHa: null, actualUptakeKKgHa: null,
      shortfallNKgHa: null, shortfallPKgHa: null, shortfallKKgHa: null,
      nLeachedKgHa: null,
      creditNKgHa: null, creditPKgHa: null, creditKKgHa: null,
      appliedNKgHa: null, appliedPKgHa: null, appliedKKgHa: null,
      activeFlags: [],
    }
    expect(renderToString(<ZoneNpkBody zone={zone} balance={empty} locale="en" />)).toContain('No flora.npk')
    expect(renderToString(<ZoneNpkBody zone={zone} balance={empty} locale="id" />)).toContain('Belum ada hasil')
  })
})
