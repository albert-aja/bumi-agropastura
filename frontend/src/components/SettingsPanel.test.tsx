import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it, vi } from 'vitest'
import type { CalcConfigSummary, OrgSettings } from '../types/api'
import { SettingsView } from './SettingsPanel'

const settings: OrgSettings = {
  organizationId: 'a0000000-0000-0000-0000-000000000001',
  defaultHandoffBuyerName: null,
  updatedAt: null,
  updatedBy: null,
}

const configs: CalcConfigSummary[] = [
  {
    module: 'fire.dry_day',
    version: 1,
    effectiveFrom: '1970-01-01',
    isPlaceholder: true,
    orgOverride: false,
    config: { wet_day_mm: 1.0, watch_days: 7, high_days: 14 },
    notes: 'PLACEHOLDER pending expert review',
    createdAt: '2026-12-28T00:00:00Z',
  },
  {
    module: 'iot.sensor_limits',
    version: 2,
    revision: 2,
    effectiveFrom: '2026-12-28',
    isPlaceholder: false,
    orgOverride: true,
    config: { limits: {} },
    notes: 'Reviewed by engineer',
    createdAt: '2026-12-28T01:00:00Z',
  },
]

describe('SettingsView', () => {
  it('renders placeholder and org override badges in EN and ID without hardcoded buyer leakage', () => {
    const enHtml = renderToStaticMarkup(
      <SettingsView
        organizationName="Bumi Estate"
        settings={settings}
        configs={configs}
        locale="en"
        onSaveDefaults={vi.fn()}
        onPublishConfig={vi.fn()}
      />,
    )
    expect(enHtml).toContain('Bumi Estate')
    expect(enHtml).toContain('fire.dry_day')
    expect(enHtml).toContain('Placeholder')
    expect(enHtml).toContain('Org override')
    expect(enHtml).toContain('Correction rev. 2')
    expect(enHtml).not.toContain('PT Surya Boga Nusantara')
    expect(enHtml).not.toContain('settings.')

    const idHtml = renderToStaticMarkup(
      <SettingsView
        organizationName="Bumi Estate"
        settings={settings}
        configs={configs}
        locale="id"
        onSaveDefaults={vi.fn()}
        onPublishConfig={vi.fn()}
      />,
    )
    expect(idHtml).toContain('Pengaturan perhitungan')
    expect(idHtml).toContain('Sementara')
    expect(idHtml).toContain('Kustom org')
    expect(idHtml).toContain('Koreksi rev. 2')
    expect(idHtml).not.toContain('settings.')
  })
})
