/// <reference types="vite/client" />
import { describe, expect, it } from 'vitest'
import { en } from './en'
import { id } from './id'
import { defaultLocaleForRole, t } from './index'

const sources = import.meta.glob('../**/*.{ts,tsx}', { query: '?raw', import: 'default', eager: true }) as Record<string, string>

describe('i18n EN/ID parity and helper', () => {
  it('keeps identical key sets across English and Bahasa Indonesia', () => {
    expect(Object.keys(id).sort()).toEqual(Object.keys(en).sort())
  })

  it('translates labels and interpolates placeholders', () => {
    expect(t('en', 'nav.map')).toBe('Map')
    expect(t('id', 'nav.map')).toBe('Peta')
    expect(t('en', 'gis.utmBadge', { srid: 32748 })).toBe('EPSG:32748')
    expect(t('id', 'gis.inspector.discrepancy', { pct: '4.2' })).toContain('4.2%')
  })

  it('defaults field operators to Bahasa Indonesia and managers to English', () => {
    expect(defaultLocaleForRole('field_operator')).toBe('id')
    expect(defaultLocaleForRole('manager')).toBe('en')
    expect(defaultLocaleForRole('owner')).toBe('en')
    expect(defaultLocaleForRole(undefined)).toBe('en')
  })

  it('has no literal t(..., key) calls missing from en.ts or id.ts', () => {
    const keyRe = /\bt\([^,]+,\s*'([a-zA-Z0-9_.-]+)'/g
    const missing: string[] = []
    for (const [file, content] of Object.entries(sources)) {
      if (/\.test\.tsx?$/.test(file) || file.startsWith('./')) continue
      let m: RegExpExecArray | null
      while ((m = keyRe.exec(content)) !== null) {
        const key = m[1]
        if (!(key in en) || !(key in id)) {
          missing.push(`${file}: ${key}`)
        }
      }
    }
    expect(missing).toEqual([])
  })
})
