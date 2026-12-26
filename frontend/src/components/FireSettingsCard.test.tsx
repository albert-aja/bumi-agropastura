import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import type { FireSettings } from '../types/api'
import { FIRE_DEFAULTS, FireSettingsForm, settingsError } from './FireSettingsCard'

const settings = (over: Partial<FireSettings> = {}): FireSettings => ({
  radiusKm: 10, watchDays: 7, highDays: 14, isDefault: true, canEdit: true, updatedAt: null, ...over,
})
const html = (s: FireSettings, locale: 'en' | 'id' = 'en') => renderToString(
  <FireSettingsForm settings={s} values={FIRE_DEFAULTS} locale={locale} when={(iso) => iso}
    onChange={() => {}} onSubmit={() => {}} onDefaults={() => {}} />,
).replace(/<!-- -->/g, '')

describe('FireSettingsCard', () => {
  it('rejects what the server rejects', () => {
    expect(settingsError(FIRE_DEFAULTS)).toBeNull()
    expect(settingsError({ ...FIRE_DEFAULTS, radiusKm: '0.5' })).toBe('invalidRadius')
    expect(settingsError({ ...FIRE_DEFAULTS, radiusKm: '51' })).toBe('invalidRadius')
    expect(settingsError({ ...FIRE_DEFAULTS, radiusKm: '' })).toBe('invalidRadius')
    expect(settingsError({ ...FIRE_DEFAULTS, watchDays: '14' })).toBe('invalidDays')
    expect(settingsError({ ...FIRE_DEFAULTS, watchDays: '7.5' })).toBe('invalidDays')
    expect(settingsError({ ...FIRE_DEFAULTS, highDays: '61' })).toBe('invalidDays')
    expect(settingsError({ radiusKm: '50', watchDays: '1', highDays: '2' })).toBeNull()
  })

  it('says it applies to the whole organization and offers defaults to an editor', () => {
    const h = html(settings())
    expect(h).toContain('Applies to all farms of the organization')
    expect(h).toContain('Use defaults')
    expect(h).toContain('Using the defaults')
    expect(h).not.toContain('disabled=""')
  })

  it('is read-only without canEdit', () => {
    const h = html(settings({ canEdit: false, isDefault: false, updatedAt: '2026-09-09T10:00:00Z' }))
    expect(h).not.toContain('Save')
    expect(h).toContain('disabled=""')
    expect(h).toContain('Only an organization owner or manager')
    expect(h).toContain('Last changed 2026-09-09T10:00:00Z')
  })

  it('speaks Indonesian', () => {
    expect(html(settings(), 'id')).toContain('Berlaku untuk semua kebun di organisasi')
  })
})
