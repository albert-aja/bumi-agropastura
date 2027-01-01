import { renderToString } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { en } from '../../i18n/en'
import { id } from '../../i18n/id'
import { presetRows, SETUP_PRESETS, type PresetId } from '../../lib/presets'
import type { Role } from '../../types/api'
import type { OrgModuleConfig } from '../../types/api'
import { PresetView } from './PresetSection'

const modules: OrgModuleConfig[] = ['crop_plantation', 'livestock', 'inventory', 'field_ops', 'aquaculture'].map((moduleKey) => ({
  moduleKey, enabled: moduleKey === 'inventory', defaultEnabled: true, updatedAt: null, updatedBy: null,
}))

const render = (orgRole: Role, presetId: PresetId | null, current: OrgModuleConfig[] | null = modules, locale: 'en' | 'id' = 'en') =>
  renderToString(
    <PresetView
      locale={locale} orgRole={orgRole} presetId={presetId} modules={current} confirming={false} saving={false} error=""
      onSelect={() => {}} onReview={() => {}} onConfirm={() => {}} onCancel={() => {}}
    />,
  )

describe('setup presets', () => {
  it('suggests the modules of each template', () => {
    expect(SETUP_PRESETS.map((p) => [p.id, [...p.modules]])).toEqual([
      ['palm_cattle', ['crop_plantation', 'livestock', 'inventory', 'field_ops']],
      ['aquaculture', ['aquaculture', 'inventory']],
      ['horticulture', ['crop_plantation', 'horticulture_hydroponics', 'inventory']],
    ])
  })
  it('keeps an unreadable switch unknown instead of off', () => {
    expect(presetRows('aquaculture', null).map((r) => r.current)).toEqual([null, null])
    expect(presetRows('aquaculture', modules).map((r) => r.current)).toEqual([false, true])
  })
  for (const locale of ['en', 'id'] as const) {
    it(`renders every template without raw keys (${locale})`, () => {
      for (const p of SETUP_PRESETS) expect(render('owner', p.id, modules, locale)).not.toMatch(/preset\.|modules\./)
    })
  }
  it('offers apply to an owner only', () => {
    expect(render('owner', 'palm_cattle')).toContain('Review changes')
    expect(render('owner', 'palm_cattle')).toContain('water_balance@1')
    const manager = render('manager', 'palm_cattle')
    expect(manager).not.toContain('Review changes')
    expect(manager).toContain('Only an owner')
  })
  it('offers no apply before a template is picked or when states are unknown', () => {
    expect(render('owner', null)).not.toContain('Review changes')
    expect(render('owner', 'palm_cattle', null)).not.toContain('Review changes')
  })
  it('keeps EN and ID preset keys in step', () => {
    const keys = (d: object) => Object.keys(d).filter((k) => k.startsWith('preset.')).sort()
    expect(keys(en).length).toBeGreaterThan(0)
    expect(keys(id)).toEqual(keys(en))
  })
})
