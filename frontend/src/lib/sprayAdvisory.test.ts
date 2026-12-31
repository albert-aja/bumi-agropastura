import { describe, expect, it } from 'vitest'
import { sprayAdvisory, sprayAdvisoryDetail } from './sprayAdvisory'
import type { WeatherForecastDayDto, WeatherForecastHourDto } from '../types/api'

const TODAY = '2026-03-10'
const TOMORROW = '2026-03-11'
const NOW = new Date('2026-03-10T02:20:00Z')
const next = (over: Partial<WeatherForecastDayDto> = {}) => day({ date: TOMORROW, ...over })
const day = (over: Partial<WeatherForecastDayDto> = {}): WeatherForecastDayDto => ({
  date: TODAY, rainMm: 0, rainProbPct: 10, tempMaxC: 31, tempMinC: 22, rhMeanPct: 80, windMaxKmh: 8,
  et0FaoMm: 4, weatherCode: 1, ...over,
})
const hour = (offsetHours: number, over: Partial<WeatherForecastHourDto> = {}): WeatherForecastHourDto => ({
  time: new Date(Date.UTC(2026, 2, 10, 2 + offsetHours)).toISOString(),
  rainMm: 0,
  rainProbPct: 10,
  windKmh: 8,
  ...over,
})
const sixHours = (over: Partial<WeatherForecastHourDto> = {}) =>
  Array.from({ length: 6 }, (_, i) => hour(i, over))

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

  it('flags cumulative 6-hour rain wash-off, probability, and wind from hourly slots', () => {
    expect(sprayAdvisoryDetail([day(), next()], TODAY, sixHours({ rainMm: 0.2 }), NOW))
      .toEqual({ flags: ['rain'], basis: 'hourly_6h' })
    const probHours = sixHours()
    probHours[3] = hour(3, { rainProbPct: 60 })
    expect(sprayAdvisoryDetail([day(), next()], TODAY, probHours, NOW))
      .toEqual({ flags: ['rain'], basis: 'hourly_6h' })
    const windHours = sixHours()
    windHours[5] = hour(5, { windKmh: 15 })
    expect(sprayAdvisoryDetail([day(), next()], TODAY, windHours, NOW))
      .toEqual({ flags: ['wind'], basis: 'hourly_6h' })
  })

  it('uses dry calm 6-hour window even when later-today daily forecast is rainy', () => {
    const rainyDay = day({ rainMm: 12, rainProbPct: 90, windMaxKmh: 22 })
    expect(sprayAdvisoryDetail([rainyDay, next()], TODAY, sixHours(), NOW))
      .toEqual({ flags: ['good'], basis: 'hourly_6h' })
  })

  it('withholds good window on incomplete hourly slots or nulls, while keeping warnings', () => {
    expect(sprayAdvisoryDetail([day(), next()], TODAY, sixHours().slice(0, 5), NOW))
      .toEqual({ flags: [], basis: 'hourly_6h' })
    const nullGap = sixHours()
    nullGap[2] = hour(2, { windKmh: null })
    expect(sprayAdvisoryDetail([day(), next()], TODAY, nullGap, NOW))
      .toEqual({ flags: [], basis: 'hourly_6h' })
    const nullWithRain = sixHours({ windKmh: null })
    nullWithRain[1] = hour(1, { windKmh: null, rainMm: 1.5 })
    expect(sprayAdvisoryDetail([day(), next()], TODAY, nullWithRain, NOW))
      .toEqual({ flags: ['rain'], basis: 'hourly_6h' })
  })

  it('falls back to daily when hourly slots are stale or in the past', () => {
    const stale = Array.from({ length: 6 }, (_, i) => hour(-10 + i))
    expect(sprayAdvisoryDetail([day(), next()], TODAY, stale, NOW))
      .toEqual({ flags: ['good'], basis: 'daily' })
  })
})
