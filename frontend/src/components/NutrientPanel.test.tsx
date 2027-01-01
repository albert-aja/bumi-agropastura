import { describe, expect, it, vi } from 'vitest'
import { renderToString } from 'react-dom/server'
import { NUTRIENT, policyInitial } from '../lib/nutrients'
import type { BlockBalance, FertPolicy, NutrientEntry, PlanCoverage } from '../types/api'

vi.mock('../api/client', () => ({ api: {} }))
const { default: ApiForm } = await import('./ApiForm')
const { default: NutrientPanel, BalanceTable, EntryTable, PlanTable, PolicyNotice } = await import('./NutrientPanel')

const zero = { n: 0, p: 0, k: 0 }
const name = (id: string) => (id === 'b' ? 'B1 · North' : id)

const balance: BlockBalance = {
  blockId: 'b', asOf: '2026-12-26', status: 'NO_BASELINE', baselineDate: null, baseline: null,
  homemade: { n: 1.1813, p: 3.625, k: 1.125 }, nitrogenLostKg: 0.5062, purchased: zero, removed: zero, closing: null,
}
const plan: PlanCoverage = {
  id: 'p', blockId: 'b', season: '2027 A', startsOn: '2027-01-01', endsOn: '2027-04-30', status: 'active',
  planned: { n: 20, p: 10, k: 10 }, supplied: { n: 5, p: 10, k: 10 }, held: { n: 2.5, p: 0, k: 0 },
  shortfall: { n: 12.5, p: 0, k: 0 }, covered: false,
}
const policy: FertPolicy = {
  id: null, version: null, effectiveFrom: null, minDaysSolid: 21, minDaysLiquid: 14, maxTemperatureC: 40,
  maxMoisturePct: 50, maxCnRatio: 25, nLossPctSolid: 30, nLossPctLiquid: 15, reviewerName: null, reviewedOn: null,
  note: null, isDefault: true, reviewed: false,
}

