import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { en } from '../i18n/en'
import { id } from '../i18n/id'
import type { CarcassAnalysis } from '../types/api'
import { CarcassYieldBody } from './ColdChainLotsCard'

const sample: CarcassAnalysis = {
  lotId: 'l1', runId: 'r1', shrunkLwKg: 480, predictedHcwKg: 268.8, predictedCcwKg: 263.424,
  predictedSaleableKg: 184.4, predictedBoneKg: 52.7, predictedTrimKg: 26.3, predictedOffalKg: 57.6,
  massBalanceDeltaKg: 15.0, actualHcwKg: 268, actualCcwKg: 260, acceptedBuyerKg: 245,
  costPerKgHcw: null, costPerKgCcw: null,
  flags: ['MASS_BALANCE_MISMATCH'], incomplete: false, missing: [], placeholder: true,
}

describe('CarcassYieldBody', () => {
  it('renders 3-way carcass yield and mismatch flag in EN and ID', () => {
    const enHtml = renderToStaticMarkup(<CarcassYieldBody farmId="f1" analysis={sample} locale="en" />)
    expect(enHtml).toContain('Mass balance mismatch')
    expect(enHtml).toContain('268.8 kg')
    expect(enHtml).toContain('245 kg')

    const idHtml = renderToStaticMarkup(<CarcassYieldBody farmId="f1" analysis={sample} locale="id" />)
    expect(idHtml).toContain('Selisih neraca massa')
    expect(idHtml).toContain('Diterima pembeli')
  })

  it('has 100% EN/ID key parity for cold.* keys', () => {
    const enKeys = Object.keys(en).filter((k) => k.startsWith('cold.')).sort()
    const idKeys = Object.keys(id).filter((k) => k.startsWith('cold.')).sort()
    expect(idKeys).toEqual(enKeys)
    expect(enKeys.length).toBeGreaterThanOrEqual(12)
  })
})
