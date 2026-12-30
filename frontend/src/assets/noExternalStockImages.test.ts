import { describe, expect, it } from 'vitest'

const FORBIDDEN = /unsplash\.com|picsum\.photos|pexels\.com|via\.placeholder|placehold\.co|placeholder\.com/i
const SOURCE_FILES = import.meta.glob<string>(
  ['../**/*.{ts,tsx,css,html}', '!../**/*.test.{ts,tsx}'],
  { query: '?raw', import: 'default', eager: true },
)

describe('Asset hygiene', () => {
  it('contains zero external stock image URLs in frontend/src', () => {
    const offenders = Object.entries(SOURCE_FILES)
      .filter(([, content]) => FORBIDDEN.test(content))
      .map(([path]) => path)
    expect(offenders).toEqual([])
  })
})
