import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it, vi } from 'vitest'
import { MODULE_KEYS } from '../lib/menuRegistry'
import type { OrgModuleConfig } from '../types/api'
import { ModulesView } from './ModulesPanel'

const sampleModules: OrgModuleConfig[] = MODULE_KEYS.map((key) => ({
  moduleKey: key,
  enabled: !['post_production', 'commerce_b2b', 'aquaculture'].includes(key),
  defaultEnabled: !['post_production', 'commerce_b2b', 'aquaculture'].includes(key),
  updatedAt: key === 'aquaculture' ? '2026-12-28T01:00:00Z' : null,
  updatedBy: key === 'aquaculture' ? 'b0000000-0000-0000-0000-000000000001' : null,
}))

describe('ModulesView', () => {
  it('renders all 11 active modules in EN and ID with no advisory-only badges', () => {
    const enHtml = renderToStaticMarkup(
      <ModulesView
        organizationName="Bumi Estate"
        modules={sampleModules}
        locale="en"
        onRequestToggle={vi.fn()}
        onConfirmDisable={vi.fn()}
        onCancelDisable={vi.fn()}
      />,
    )
    expect(enHtml).toContain('Bumi Estate')
    expect(enHtml).toContain('Oil palm &amp; crops')
    expect(enHtml).toContain('Aquaculture')
    expect(enHtml).not.toContain('Advisory only')
    expect(enHtml).not.toContain('does not restrict routes yet')
    expect(enHtml).toContain('—')
    expect(enHtml).not.toContain('modules.name.')

    const idHtml = renderToStaticMarkup(
      <ModulesView
        organizationName="Bumi Estate"
        modules={sampleModules}
        locale="id"
        onRequestToggle={vi.fn()}
        onConfirmDisable={vi.fn()}
        onCancelDisable={vi.fn()}
      />,
    )
    expect(idHtml).toContain('Kelapa sawit &amp; tanaman')
    expect(idHtml).toContain('Akuakultur')
    expect(idHtml).not.toContain('Hanya informasi')
    expect(idHtml).not.toContain('belum membatasi rute')
    expect(idHtml).not.toContain('modules.name.')
  })

  it('shows confirmation prompt explaining records remain safely stored when disabling', () => {
    const html = renderToStaticMarkup(
      <ModulesView
        organizationName="Bumi Estate"
        modules={sampleModules}
        locale="en"
        confirmingKey="livestock"
        onRequestToggle={vi.fn()}
        onConfirmDisable={vi.fn()}
        onCancelDisable={vi.fn()}
      />,
    )
    expect(html).toContain('Existing records stay safely stored')
    expect(html).toContain('Livestock')
    expect(html).toContain('Disable module')
  })

  it('disables toggle buttons while a save is in progress', () => {
    const html = renderToStaticMarkup(
      <ModulesView
        organizationName="Bumi Estate"
        modules={sampleModules}
        locale="en"
        savingKey="livestock"
        onRequestToggle={vi.fn()}
        onConfirmDisable={vi.fn()}
        onCancelDisable={vi.fn()}
      />,
    )
    expect(html).toContain('disabled=""')
  })
})
