/// <reference types="vite/client" />
import { describe, expect, it } from 'vitest'

const sources = import.meta.glob('../**/*.{ts,tsx,css}', { query: '?raw', import: 'default', eager: true }) as Record<string, string>
describe('colours', () => {
  it('writes hex codes only in theme/colors.ts', () => {
    const offenders = Object.entries(sources)
      .filter(([f]) => !/\.test\.tsx?$/.test(f) && f !== './colors.ts')
      .filter(([, text]) => /#(?:[0-9a-fA-F]{8}|[0-9a-fA-F]{6}|[0-9a-fA-F]{3})\b|rgba?\(/.test(text))
      .map(([f]) => f)
    expect(Object.keys(sources).length).toBeGreaterThan(20)
    expect(offenders).toEqual([])
  })
})
