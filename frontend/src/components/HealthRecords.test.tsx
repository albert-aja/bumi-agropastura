import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { AuditEvidencePack, PestScoutingRecord, VetVisit } from '../types/api'
import { ScoutingAuditView } from './HealthScoutingSection'
import { VetVisitsView } from './VetVisitsSection'

const scouting: PestScoutingRecord[] = [
  {
    id: 's1', blockId: 'b1', blockCode: 'B1', zoneId: 'z1', zoneCode: 'Z1',
    scoutedDate: '2026-12-26', scoutedAt: '2026-12-26T08:00:00Z',
    category: 'pest', agentName: 'Bagworm', severity: 'high',
    affectedPct: 12.5, sampleCount: 20, observedSigns: 'Leaf damage',
    advisoryAction: 'Review with agronomist', correctsId: null, createdAt: '2026-12-26T08:00:00Z',
  },
]

const pack: AuditEvidencePack = {
  from: '2026-12-01', to: '2026-12-26',
  advisoryDisclaimer: 'Advisory only', currency: 'IDR',
  scoutingCount: 1, cropTreatmentCount: 1, livestockTreatmentCount: 0,
  phiConflictCount: 0, vetVisitCount: 1, quarantineCount: 1,
  knownVetCostIdr: 0, unpricedVetVisitCount: 1, vetCostIncomplete: true,
  scoutingRecords: scouting,
  treatments: [
    {
      id: 't1', domain: 'crop', appliedDate: '2026-12-25', targetCode: 'Z1',
      productName: 'Bio Spray', invLotCode: 'LOT-CHEM-01', invLedgerId: 'led1',
      quantityUsed: 5, uomCode: 'L', intervalDays: 7, safeAfterDate: '2027-01-01', notes: null,
    },
  ],
  complianceConflicts: [],
  vetVisits: [],
  quarantineItems: [],
}

const visits: VetVisit[] = [
  {
    id: 'v1', groupId: 'h1', groupCode: 'H1', animalId: null,
    visitDate: '2026-12-26', observedAt: '2026-12-26T09:00:00Z',
    vetName: 'Dr. Budi', vetLicense: 'VET-01', reason: 'Checkup',
    observedSigns: null, advisoryNote: 'Monitor intake', followUpDate: null,
    visitCostIdr: null, currency: 'IDR', invLotId: 'l1', invLotCode: 'LOT-MED-01',
    invLedgerId: null, withdrawalDays: 5, correctsId: null, createdAt: '2026-12-26T09:00:00Z',
  },
]

describe('H2 Slice 5 health views', () => {
  it('renders scouting & audit evidence pack with advisory disclaimer and stock lot in EN/ID', () => {
    for (const locale of ['en', 'id'] as const) {
      const html = renderToStaticMarkup(<ScoutingAuditView locale={locale} records={scouting} pack={pack} canVoid />)
      expect(html).toContain('Bagworm')
      expect(html).toContain('LOT-CHEM-01')
      expect(html).toContain(locale === 'id' ? 'tidak mendiagnosis' : 'does not diagnose')
      expect(html).not.toMatch(/health\.(advisoryDisclaimer|scoutingEmpty|auditTitle|cat\.|sev\.)/)
    }
  })

  it('renders vet visits with incomplete cost badge and stock lot in EN/ID', () => {
    for (const locale of ['en', 'id'] as const) {
      const html = renderToStaticMarkup(<VetVisitsView locale={locale} rows={visits} canManage />)
      expect(html).toContain('Dr. Budi')
      expect(html).toContain('LOT-MED-01')
      expect(html).toContain(locale === 'id' ? 'Belum lengkap' : 'Incomplete')
      expect(html).not.toMatch(/health\.(advisoryDisclaimer|vetEmpty|incomplete)/)
    }
  })
})
