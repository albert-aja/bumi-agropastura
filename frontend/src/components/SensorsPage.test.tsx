import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import { SensorCards, expire, loadSensors, readingText, sortPlaces, type PlaceEntry } from './SensorsPage'
import type { SensorPlace, SensorReading } from '../types/api'

const now = new Date('2026-12-18T12:00:00Z')
const reading = (over: Partial<SensorReading>): SensorReading => ({
  channel: 'temp_c', unit: '°C', value: 4, ts: '2026-12-18T11:55:00Z', stale: false, level: 'ok', kind: 'value', ...over,
})
const place = (over: Partial<SensorPlace>): SensorPlace => ({
  targetType: 'cold_room', targetId: 'p1', name: 'Milk', level: 'ok', sensors: 1, missing: false, readings: [reading({})], ...over,
})
const entry = (over: Partial<SensorPlace>): PlaceEntry => ({ farmId: 'f1', place: place(over) })
const html = (entries: PlaceEntry[], locale: 'en' | 'id' = 'en') =>
  renderToString(<SensorCards entries={entries} locale={locale} now={now} onOpen={() => {}} />).replace(/<!-- -->/g, '')

describe('SensorsPage', () => {
  it('groups by place type and puts critical places first', () => {
    const sorted = sortPlaces([
      entry({ targetType: 'zone', name: 'Z' }),
      entry({ targetType: 'cold_room', name: 'A', level: 'ok' }),
      entry({ targetType: 'cold_room', name: 'B', level: 'critical' }),
      entry({ targetType: 'tank', name: 'T', level: 'none' }),
    ])
    expect(sorted.map((e) => e.place.name)).toEqual(['T', 'B', 'A', 'Z'])
    const h = html(sorted)
    expect(h.indexOf('Tanks')).toBeLessThan(h.indexOf('Cold rooms'))
  })

  it('says the level in words', () => {
    const h = html([entry({ level: 'critical', readings: [reading({ value: 9, level: 'critical' })] })])
    expect(h).toContain('Critical')
    expect(h).toContain('9 °C')
    expect(h).toContain('Temperature')
  })

  it('shows a stale reading with its age and no level', () => {
    const h = html([entry({ level: 'none', readings: [reading({ stale: true, level: 'none', ts: '2026-12-18T09:00:00Z' })] })])
    expect(h).toContain('3 h ago')
    expect(h).toContain('No recent data')
    expect(h).not.toContain('badge OK')
  })

  it('tells a place without a sensor from one that is silent', () => {
    expect(html([entry({ sensors: 0, readings: [], level: 'none' })])).toContain('No sensor')
    expect(html([entry({ sensors: 1, readings: [], level: 'none' })])).toContain('No recent data')
  })

  it('words flags and marks totals as today', () => {
    const h = html([entry({ readings: [
      reading({ channel: 'door_open', unit: 'flag', kind: 'flag', value: 1, level: 'warning' }),
      reading({ channel: 'egg_count', unit: 'eggs', kind: 'total', value: 12, level: 'none' }),
    ] })])
    expect(h).toContain('Open')
    expect(h).toContain('12 eggs')
    expect(h).toContain('today')
  })

  it('says so when there are no places', () => {
    expect(html([])).toContain('No sensors or places yet')
  })

  it('speaks Indonesian', () => {
    const h = html([entry({})], 'id')
    expect(h).toContain('Ruang pendingin')
    expect(h).toContain('Suhu')
  })

  it('says there is no recent data when a watched value is silent, even if another is fresh', () => {
    const h = html([entry({ level: 'none', missing: true, readings: [reading({ channel: 'door_open', unit: 'flag', kind: 'flag', value: 0 })] })])
    expect(h).toContain('No recent data')
    expect(h).toContain('badge nodata')
  })

  it('stops trusting values that could not be refreshed for a while', () => {
    const loaded = new Date('2026-12-18T11:55:00Z')
    expect(expire([place({})], loaded, new Date('2026-12-18T11:57:00Z'))[0].level).toBe('ok')
    const old = expire([place({})], loaded, now)[0]
    expect(old.level).toBe('none')
    expect(old.missing).toBe(true)
    expect(old.readings[0]).toMatchObject({ stale: true, level: 'none' })
    expect(html([{ farmId: 'f1', place: old }])).toContain('5 min ago')
  })

  it('stops calling an old total today\'s', () => {
    expect(readingText(reading({ channel: 'egg_count', unit: 'eggs', kind: 'total', value: 12, stale: true }), 'en')).toBe('12 eggs')
  })

  it('words units that are words', () => {
    expect(readingText(reading({ channel: 'egg_count', unit: 'eggs', kind: 'total', value: 12 }), 'id')).toBe('12 telur hari ini')
    expect(readingText(reading({ channel: 'wind_dir_deg', unit: 'deg', value: 180 }), 'en')).toBe('180 °')
  })

  it('loads every shown farm and keeps the last values of one that fails', async () => {
    const asked: string[] = []
    const first = await loadSensors(['f1', 'f2'], async (id) => { asked.push(id); return [place({ name: id })] }, {})
    expect(asked).toEqual(['f1', 'f2'])
    expect(first.failed).toBe(false)
    const second = await loadSensors(['f1', 'f2'], async (id) => {
      if (id === 'f2') throw new Error('offline')
      return [place({ name: 'new' })]
    }, first.byFarm)
    expect(second.failed).toBe(true)
    expect(second.byFarm.f1[0].name).toBe('new')
    expect(second.byFarm.f2[0].name).toBe('f2')
  })
})
