import { describe, expect, it } from 'vitest'
import { sprayAdvisory } from './sprayAdvisory'
import type { WeatherForecastDayDto } from '../types/api'

const day = (over: Partial<WeatherForecastDayDto> = {}): WeatherForecastDayDto => ({
  date: '2026-03-10', rainMm: 0, rainProbPct: 10, tempMaxC: 31, tempMinC: 22, rhMeanPct: 80, windMaxKmh: 8,
  et0FaoMm: 4, weatherCode: 1, ...over,
})

describe('sprayAdvisory', () => {
  it('shows a good window when calm and dry for two days', () => {
    expect(sprayAdvisory([day(), day()])).toEqual(['good'])
  })
  it('flags wind drift at the limit, and withholds the good window', () => {
    expect(sprayAdvisory([day({ windMaxKmh: 15 }), day()])).toEqual(['wind'])
  })
  it('flags wash-off from today rain or tomorrow rain chance', () => {
    expect(sprayAdvisory([day({ rainMm: 1 }), day()])).toEqual(['rain'])
    expect(sprayAdvisory([day(), day({ rainProbPct: 60 })])).toEqual(['rain'])
  })
  it('can show wind and rain together', () => {
    expect(sprayAdvisory([day({ windMaxKmh: 30, rainMm: 5 }), day()])).toEqual(['wind', 'rain'])
  })
  it('never calls a gap calm or dry', () => {
    expect(sprayAdvisory([day({ windMaxKmh: null }), day()])).toEqual([])
    expect(sprayAdvisory([day({ rainProbPct: null }), day()])).toEqual([])
    expect(sprayAdvisory([day()])).toEqual([])
    expect(sprayAdvisory([day({ rainProbPct: null, rainMm: 3 }), day()])).toEqual(['rain'])
  })
  it('has nothing without a forecast', () => {
    expect(sprayAdvisory([])).toEqual([])
  })
})
