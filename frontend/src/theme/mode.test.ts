import { describe, expect, it } from 'vitest'
import { ui, uiDark } from './colors'
import { loadThemeMode, resolveScheme } from './mode'

const luminance = (hex: string) => {
  const [r, g, b] = [1, 3, 5].map((i) => {
    const c = parseInt(hex.slice(i, i + 2), 16) / 255
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4
  })
  return 0.2126 * r + 0.7152 * g + 0.0722 * b
}
const contrast = (a: string, b: string) => {
  const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x)
  return (hi + 0.05) / (lo + 0.05)
}

describe('theme mode', () => {
  it('follows the system unless the user picked one', () => {
    expect(resolveScheme('system', true)).toBe('dark')
    expect(resolveScheme('system', false)).toBe('light')
    expect(resolveScheme('light', true)).toBe('light')
    expect(resolveScheme('dark', false)).toBe('dark')
  })
  it('defaults to system when nothing is stored', () => {
    expect(loadThemeMode()).toBe('system')
  })
  it('keeps dark text readable', () => {
    expect(Object.keys(uiDark).sort()).toEqual(Object.keys(ui).sort())
    const pairs = [['ink', 'page'], ['ink', 'card'], ['muted', 'card'], ['muted', 'subtle'], ['brand', 'card'],
      ['onBrand', 'brand'], ['onSide', 'side'], ['ok', 'okSoft'], ['warn', 'warnSoft'], ['bad', 'badSoft'], ['info', 'infoSoft']] as const
    for (const [fg, bg] of pairs) expect(contrast(uiDark[fg], uiDark[bg]), `${fg} on ${bg}`).toBeGreaterThanOrEqual(4.5)
  })
})
