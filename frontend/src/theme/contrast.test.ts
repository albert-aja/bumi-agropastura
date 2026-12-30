import { describe, expect, it } from 'vitest'
import { ui, uiDark } from './colors'

const luminance = (hex: string) => {
  const [r, g, b] = [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16) / 255)
    .map((v) => (v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4))
  return 0.2126 * r + 0.7152 * g + 0.0722 * b
}
const ratio = (a: string, b: string) => {
  const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x)
  return (hi + 0.05) / (lo + 0.05)
}

type Key = keyof typeof ui
const surfaces: Key[] = ['card', 'page', 'subtle']
const text: [Key, Key[]][] = [
  ...(['ink', 'secondary', 'muted', 'brand', 'sage', 'ok', 'warn', 'bad', 'info', 'water'] as Key[]).map((fg): [Key, Key[]] => [fg, surfaces]),
  ['ok', ['okSoft']], ['warn', ['warnSoft']], ['bad', ['badSoft']], ['info', ['infoSoft', 'waterSoft']],
  ['onBrand', ['brand']], ['onSide', ['side']], ['onSide2', ['badDot', 'side']],
]

describe.each([['light', ui], ['dark', uiDark]] as const)('WCAG AA contrast, %s', (_, colors) => {
  it('reads normal text at 4.5:1 or better', () => {
    const low = text.flatMap(([fg, backgrounds]) => backgrounds
      .filter((bg) => ratio(colors[fg], colors[bg]) < 4.5)
      .map((bg) => `${fg} on ${bg}: ${ratio(colors[fg], colors[bg]).toFixed(2)}`))
    expect(low).toEqual([])
  })

  it('draws control borders at 3:1 or better', () => {
    for (const bg of surfaces) expect(ratio(colors.lineStrong, colors[bg])).toBeGreaterThanOrEqual(3)
  })
})
