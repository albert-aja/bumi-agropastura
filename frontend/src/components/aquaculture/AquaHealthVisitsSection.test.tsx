import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import type { AquaCohort, AquaHealthVisit } from '../../types/api'
import { AquaHealthVisitsTable } from './AquaHealthVisitsSection'

const cohort: AquaCohort = {
  id: 'c1',
  code: 'COH-01',
  waterUnitId: 'u1',
  waterUnitCode: 'P-01',
  unitType: 'earthen_pond',
  profileCode: 'TILAPIA',
  profileVersionId: 'pv1',
  profileVersionNo: 1,
  commodityGroup: 'finfish',
  usesFeed: true,
  status: 'active',
  cultureMode: 'monoculture',
  subSlotKey: 'main',
  startDate: '2026-10-01',
  endDate: null,
  initialCount: 1000,
  initialBiomassKg: 250,
  originLotId: null,
  withdrawalUntilDate: '2026-12-20',
  withdrawalActive: true,
  densityStatus: 'ok',
  stockingDensity: 5,
  maxStockingDensity: 10,
  plannedHarvestOn: null, stockingUnit: 'kg/m3',
}

const visits: AquaHealthVisit[] = [
  {
    id: 'v1',
    waterUnitId: 'u1',
    cohortId: 'c1',
    visitedAt: '2026-12-13T08:00:00Z',
    visitorName: 'Dr. Budi',
    visitType: 'treatment_followup',
    observations: 'Reduced appetite observed',
    nonDiagnosticNotes: 'Non-diagnostic observation only',
    recommendedActions: 'Monitor DO levels',
    treatmentWithdrawalDays: 7,
    recordedBy: 'u-op',
    createdAt: '2026-12-13T08:05:00Z',
  },
  {
    id: 'v2',
    waterUnitId: 'u1',
    cohortId: null,
    visitedAt: '2026-12-10T09:00:00Z',
    visitorName: 'Field Tech',
    visitType: 'routine_check',
    observations: null,
    nonDiagnosticNotes: null,
    recommendedActions: null,
    treatmentWithdrawalDays: null,
    recordedBy: 'u-op',
    createdAt: '2026-12-10T09:05:00Z',
  },
]

describe('AquaHealthVisitsSection', () => {
  it('renders visits and em dashes for missing fields in EN and ID', () => {
    const en = renderToString(<AquaHealthVisitsTable visits={visits} cohorts={[cohort]} locale="en" />).replace(/<!-- -->/g, '')
    expect(en).toContain('Dr. Budi')
    expect(en).toContain('Treatment follow-up')
    expect(en).toContain('COH-01')
    expect(en).toContain('Non-diagnostic observation only')
    expect(en).toContain('—')

    const id = renderToString(<AquaHealthVisitsTable visits={visits} cohorts={[cohort]} locale="id" />).replace(/<!-- -->/g, '')
    expect(id).toContain('Tindak lanjut perawatan')
    expect(id).toContain('Pemeriksaan rutin')
  })

  it('renders empty state when no visits recorded', () => {
    const html = renderToString(<AquaHealthVisitsTable visits={[]} cohorts={[]} locale="en" />).replace(/<!-- -->/g, '')
    expect(html).toContain('No health visits recorded for this water unit.')
  })
})
