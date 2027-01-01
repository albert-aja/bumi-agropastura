import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { DrillReadinessView } from './DrillReadiness'
import { WorkPage } from './FieldDataPages'
import type { Farm, MemberReadiness } from '../types/api'

const sampleMembers: MemberReadiness[] = [
  {
    userId: 'u1',
    displayName: 'Adi',
    sharing: true,
    badges: [
      { drillId: 'safe_spraying', lastPractisedAt: '2026-04-01T08:00:00Z' },
      { drillId: 'paddy_drying', lastPractisedAt: '2026-04-02T08:00:00Z' },
    ],
  },
  {
    userId: 'u2',
    displayName: 'Budi',
    sharing: true,
    badges: [
      { drillId: 'safe_spraying', lastPractisedAt: '2026-04-03T08:00:00Z' },
    ],
  },
  {
    userId: 'u3',
    displayName: 'Citra',
    sharing: true,
    badges: [],
  },
  {
    userId: 'u4',
    displayName: 'Dewi',
    sharing: false,
    badges: [],
  },
  {
    userId: 'u5',
    displayName: 'Eko',
    sharing: false,
    badges: [],
  },
]

describe('DrillReadinessView', () => {
  it('renders one row per member in server order with labels and dates', () => {
    const html = renderToStaticMarkup(<DrillReadinessView members={sampleMembers} locale="en" />)
    expect(html).toContain('Badges support coaching. They are not a certificate or a performance score.')
    expect(html).toContain('Safe Spraying &amp; PHI')
    expect(html).toContain('Paddy Drying')

    const idx = ['Adi', 'Budi', 'Citra', 'Dewi', 'Eko'].map((n) => html.indexOf(n))
    for (let i = 1; i < idx.length; i++) {
      expect(idx[i]).toBeGreaterThan(idx[i - 1])
    }
  })

  it('shows Not shared for non-sharers and No badges yet for empty sharers', () => {
    const enHtml = renderToStaticMarkup(<DrillReadinessView members={sampleMembers} locale="en" />)
    expect(enHtml.match(/Not shared/g)).toHaveLength(2)
    expect(enHtml).toContain('No badges yet')

    const idHtml = renderToStaticMarkup(<DrillReadinessView members={sampleMembers} locale="id" />)
    expect(idHtml.match(/Tidak dibagikan/g)).toHaveLength(2)
    expect(idHtml).toContain('Belum ada lencana')
  })

  it('reports coverage against sharing members only', () => {
    const enHtml = renderToStaticMarkup(<DrillReadinessView members={sampleMembers} locale="en" />)
    expect(enHtml).toContain('2 of 3 sharing members')

    const idHtml = renderToStaticMarkup(<DrillReadinessView members={sampleMembers} locale="id" />)
    expect(idHtml).toContain('2 dari 3 anggota yang berbagi')
  })

  it('shows empty state with no percentage when nobody shares', () => {
    const noneSharing = sampleMembers.map((m) => ({ ...m, sharing: false, badges: [] }))
    const html = renderToStaticMarkup(<DrillReadinessView members={noneSharing} locale="en" />)
    expect(html).toContain('No badges shared yet')
    expect(html).not.toMatch(/%/)
  })

  it('renders unknown drillId as Other drill / Latihan lain without raw code', () => {
    const unknown: MemberReadiness[] = [
      {
        userId: 'u9',
        displayName: 'Fajar',
        sharing: true,
        badges: [{ drillId: 'future_drill_xyz', lastPractisedAt: '2026-04-04T08:00:00Z' }],
      },
    ]
    const enHtml = renderToStaticMarkup(<DrillReadinessView members={unknown} locale="en" />)
    expect(enHtml).toContain('Other drill')
    expect(enHtml).not.toContain('future_drill_xyz')

    const idHtml = renderToStaticMarkup(<DrillReadinessView members={unknown} locale="id" />)
    expect(idHtml).toContain('Latihan lain')
  })

  it('hides Readiness tab from field operators and shows it to supervisors', () => {
    const baseFarm: Farm = {
      id: 'f1',
      organizationId: 'o1',
      code: 'F1',
      name: 'Alpha',
      timezone: 'Asia/Jakarta',
      role: 'field_operator',
      latitude: null,
      longitude: null,
      elevationM: null,
      utmSrid: null,
      provinceCode: null,
    }
    const opHtml = renderToStaticMarkup(<WorkPage farm={baseFarm} zones={[]} locale="en" />)
    expect(opHtml).not.toContain('>Readiness<')

    const supHtml = renderToStaticMarkup(<WorkPage farm={{ ...baseFarm, role: 'supervisor' }} zones={[]} locale="en" />)
    expect(supHtml).toContain('>Readiness<')
  })
})
