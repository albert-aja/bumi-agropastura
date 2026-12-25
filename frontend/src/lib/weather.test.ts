import { describe, expect, it } from 'vitest'
import { hoursSince, isStale, lookAhead, weatherKind } from './weather'
import type { WeatherForecastDayDto } from '../types/api'

const day = (over: Partial<WeatherForecastDayDto>): WeatherForecastDayDto => ({
  date: '2026-03-10', rainMm: 1, rainProbPct: 50, tempMaxC: 31, tempMinC: 22, rhMeanPct: 80, windMaxKmh: 10,
  et0FaoMm: 4, weatherCode: 3, ...over,
})

describe('weather', () => {
  it('adds the first two days, keeping a real zero', () => {
    expect(lookAhead([day({ rainMm: 0, et0FaoMm: 4.1 }), day({ rainMm: 24.3, et0FaoMm: 4.1 }), day({ rainMm: 99 })]))
      .toEqual({ rainMm: 24.3, et0Mm: 8.2 })
  })
  it('never sums a day that is missing', () => {
    expect(lookAhead([day({ rainMm: null }), day({})])).toEqual({ rainMm: null, et0Mm: 8 })
    expect(lookAhead([day({})])).toEqual({ rainMm: null, et0Mm: null })
  })
  it('is stale only after 12 hours', () => {
    const now = new Date('2026-03-10T12:00:00Z')
    expect(hoursSince('2026-03-10T00:00:00Z', now)).toBe(12)
    expect(isStale('2026-03-10T00:00:00Z', now)).toBe(false)
    expect(isStale('2026-03-09T23:00:00Z', now)).toBe(true)
  })
  it('names the weather of a WMO code, and nothing for no code', () => {
    expect([0, 2, 45, 61, 75, 82, 95].map(weatherKind))
      .toEqual(['clear', 'cloudy', 'fog', 'rain', 'snow', 'rain', 'storm'])
    expect(weatherKind(null)).toBe('unknown')
  })
})
