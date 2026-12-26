import { describe, expect, it, vi } from 'vitest'
import { renderToString } from 'react-dom/server'
import type { FireSummary } from '../types/api'

vi.mock('./FireMap', () => ({ default: () => null }))
const { FireSummaryView, latestOnly } = await import('./FireWatchPage')

const summary = (over: Partial<FireSummary> = {}): FireSummary => ({
  dryDays: 3, atLeast: false, level: 'normal', asOf: '2026-09-09', hasCoordinates: true, hotspotsConfigured: true,
  lat: 1.5, lon: 102.1, lastFetchedAt: '2026-09-09T17:00:00Z', lastStatus: 'ok', hotspots: [], ...over,
})
const html = (s: FireSummary, locale: 'en' | 'id' = 'en') =>
  renderToString(<FireSummaryView summary={s} locale={locale} when={(iso) => iso} />).replace(/<!-- -->/g, '')

describe('FireWatchPage', () => {
  it('shows a dash, not zero, when the dry spell is unknown', () => {
    const h = html(summary({ level: 'unknown', dryDays: 0, atLeast: true }))
    expect(h).toContain('–')
    expect(h).toContain('Unknown')
  })

  it('shows the organization radius and levels in the disclaimer', () => {
    expect(html(summary({ radiusKm: 5, watchDays: 3, highDays: 9 }))).toContain('within 5 km')
    expect(html(summary({ radiusKm: 5, watchDays: 3, highDays: 9 }))).toContain('watch from 3 dry days, high from 9')
    expect(html(summary())).toContain('within 10 km')
  })

  it('says "at least" when the count stopped on a missing day', () => {
    expect(html(summary({ dryDays: 9, atLeast: true, level: 'watch' }))).toContain('at least 9')
  })

  it('explains a missing location, a missing key and a failed fetch', () => {
    expect(html(summary())).not.toContain('Older results are shown')
    expect(html(summary({ hasCoordinates: false }))).toContain('This farm has no location')
    expect(html(summary({ hotspotsConfigured: false }))).toContain('NASA FIRMS key')
    expect(html(summary({ lastStatus: 'failed' }))).toContain('The last hot spot update failed')
  })

  it('shows the patrol clicked last even when the earlier answer arrives later', async () => {
    const latest = latestOnly()
    let answerA!: (v: string) => void, answerB!: (v: string) => void
    const shown: string[] = []
    latest(new Promise<string>((r) => { answerA = r }), (v) => shown.push(v), () => {})
    latest(new Promise<string>((r) => { answerB = r }), (v) => shown.push(v), () => {})
    answerB('B')
    answerA('A')
    await new Promise((r) => setTimeout(r, 0))
    expect(shown).toEqual(['B'])
  })

  it('drops the error of an earlier, overtaken call', async () => {
    const latest = latestOnly()
    const errors: unknown[] = []
    let failA!: (e: Error) => void
    latest(new Promise<string>((_, f) => { failA = f }), () => {}, (e) => errors.push(e))
    latest(Promise.resolve('B'), () => {}, (e) => errors.push(e))
    failA(new Error('late'))
    await new Promise((r) => setTimeout(r, 0))
    expect(errors).toEqual([])
  })
})
