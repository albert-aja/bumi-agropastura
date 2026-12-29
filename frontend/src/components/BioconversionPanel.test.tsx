import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { BatchTable, QaHoldNotice, fmtNum } from './BioconversionPanel'
import type { BioconversionBatch } from '../types/api'

const sampleBatch: BioconversionBatch = {
  id: 'b-1',
  farmId: 'farm-1',
  substrateUnitId: 'u-1',
  unitCode: 'BSF-RACK-01',
  unitName: 'BSF Rack 1',
  profileVersionId: 'pv-1',
  profileCode: 'BSF_MAGGOT',
  profileName: 'Magot BSF / Black Soldier Fly',
  category: 'insect_protein',
  trackingUnit: 'tray',
  harvestMode: 'terminal',
  primaryOutputType: 'fresh_larvae',
  byproductOutputTypes: ['frass'],
  batchCode: 'BC-BSF-01',
  startedOn: '2026-12-20',
  status: 'active',
  substrateInputKg: null,
  totalSubstrateInputKg: null,
  primaryHarvestKg: 10,
  byproductHarvestKg: 15,
  conversionRatio: null,
  substrateSourceNotes: null,
  unitCount: 10,
  notes: null,
  createdAt: '2026-12-20T00:00:00Z',
}

describe('BioconversionPanel', () => {
  it('renders em-dash for null numbers and never coerces to zero', () => {
    expect(fmtNum(null)).toBe('—')
    expect(fmtNum(undefined)).toBe('—')
    expect(fmtNum(0.25, 3)).toBe('0.250')
  })

  it('renders QA_HOLD notice in EN and ID', () => {
    const enHtml = renderToStaticMarkup(<QaHoldNotice locale="en" />)
    expect(enHtml).toContain('QA_HOLD')
    const idHtml = renderToStaticMarkup(<QaHoldNotice locale="id" />)
    expect(idHtml).toContain('QA_HOLD')
  })

  it('renders batch row with em-dash for null substrate input and conversion ratio', () => {
    const html = renderToStaticMarkup(<BatchTable batches={[sampleBatch]} locale="en" />)
    expect(html).toContain('BC-BSF-01')
    expect(html).toContain('BSF_MAGGOT')
    expect(html).toContain('10.00')
    expect(html).toContain('15.00')
    expect((html.match(/—/g) ?? []).length).toBe(2)
  })
})
