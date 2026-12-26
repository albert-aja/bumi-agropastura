/// <reference types="vite/client" />
// @ts-expect-error node built-in types are not in frontend devDependencies
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'

const sources = import.meta.glob('../**/*.{ts,tsx}', { query: '?raw', import: 'default', eager: true }) as Record<string, string>
const cssFiles = [
  { name: 'style.css', url: new URL('../style.css', import.meta.url) },
  { name: 'theme/theme.css', url: new URL('./theme.css', import.meta.url) },
]
const literalColor = /#(?:[0-9a-fA-F]{8}|[0-9a-fA-F]{6}|[0-9a-fA-F]{3})\b|rgba?\(/

describe('colours', () => {
  it('writes hex codes only in theme/colors.ts', () => {
    const offenders = Object.entries(sources)
      .filter(([f]) => !/\.test\.tsx?$/.test(f) && f !== './colors.ts')
      .filter(([, text]) => literalColor.test(text))
      .map(([f]) => f)
    expect(Object.keys(sources).length).toBeGreaterThan(20)
    expect(offenders).toEqual([])
  })

  it('keeps CSS files free of literal hex and rgb colours', () => {
    const offenders: string[] = []
    for (const file of cssFiles) {
      const content = readFileSync(file.url, 'utf8')
      expect(content.length).toBeGreaterThan(0)
      const cleaned = content.replace(/\/\*[\s\S]*?\*\//g, '')
      if (literalColor.test(cleaned)) offenders.push(file.name)
    }
    expect(offenders).toEqual([])
  })
})
