import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it, vi } from 'vitest'
import type { OrgProfileSummary } from '../types/api'
import { ProfilesView } from './ProfilesPanel'

const sampleProfiles: OrgProfileSummary[] = [
  {
    profileId: 'p1',
    domain: 'species',
    code: 'CATTLE_BEEF',
    name: 'Beef Cattle',
    source: 'global',
    speciesKey: 'cattle',
    purpose: 'meat',
    latestVersionId: 'v1',
    latestVersionNo: 2,
    notes: 'PLACEHOLDER pending veterinary review',
    createdAt: '2026-12-28T00:00:00Z',
    params: { gestationDays: 283, oestrousCycleDays: 21 },
    hasOrgCopy: false,
  },
  {
    profileId: 'p2',
    domain: 'species',
    code: 'GOAT',
    name: 'Estate Goat',
    source: 'org',
    speciesKey: 'goat',
    purpose: 'meat',
    latestVersionId: 'v2',
    latestVersionNo: 1,
    notes: 'Verified by vet',
    createdAt: '2026-12-28T01:00:00Z',
    params: { gestationDays: 150, oestrousCycleDays: 21 },
    hasOrgCopy: false,
  },
]

describe('ProfilesView', () => {
  it('renders domain tabs, global vs org badges, placeholder badge, and actions in EN and ID', () => {
    const enHtml = renderToStaticMarkup(
      <ProfilesView
        organizationName="Bumi Estate"
        domain="species"
        profiles={sampleProfiles}
        locale="en"
        onDomain={vi.fn()}
        onCopy={vi.fn()}
        onPublish={vi.fn()}
      />,
    )
    expect(enHtml).toContain('Crops')
    expect(enHtml).toContain('Soils')
    expect(enHtml).toContain('Livestock species')
    expect(enHtml).toContain('Global')
    expect(enHtml).toContain('Organization')
    expect(enHtml).toContain('Placeholder')
    expect(enHtml).toContain('Customize for organization')
    expect(enHtml).toContain('Publish new version')
    expect(enHtml).not.toContain('profiles.')

    const idHtml = renderToStaticMarkup(
      <ProfilesView
        organizationName="Bumi Estate"
        domain="species"
        profiles={sampleProfiles}
        locale="id"
        onDomain={vi.fn()}
        onCopy={vi.fn()}
        onPublish={vi.fn()}
      />,
    )
    expect(idHtml).toContain('Profil biologis')
    expect(idHtml).toContain('Sesuaikan untuk organisasi')
    expect(idHtml).toContain('Terbitkan versi baru')
    expect(idHtml).not.toContain('profiles.')
  })

  it('shows Aquaculture tab only when gated on and renders — for missing aqua params', () => {
    const withoutAqua = renderToStaticMarkup(
      <ProfilesView
        organizationName="Bumi Estate"
        domain="crop"
        profiles={[]}
        showAquaTab={false}
        locale="en"
        onDomain={vi.fn()}
        onCopy={vi.fn()}
        onPublish={vi.fn()}
      />,
    )
    expect(withoutAqua).not.toContain('>Aquaculture</button>')

    const withAqua = renderToStaticMarkup(
      <ProfilesView
        organizationName="Bumi Estate"
        domain="aqua"
        profiles={[]}
        showAquaTab
        aquaProfiles={[{
          id: 'aq1',
          organizationId: 'o1',
          code: 'TILAPIA',
          name: 'Nile Tilapia',
          commodityGroup: 'fish',
          usesFeed: true,
          versionId: 'v1',
          versionNo: 1,
          effectiveFrom: '2027-01-01',
          tempMinC: 25,
          tempMaxC: null,
          doMinMgL: null,
          phMin: null,
          phMax: null,
          salinityMinPsu: null,
          salinityMaxPsu: null,
          nh3MaxMgL: null,
          stockingUnit: null,
          maxStockingDensity: null,
          targetFcr: null,
          expectedMoistureLossPct: null,
        }]}
        locale="en"
        onDomain={vi.fn()}
        onCopy={vi.fn()}
        onPublish={vi.fn()}
      />,
    )
    expect(withAqua).toContain('Aquaculture')
    expect(withAqua).toContain('Nile Tilapia')
    expect(withAqua).toContain('T 25–— °C · DO ≥ — mg/L · FCR —')
  })
})
