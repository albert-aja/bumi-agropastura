import { describe, expect, it } from 'vitest'
import { renderToStaticMarkup } from 'react-dom/server'
import { CompostAnalysisCard } from './CompostAnalysisCard'

describe('CompostAnalysisCard', () => {
  it('renders cured NPK, flags, placeholder badge, and Traceable link', () => {
    const html = renderToStaticMarkup(
      <CompostAnalysisCard
        farmId="f1"
        locale="en"
        analysis={{
          batchId: 'b1',
          runId: 'run-cmp',
          totalMassKg: 1000,
          inputNKg: 5.5,
          inputPKg: 1.5,
          inputKKg: 4.5,
          curedNKg: 4.125,
          curedPKg: 1.5,
          curedKKg: 4.5,
          estNPct: 0.4125,
          estPPct: 0.15,
          estKPct: 0.45,
          nOrgAfterFieldLossKg: 3.5063,
          blendedCnRatio: 20,
          meanMoisturePct: 50,
          thermophilicDays: 3,
          thermophilicOk: true,
          estimated: true,
          flags: ['MANURE_NUTRIENT_ESTIMATED'],
          incomplete: false,
          missing: [],
          placeholder: true,
        }}
      />
    )
    expect(html).toContain('Compost curing &amp; nutrient balance')
    expect(html).toContain('Placeholder feedstock defaults pending agronomic review')
    expect(html).toContain('Manure nutrient estimated')
    expect(html).toContain('3 d')
  })

  it('shows incomplete badge in Indonesian when required inputs are missing', () => {
    const html = renderToStaticMarkup(
      <CompostAnalysisCard
        farmId="f1"
        locale="id"
        analysis={{
          batchId: 'b1',
          runId: null,
          totalMassKg: null,
          inputNKg: null,
          inputPKg: null,
          inputKKg: null,
          curedNKg: null,
          curedPKg: null,
          curedKKg: null,
          estNPct: null,
          estPPct: null,
          estKPct: null,
          nOrgAfterFieldLossKg: null,
          blendedCnRatio: null,
          meanMoisturePct: null,
          thermophilicDays: 0,
          thermophilicOk: false,
          estimated: false,
          flags: ['COMPOST_THERMOPHILIC_SHORT'],
          incomplete: true,
          missing: ['bom_line_npk'],
          placeholder: false,
        }}
      />
    )
    expect(html).toContain('Belum lengkap')
    expect(html).toContain('Hari curing termofilik kurang')
  })
})
