import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { en } from '../i18n/en'
import { id } from '../i18n/id'
import type { HydroSolutionAdvice } from '../types/api'
import { HydroSolutionBody } from './HydroSolutionCard'

const advice: HydroSolutionAdvice = {
  cycleId: 'c1', runId: 'r1', ec25MsCm: 2.6, targetEcMid: 1.8,
  stockAMl: null, stockBMl: null, drainReplaceL: 33.33,
  dilutionMethod: 'drain_and_replace_constant_volume', phDirection: 'ph_down',
  daysSinceFlush: 15, flushIntervalDays: 14,
  flags: ['HYDRO_EC_HIGH', 'HYDRO_PH_OUT_OF_BAND', 'HYDRO_RESERVOIR_FLUSH_DUE'],
  incomplete: false, missing: [], placeholder: true,
}

describe('HydroSolutionBody', () => {
  it('renders drain-and-replace constant-volume dilution and pH direction in EN and ID', () => {
    const enHtml = renderToStaticMarkup(<HydroSolutionBody farmId="f1" advice={advice} locale="en" />)
    expect(enHtml).toContain('Drain &amp; replace (constant volume)')
    expect(enHtml).toContain('33.33 L')
    expect(enHtml).toContain('Lower pH (dose manually after titration)')

    const idHtml = renderToStaticMarkup(<HydroSolutionBody farmId="f1" advice={advice} locale="id" />)
    expect(idHtml).toContain('Kuras &amp; ganti (volume konstan)')
    expect(idHtml).toContain('Turunkan pH (takar manual setelah titrasi)')
  })

  it('has 100% EN/ID key parity for hydro.* keys', () => {
    const enKeys = Object.keys(en).filter((k) => k.startsWith('hydro.')).sort()
    const idKeys = Object.keys(id).filter((k) => k.startsWith('hydro.')).sort()
    expect(idKeys).toEqual(enKeys)
    expect(enKeys.length).toBeGreaterThanOrEqual(16)
  })
})
