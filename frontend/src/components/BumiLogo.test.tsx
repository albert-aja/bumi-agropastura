// @vitest-environment jsdom
import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { applyColors } from '../theme/colors'
import { BumiLogo } from './BumiLogo'

describe('BumiLogo', () => {
  it('carries both the colour and the white mark', () => {
    const html = renderToStaticMarkup(<BumiLogo />)
    expect(html).toContain('bumi-logo-light')
    expect(html).toContain('bumi-logo-dark')
    expect(html).toContain('logo-mark-white')
  })

  it('marks the page with the theme the CSS reads', () => {
    applyColors(document.documentElement, 'dark')
    expect(document.documentElement.dataset.theme).toBe('dark')
    applyColors(document.documentElement, 'light')
    expect(document.documentElement.dataset.theme).toBe('light')
  })
})
