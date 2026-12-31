import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import { ForecastView, LookAheadView, SprayAdvisoryView } from './WeatherForecastCard'
import type { WeatherForecastResponseDto } from '../types/api'

const now = new Date('2026-03-10T12:00:00Z')
const data = (over: Partial<WeatherForecastResponseDto> = {}): WeatherForecastResponseDto => ({
  farmId: 'f1', hasCoordinates: true, provider: 'open_meteo', fetchedAt: '2026-03-10T09:00:00Z', lastStatus: 'ok',
  lastError: null,
  days: [{ date: '2026-03-10', rainMm: 0, rainProbPct: null, tempMaxC: 31, tempMinC: 22, rhMeanPct: 80,
    windMaxKmh: 12, et0FaoMm: null, weatherCode: 61 }],
  hours: [],
  ...over,
})
const html = (d: WeatherForecastResponseDto, canRefresh = false, locale: 'en' | 'id' = 'en') =>
  renderToString(<ForecastView farmName="Alpha" timeZone="UTC" data={d} now={now} locale={locale} canRefresh={canRefresh}
    busy={false} onRefresh={() => {}} onSetLocation={() => {}} />).replace(/<!-- -->/g, '')

describe('WeatherForecastCard', () => {
  it('labels the card as a forecast and says how old it is', () => {
    const h = html(data())
    expect(h).toContain('Forecast · Open-Meteo')
    expect(h).toContain('Updated 3h ago')
    expect(h).not.toContain('Out of date')
  })
  it('shows a zero as zero and a missing value as a dash', () => {
    const h = html(data())
    expect(h).toContain('0 mm')
    expect(h).toContain('ET0 —')
    expect(h).not.toContain('NaN')
    expect(h).not.toContain('null')
  })
  it('flags a forecast older than 12 hours', () => {
    expect(html(data({ fetchedAt: '2026-03-09T12:00:00Z' }))).toContain('Out of date')
  })
  it('offers refresh to managers only', () => {
    expect(html(data())).not.toContain('Refresh')
    expect(html(data(), true)).toContain('Refresh')
  })
  it('asks for the farm location instead of showing an empty forecast', () => {
    const h = html(data({ hasCoordinates: false, days: [], fetchedAt: null }))
    expect(h).toContain('Farm location')
    expect(h).not.toContain('Updated')
  })
  it('says when the last refresh failed', () => {
    expect(html(data({ lastStatus: 'failed', lastError: 'weather service timed out' })))
      .toContain('weather service timed out')
  })
  it('speaks Indonesian', () => {
    expect(html(data(), false, 'id')).toContain('Prakiraan · Open-Meteo')
  })
  it('marks the two-day look-ahead as a forecast', () => {
    const d = data({ days: [data().days[0], { ...data().days[0], date: '2026-03-11', rainMm: 24 }] })
    const h = renderToString(<LookAheadView data={d} locale="en" />).replace(/<!-- -->/g, '')
    expect(h).toContain('24 mm rain')
    expect(h).toContain('— mm ET0')
    expect(h).toContain('border-dashed')
  })
})

describe('SprayAdvisoryView', () => {
  const calm = (over: Partial<WeatherForecastResponseDto['days'][number]> = {}) =>
    ({ date: '2026-03-10', rainMm: 0, rainProbPct: 10, tempMaxC: 31, tempMinC: 22, rhMeanPct: 80, windMaxKmh: 8, et0FaoMm: 4, weatherCode: 1, ...over })
  const view = (d: WeatherForecastResponseDto, locale: 'en' | 'id' = 'en') =>
    renderToString(<SprayAdvisoryView data={d} locale={locale} today="2026-03-10" now={now} />).replace(/<!-- -->/g, '')

  it('shows the good window badge', () => {
    expect(view(data({ days: [calm(), calm({ date: '2026-03-11' })] }))).toContain('Good spray window')
    expect(view(data({ days: [calm(), calm({ date: '2026-03-11' })] }))).toContain('from the daily forecast')
  })
  it('shows the hourly 6-hour advisory note in EN and ID when hourly slots match', () => {
    const hours = Array.from({ length: 6 }, (_, i) => ({
      time: new Date(Date.UTC(2026, 2, 10, 12 + i)).toISOString(),
      rainMm: 0,
      rainProbPct: 10,
      windKmh: 8,
    }))
    const d = data({ days: [calm({ rainMm: 10, rainProbPct: 90 }), calm({ date: '2026-03-11' })], hours })
    expect(view(d)).toContain('Good spray window')
    expect(view(d)).toContain('Advisory, next 6 hours from hourly forecast.')
    expect(view(d, 'id')).toContain('Saran 6 jam ke depan dari prakiraan per jam.')
  })
  it('shows wind and wash-off badges, in Indonesian too', () => {
    const d = data({ days: [calm({ windMaxKmh: 25, rainMm: 6 }), calm({ date: '2026-03-11' })] })
    expect(view(d)).toContain('High wind drift risk')
    expect(view(d)).toContain('Rain wash-off risk')
    expect(view(d, 'id')).toContain('Risiko tercuci hujan')
  })
  it('shows nothing without coordinates or a complete forecast', () => {
    expect(view(data({ hasCoordinates: false, days: [calm(), calm({ date: '2026-03-11' })] }))).toBe('')
    expect(view(data({ days: [calm()] }))).toBe('')
  })
})
