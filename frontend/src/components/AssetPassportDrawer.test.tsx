import { describe, expect, it } from 'vitest'
import { renderToStaticMarkup } from 'react-dom/server'
import { AssetPassportBody } from './AssetPassportDrawer'
import type { AssetPassport } from '../types/api'

const basePassport: AssetPassport = {
  assetType: 'zone',
  assetId: '00000000-0000-0000-0000-000000000001',
  farmId: '00000000-0000-0000-0000-000000000002',
  code: 'Z-01',
  name: 'North Block Zone',
  status: 'active',
  activeProfileName: 'Oil Palm',
  isPlaceholder: false,
  farmLocalTime: '2026-12-30T10:00:00+07:00',
  lineage: [
    { nodeType: 'farm', id: 'f1', code: null, name: 'Estate Alpha', relation: 'parent' },
    { nodeType: 'zone', id: 'z1', code: 'Z-01', name: 'North Block Zone', relation: 'self' },
  ],
  recentEvents: [],
  growthCurve: [],
  activeHolds: [],
  costRollup: null,
  linkedLots: [],
}

describe('AssetPassportBody', () => {
  it('renders clear badge, em-dash for empty curve, and hides cost card when null (EN)', () => {
    const html = renderToStaticMarkup(<AssetPassportBody passport={basePassport} locale="en" />)
    expect(html).toContain('Z-01')
    expect(html).toContain('Clear')
    expect(html).toContain('—')
    expect(html).not.toContain('Accumulated Cost Rollup')
  })

  it('renders active holds banner and Indonesian labels (ID)', () => {
    const withHold: AssetPassport = {
      ...basePassport,
      activeHolds: [
        {
          reasonCode: 'PHI_HOLD',
          labelKey: 'passport.hold.phi',
          source: 'crop_treatments',
          holdUntil: '2027-01-05',
          detail: 'Herbicide A',
        },
      ],
    }
    const html = renderToStaticMarkup(<AssetPassportBody passport={withHold} locale="id" />)
    expect(html).toContain('1 penahanan aktif')
    expect(html).toContain('Masa tunggu panen (PHI)')
    expect(html).toContain('Herbicide A')
  })

  it('renders active care plan banner and vet instructions when activeCareCases is non-empty', () => {
    const withCare: AssetPassport = {
      ...basePassport,
      assetType: 'animal',
      code: 'TAG-CARE-01',
      activeCareCases: [
        {
          caseId: '00000000-0000-0000-0000-000000000011',
          conditionName: 'Mastitis',
          severity: 'critical',
          status: 'active',
          isolationRequired: true,
          careInstructions: 'Apply vet ointment twice daily.',
          openedOn: '2026-12-29',
          withdrawalUntilDate: '2027-01-05',
          workOrderId: null,
          workOrderStatus: null,
        },
      ],
    }
    const html = renderToStaticMarkup(<AssetPassportBody passport={withCare} locale="en" />)
    expect(html).toContain('Active Care Plan')
    expect(html).toContain('Under Care / Sick')
    expect(html).toContain('Mastitis')
    expect(html).toContain('Isolation required')
    expect(html).toContain('Apply vet ointment twice daily.')
  })

  it('renders cost rollup and trace button when costRollup is present', () => {
    const withCost: AssetPassport = {
      ...basePassport,
      costRollup: {
        runId: '00000000-0000-0000-0000-000000000099',
        unitCostPerKg: 12500,
        totalCost: 2500000,
        breakevenPricePerKg: 14000,
        currency: 'IDR',
        periodEnd: '2026-12-29',
      },
    }
    const html = renderToStaticMarkup(<AssetPassportBody passport={withCost} locale="en" />)
    expect(html).toContain('Accumulated Cost Rollup')
    expect(html).toContain('View trace')
  })

  it('renders harvest and milestone estimates card when milestones are present', () => {
    const withMilestones: AssetPassport = {
      ...basePassport,
      milestones: [
        {
          domain: 'crop',
          milestoneCode: 'crop_harvest',
          subjectType: 'zone',
          subjectId: 'z1',
          subjectCode: 'Z-01',
          subjectName: 'North Block Zone',
          detailLabel: 'Corn',
          estimatedDate: '2027-01-12',
          daysRemaining: 13,
          status: 'upcoming',
          missingReason: null,
          isPlaceholder: true,
          basisSummary: '195 °C·d left @ 15.0 °C·d/d',
        },
      ],
    }
    const html = renderToStaticMarkup(<AssetPassportBody passport={withMilestones} locale="en" />)
    expect(html).toContain('Harvest &amp; Milestone Estimates')
    expect(html).toContain('Crop harvest')
    expect(html).toContain('Placeholder trait')
  })
})

