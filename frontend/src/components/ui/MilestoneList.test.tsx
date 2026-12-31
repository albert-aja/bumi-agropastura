import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { en } from '../../i18n/en'
import { id } from '../../i18n/id'
import type { MilestoneEstimate } from '../../types/api'
import { MilestoneList } from './MilestoneList'

const SAMPLE: MilestoneEstimate[] = [
  {
    domain: 'poultry',
    milestoneCode: 'poultry_point_of_lay',
    subjectType: 'herd',
    subjectId: 'h1',
    subjectCode: 'LYR-1',
    subjectName: 'Layer Flock',
    detailLabel: 'Layer Poultry',
    estimatedDate: '2027-01-26',
    daysRemaining: 26,
    status: 'upcoming',
    missingReason: null,
    isPlaceholder: true,
    basisSummary: '126d from placement',
  },
  {
    domain: 'aquaculture',
    milestoneCode: 'pond_target_size',
    subjectType: 'water_unit',
    subjectId: 'w1',
    subjectCode: 'POND-1',
    subjectName: 'Pond 1',
    detailLabel: 'AQ-01 · CATFISH',
    estimatedDate: null,
    daysRemaining: null,
    status: 'missing_data',
    missingReason: 'no_recent_sample',
    isPlaceholder: false,
    basisSummary: null,
  },
]

describe('MilestoneList', () => {
  it('renders dated estimates, em-dash for missing dates, placeholder tag, and missing reason in EN and ID', () => {
    const enHtml = renderToStaticMarkup(<MilestoneList milestones={SAMPLE} locale="en" showSubject layout="table" />)
    expect(enHtml).toContain('Point of lay')
    expect(enHtml).toContain('Placeholder trait')
    expect(enHtml).toContain('In 26d')
    expect(enHtml).toContain('Needs a recent weight sample')
    expect(enHtml).toContain('—')

    const idHtml = renderToStaticMarkup(<MilestoneList milestones={SAMPLE} locale="id" layout="cards" />)
    expect(idHtml).toContain('Awal bertelur')
    expect(idHtml).toContain('Parameter sementara')
    expect(idHtml).toContain('Dalam 26h')
    expect(idHtml).toContain('Perlu sampel berat terbaru')
  })

  it('has 100% EN/ID key parity for milestone.* keys', () => {
    const enKeys = Object.keys(en).filter((k) => k.startsWith('milestone.')).sort()
    const idKeys = Object.keys(id).filter((k) => k.startsWith('milestone.')).sort()
    expect(idKeys).toEqual(enKeys)
    expect(enKeys.length).toBeGreaterThanOrEqual(30)
  })
})
