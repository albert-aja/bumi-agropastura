import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

/** Each test gets a fresh module, so nothing is loaded yet. */
const fresh = async () => {
  vi.resetModules()
  return import('./index')
}
const stored = (value: string) =>
  vi.stubGlobal('localStorage', { getItem: () => value, setItem: () => {} })

describe('loading one language at a time', () => {
  beforeEach(() => { vi.doUnmock('./en'); vi.doUnmock('./id') })
  afterEach(() => vi.unstubAllGlobals())

  it('shows the key until the language is loaded', async () => {
    const i18n = await fresh()
    expect(i18n.t('en', 'nav.map')).toBe('nav.map')
    await i18n.loadLocale('en')
    expect(i18n.t('en', 'nav.map')).toBe('Map')
  })

  it('falls back to a loaded language until the asked one arrives', async () => {
    const i18n = await fresh()
    await i18n.loadLocale('en')
    expect(i18n.t('id', 'nav.map')).toBe('Map')
    await i18n.loadLocale('id')
    expect(i18n.t('id', 'nav.map')).toBe('Peta')
  })

  it('starts in the other language when the stored one cannot be loaded', async () => {
    vi.doMock('./id', () => { throw new Error('offline') })
    stored('id')
    const i18n = await fresh()
    expect(await i18n.loadStartLocale()).toBe('en')
    expect(i18n.t('en', 'nav.map')).toBe('Map')
  })

  it('can try again after a failed load', async () => {
    vi.doMock('./id', () => { throw new Error('offline') })
    const i18n = await fresh()
    await expect(i18n.loadLocale('id')).rejects.toThrow()
    vi.doUnmock('./id')
    vi.resetModules()
    await i18n.loadLocale('id')
    expect(i18n.t('id', 'nav.map')).toBe('Peta')
  })
})
