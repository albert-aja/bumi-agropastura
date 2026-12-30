import { renderToString } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { toCsv } from '../lib/csv'
import type { ComplianceConflictItem } from '../types/api'
import { ComplianceView, complianceRowsToCsv } from './CompliancePanel'

const sampleItems: ComplianceConflictItem[] = [
  {
    id: 'c-1',
    conflictType: 'RETROACTIVE_PHI_CONFLICT',
    sourceTable: 'compliance_conflicts',
    domain: 'crop',
    status: 'active',
    targetType: 'zone',
    targetId: 'z-1',
    targetCode: 'Z-01',
    reasonCode: 'RETROACTIVE_PHI_CONFLICT',
    reasonDetail: '=CMD|\' /C calc\'!A0',
    detectedOn: '2026-12-20',
    holdUntilDate: '2027-01-05',
    resolvedAt: null,
    linkedTraceLotCode: 'LOT-CROP-1',
    linkedInvLotCode: 'INV-100',
    recordedAt: '2026-12-20T08:00:00Z',
  },
  {
    id: 'c-2',
    conflictType: 'WITHDRAWAL_HOLD_ACTIVE',
    sourceTable: 'livestock_events',
    domain: 'livestock',
    status: 'resolved',
    targetType: 'animal_group',
    targetId: 'g-1',
    targetCode: 'HERD-A',
    reasonCode: 'WITHDRAWAL_HOLD_ACTIVE',
    reasonDetail: null,
    detectedOn: '2026-11-01',
    holdUntilDate: null,
    resolvedAt: '2026-11-15T10:00:00Z',
    linkedTraceLotCode: null,
    linkedInvLotCode: null,
    recordedAt: '2026-11-01T07:00:00Z',
  },
]

const noop = () => {}

describe('CompliancePanel', () => {
  it('renders held harvest and withdrawal conflicts in English and Indonesian', () => {
    const enHtml = renderToString(
      <ComplianceView
        locale="en"
        items={sampleItems}
        total={2}
        typeFilter=""
        statusFilter=""
        fromDate=""
        toDate=""
        loading={false}
        onTypeFilter={noop}
        onStatusFilter={noop}
        onFromDate={noop}
        onToDate={noop}
        onRefresh={noop}
        onExportCsv={noop}
      />,
    )
    expect(enHtml).toContain('Compliance &amp; Hold Register')
    expect(enHtml).toContain('Z-01')
    expect(enHtml).toContain('HERD-A')
    expect(enHtml).toContain('LOT-CROP-1')
    expect(enHtml).toContain('INV-100')
    expect(enHtml).toContain('RETROACTIVE_PHI_CONFLICT')
    expect(enHtml).toContain('WITHDRAWAL_HOLD_ACTIVE')
    expect(enHtml).toContain('—')

    const idHtml = renderToString(
      <ComplianceView
        locale="id"
        items={sampleItems}
        total={2}
        typeFilter=""
        statusFilter=""
        fromDate=""
        toDate=""
        loading={false}
        onTypeFilter={noop}
        onStatusFilter={noop}
        onFromDate={noop}
        onToDate={noop}
        onRefresh={noop}
        onExportCsv={noop}
      />,
    )
    expect(idHtml).toContain('Register Kepatuhan &amp; Penahanan')
    expect(idHtml).toContain('Konflik PHI retroaktif')
    expect(idHtml).toContain('Penahanan masa henti')
  })

  it('escapes CSV export cells and neutralizes formula injection', () => {
    const csv = toCsv(complianceRowsToCsv(sampleItems))
    // Leading '=' in reasonDetail must be prefixed with single quote and quotes doubled
    expect(csv).toContain('"\'=CMD|\' /C calc\'!A0"')
    expect(csv).toContain('"LOT-CROP-1"')
    expect(csv).toContain('"HERD-A"')
  })
})
