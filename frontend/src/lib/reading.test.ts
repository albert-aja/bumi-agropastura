import { describe, expect, it } from 'vitest'
import { blank, edit, fromReading, isApiEstimate, waterV2ReadingPatch } from './reading'

describe('reading fields', () => {
  const imported = fromReading(3.1, 'weather_api', 'imported')

  it('shows what was stored, with its provenance', () => {
    expect(imported).toEqual({ value: '3.1', source: 'weather_api', quality: 'imported' })
    expect(isApiEstimate(imported)).toBe(true)
  })
  it('keeps a stored zero and leaves a missing value blank', () => {
    expect(fromReading(0, 'manual', 'measured').value).toBe('0')
    expect(fromReading(null, 'weather_api', 'missing')).toEqual(blank())
    expect(fromReading(null, null, null)).toEqual(blank())
  })
  it('makes a typed-over estimate a manual measurement', () => {
    expect(edit(imported, '5')).toEqual({ value: '5', source: 'manual', quality: 'measured' })
  })
  it('leaves other provenance as the person set it', () => {
    expect(edit(fromReading(2, 'iot_sensor', 'measured'), '3')).toEqual({ value: '3', source: 'iot_sensor', quality: 'measured' })
  })
  it('omits untouched v2 fields, preserves zero and explicitly clears a changed reading', () => {
    expect(waterV2ReadingPatch({ rhMeanPct: edit(blank(), '0'), et0ForecastMm: blank() })).toEqual({
      rhMeanPct: 0, rhMeanSource: 'manual', rhMeanQuality: 'measured',
      et0ForecastMm: null, et0ForecastSource: 'manual', et0ForecastQuality: 'missing',
    })
  })
})