describe('nutrient screens', () => {
  it('renders every form with translated labels in both languages', () => {
    for (const locale of ['en', 'id'] as const) {
      for (const [key, spec] of Object.entries(NUTRIENT)) {
        const h = renderToString(<ApiForm prefix="nutrient.field" fields={spec.fields} locale={locale} onSubmit={async () => {}} />)
        expect(h, key).not.toMatch(/nutrient\.|opt\./)
      }
      const farm = { id: 'f', name: 'Farm', role: 'manager' as const, organizationId: 'o', code: 'F', timezone: 'UTC',
        latitude: null, longitude: null, elevationM: null, utmSrid: null, provinceCode: null }
      expect(renderToString(<NutrientPanel farm={farm} blocks={[]} locale={locale} reload={0} />)).not.toMatch(/nutrient\./)
    }
  })
  it('says there is no baseline instead of showing a zero closing', () => {
    const en = renderToString(<BalanceTable rows={[balance]} blockName={name} locale="en" />)
    expect(en).toContain('No soil baseline')
    expect(en).toContain('B1 · North')
    expect(renderToString(<BalanceTable rows={[balance]} blockName={name} locale="id" />)).toContain('Belum ada data awal tanah')
  })
  it('shows the shortfall in words and numbers', () => {
    const h = renderToString(<PlanTable rows={[plan]} blockName={name} locale="id" />)
    expect(h).toContain('12,5')
    expect(h).toContain('Kurang')
    expect(h).not.toContain('Batalkan')
  })
  it('offers cancel only when the caller allows it, and never for a cancelled plan', () => {
    const cancel = vi.fn()
    expect(renderToString(<PlanTable rows={[plan]} blockName={name} locale="en" onCancel={cancel} />)).toContain('Cancel plan')
    const gone = renderToString(
      <PlanTable rows={[{ ...plan, status: 'cancelled' }]} blockName={name} locale="en" onCancel={cancel} />)
    expect(gone).toContain('Cancelled')
    expect(gone).not.toContain('Cancel plan')
    expect(gone).not.toContain('Short')
  })
  it('warns until the policy is reviewed', () => {
    expect(renderToString(<PolicyNotice policy={policy} locale="en" />)).toContain('starting values')
    expect(renderToString(<PolicyNotice policy={{ ...policy, reviewed: true }} locale="en" />)).toBe('')
  })
  it('starts a new policy from the current values, effective today', () => {
    expect(policyInitial(policy, '2026-12-26')).toMatchObject({ effectiveFrom: '2026-12-26', minDaysSolid: '21', nLossPctSolid: '30' })
    expect(policyInitial(policy, '2026-12-26')).not.toHaveProperty('reviewerName')
  })
  it('offers confirm Element/Oxide buttons only for unconfirmed live entries when writable', () => {
    const base: NutrientEntry = {
      id: 'e1', blockId: 'b', kind: 'purchased_input', entryDate: '2026-12-26',
      nKg: 10, pKg: 5, kKg: 5, note: 'old bag', voided: false, pkUnit: null,
    }
    const en = renderToString(<EntryTable rows={[base]} blockName={name} locale="en" canWrite
      onConfirmUnit={() => {}} onVoid={() => {}} />)
    expect(en).toContain('Confirm Element')
    expect(en).toContain('Confirm Oxide')
    const confirmed = renderToString(<EntryTable rows={[{ ...base, pkUnit: 'oxide' }]} blockName={name}
      locale="en" canWrite onConfirmUnit={() => {}} onVoid={() => {}} />)
    expect(confirmed).not.toContain('Confirm Element')
    const voided = renderToString(<EntryTable rows={[{ ...base, voided: true }]} blockName={name}
      locale="en" canWrite onConfirmUnit={() => {}} onVoid={() => {}} />)
    expect(voided).not.toContain('Confirm Element')
    const readOnly = renderToString(<EntryTable rows={[base]} blockName={name} locale="en" canWrite={false}
      onConfirmUnit={() => {}} onVoid={() => {}} />)
    expect(readOnly).not.toContain('Confirm Element')
  })

  it('shows targeted zone label or whole-block fallback on entries', () => {
    const base: NutrientEntry = {
      id: 'e2', blockId: 'b', kind: 'purchased_input', entryDate: '2026-12-26',
      nKg: 10, pKg: 5, kKg: 5, note: null, voided: false, pkUnit: 'oxide',
    }
    const whole = renderToString(<EntryTable rows={[base]} blockName={name} locale="en" canWrite={false}
      onConfirmUnit={() => {}} onVoid={() => {}} />)
    expect(whole).toContain('Whole block')
    const wholeId = renderToString(<EntryTable rows={[base]} blockName={name} locale="id" canWrite={false}
      onConfirmUnit={() => {}} onVoid={() => {}} />)
    expect(wholeId).toContain('Seluruh blok')
    const targeted = renderToString(
      <EntryTable rows={[{ ...base, zoneId: 'z1' }]} blockName={name}
        zoneName={(id) => (id === 'z1' ? 'Z1 · East' : id)} locale="en" canWrite={false}
        onConfirmUnit={() => {}} onVoid={() => {}} />)
    expect(targeted).toContain('Z1 · East')
  })

  it('shows source badges and placeholder disclaimers for auto-fed entries in EN and ID', () => {
    const stock: NutrientEntry = {
      id: 'e3', blockId: 'b', kind: 'purchased_input', entryDate: '2026-12-26',
      nKg: 15, pKg: 6.546, kKg: 12.4515, note: 'Auto · Stock: NPK 15-15-15',
      voided: false, pkUnit: 'element', sourceType: 'inventory_issue', sourceId: 'l1',
      isPlaceholder: false, autoFed: true,
    }
    const harvest: NutrientEntry = {
      id: 'e4', blockId: 'b', kind: 'crop_removal', entryDate: '2026-12-26',
      nKg: 2.94, pKg: 0.44, kKg: 3.71, note: 'Auto · Harvest: OIL_PALM',
      voided: false, pkUnit: 'element', sourceType: 'palm_harvest', sourceId: 'h1',
      isPlaceholder: true, autoFed: true,
    }
    const manual: NutrientEntry = {
      id: 'e5', blockId: 'b', kind: 'soil_baseline', entryDate: '2026-12-01',
      nKg: 50, pKg: 10, kKg: 30, note: null, voided: false, pkUnit: 'element',
    }
    const en = renderToString(<EntryTable rows={[stock, harvest, manual]} blockName={name} locale="en" canWrite={false}
      onConfirmUnit={() => {}} onVoid={() => {}} />)
    expect(en).toContain('Auto · Stock')
    expect(en).toContain('Auto · Harvest')
    expect(en).toContain('Manual')
    expect(en).toContain('Placeholder')
    expect(en).toContain('placeholder coefficients pending agronomy review')

    const id = renderToString(<EntryTable rows={[stock, harvest, manual]} blockName={name} locale="id" canWrite={false}
      onConfirmUnit={() => {}} onVoid={() => {}} />)
    expect(id).toContain('Oto · Stok')
    expect(id).toContain('Oto · Panen')
    expect(id).toContain('Manual')
    expect(id).toContain('Nilai awal')
    expect(id).toContain('koefisien awal menunggu tinjauan agronom')
  })
})
