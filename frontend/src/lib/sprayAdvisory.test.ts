import { describe, expect, it } from 'vitest'
import { sprayAdvisory } from './sprayAdvisory'
import type { WeatherForecastDayDto } from '../types/api'

const TODAY = '2026-03-10'
const TOMORROW = '2026-03-11'
const next = (over: Partial<WeatherForecastDayDto> = {}) => day({ date: TOMORROW, ...over })
const day = (over: Partial<WeatherForecastDayDto> = {}): WeatherForecastDayDto => ({
  date: TODAY, rainMm: 0, rainProbPct: 10, tempMaxC: 31, tempMinC: 22, rhMeanPct: 80, windMaxKmh: 8,
  et0FaoMm: 4, weatherCode: 1, ...over,
})

describe('sprayAdvisory', () => {
  it('shows a good window when calm and dry for two days', () => {
    expect(sprayAdvisory([day(), next()], TODAY)).toEqual(['good'])
  })
  it('flags wind drift at the limit, and withholds the good window', () => {
    expect(sprayAdvisory([day({ windMaxKmh: 15 }), next()], TODAY)).toEqual(['wind'])
  })
  it('flags wash-off from today rain or tomorrow rain chance', () => {
    expect(sprayAdvisory([day({ rainMm: 1 }), next()], TODAY)).toEqual(['rain'])
    expect(sprayAdvisory([day(), next({ rainProbPct: 60 })], TODAY)).toEqual(['rain'])
  })
  it('can show wind and rain together', () => {
    expect(sprayAdvisory([day({ windMaxKmh: 30, rainMm: 5 }), next()], TODAY)).toEqual(['wind', 'rain'])
  })
  it('never calls a gap calm or dry', () => {
    expect(sprayAdvisory([day({ windMaxKmh: null }), next()], TODAY)).toEqual([])
    expect(sprayAdvisory([day({ rainProbPct: null }), next()], TODAY)).toEqual([])
    expect(sprayAdvisory([day()], TODAY)).toEqual([])
    expect(sprayAdvisory([day({ rainProbPct: null, rainMm: 3 }), next()], TODAY)).toEqual(['rain'])
  })
  it('matches days by date, not position, so a stale cache gives no good window', () => {
    const old = (date: string) => day({ date })
    expect(sprayAdvisory([old('2026-03-08'), old('2026-03-09')], TODAY)).toEqual([])
    expect(sprayAdvisory([old('2026-03-09'), day()], TODAY)).toEqual([])
    expect(sprayAdvisory([day(), old('2026-03-12')], TODAY)).toEqual([])
    expect(sprayAdvisory([next(), day()], TODAY)).toEqual(['good'])
  })
  it('has nothing without a forecast', () => {
    expect(sprayAdvisory([], TODAY)).toEqual([])
  })
})
