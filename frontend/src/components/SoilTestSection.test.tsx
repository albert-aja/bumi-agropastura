import { describe, expect, it, vi } from 'vitest'
import { renderToString } from 'react-dom/server'
import type { Farm, ZoneSummary } from '../types/api'

vi.mock('../api/client', () => ({ api: {} }))
const { default: SoilTestSection, canAddSoilTest } = await import('./SoilTestSection')

const farm = (role: Farm['role']) => ({ id: 'f', role }) as Farm
const zones = [{ id: 'z1', farmId: 'f', code: 'A1', name: 'North' }] as ZoneSummary[]

describe('SoilTestSection', () => {
  it('lets agronomists and supervisors and above add a soil test', () => {
    for (const role of ['agronomist', 'supervisor', 'manager', 'owner'] as const) expect(canAddSoilTest(role)).toBe(true)
    for (const role of ['field_operator', 'vet'] as const) expect(canAddSoilTest(role)).toBe(false)
  })

  it('shows the soil test form in both languages', () => {
    for (const locale of ['en', 'id'] as const) {
      const html = renderToString(<SoilTestSection farm={farm('agronomist')} zones={zones} locale={locale} onSaved={() => {}} />)
      expect(html).toContain('A1 · North')
      expect(html).not.toMatch(/setup\.|opt\./)
    }
  })

  it('shows nothing to a field operator', () => {
    expect(renderToString(<SoilTestSection farm={farm('field_operator')} zones={zones} locale="en" onSaved={() => {}} />)).toBe('')
  })
})
