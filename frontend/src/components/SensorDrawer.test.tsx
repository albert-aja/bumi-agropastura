import { describe, expect, it, vi } from 'vitest'
import { renderToString } from 'react-dom/server'
import type { Farm, SensorHistory, SensorPlace, SensorPoint } from '../types/api'

vi.mock('../api/client', () => ({ api: {} }))
const { default: SensorDrawer, SensorChart, chartData, isLonePoint, periodLabel, tooltipText } = await import('./SensorDrawer')
const { AddPlaceButtons, canManage, placeFields } = await import('./PlaceForm')
const { buildForm } = await import('../lib/forms')
const { DEVICE_TYPES } = await import('../lib/deviceAdmin')
const { t } = await import('../i18n')

const gap: SensorPoint = { start: '2026-12-18T10:00:00Z', mean: null, min: null, max: null, total: null, minutesOn: null }
const history = (over: Partial<SensorHistory>): SensorHistory => ({
  channel: 'temp_c', unit: '°C', kind: 'value', period: 'hour', points: [gap], ...over,
})
const place: SensorPlace = {
  targetType: 'cold_room', targetId: 'p1', name: 'Milk', level: 'ok', sensors: 1, missing: false,
  readings: [{ channel: 'temp_c', unit: '°C', value: 4, ts: '2026-12-18T11:00:00Z', stale: false, level: 'ok', kind: 'value' }],
}
const farm = (role: Farm['role']) => ({ id: 'f1', name: 'F', role }) as Farm
const html = (node: React.ReactElement) => renderToString(node).replace(/<!-- -->/g, '')

describe('sensor polish', () => {
  it('rounds what the tooltip shows, the band too', () => {
    expect(tooltipText(4.166666)).toBe('4.17')
    expect(tooltipText([3.999999, 5.012])).toBe('4 – 5.01')
  })
  it('marks a point that has a gap on both sides', () => {
    const data = [{ value: 1 }, { value: null }, { value: 2 }, { value: null }, { value: 3 }, { value: 4 }]
    expect(data.map((_, i) => isLonePoint(data, i))).toEqual([true, false, true, false, false, false])
  })
  it('can register every sensor type, named in both languages', () => {
    expect([...DEVICE_TYPES].sort()).toEqual(['ANIMAL_COLLAR', 'ANIMAL_SCALE', 'BIOGAS_METER', 'COLD_ROOM_SENSOR', 'EGG_COUNTER', 'FLOW_METER', 'FUEL_TANK', 'PEN_CLIMATE',
      'PUMP_MONITOR', 'RAIN_GAUGE', 'SILO_SENSOR', 'SOIL_PROBE', 'SUNLIGHT_SENSOR', 'TANK_LEVEL', 'TRACTOR_TRACKER', 'WATER_METER', 'WATER_QUALITY',
      'WEATHER_STATION', 'WIND_SENSOR'])
    for (const locale of ['en', 'id'] as const) {
      for (const code of DEVICE_TYPES) expect(t(locale, `opt.deviceTypeCode.${code}`)).not.toContain('opt.')
    }
  })
})

describe('sensor history', () => {
  it('keeps a gap as a gap, never zero', () => {
    const data = chartData(history({ points: [gap, { ...gap, start: '2026-12-18T11:00:00Z', mean: 4 }] }))
    expect(data.map((d) => d.value)).toEqual([null, 4])
  })
  it('charts totals and flag minutes from their own fields', () => {
    expect(chartData(history({ kind: 'total', points: [{ ...gap, total: 6 }] }))[0].value).toBe(6)
    expect(chartData(history({ kind: 'flag', points: [{ ...gap, minutesOn: 12 }] }))[0].value).toBe(12)
  })
  it('labels a day by the farm calendar, not the viewer\'s', () => {
    // midnight of 18 December in Makassar is still 17 December to the west of it
    expect(periodLabel('2026-12-17T16:00:00Z', 'day', 'en', 'Asia/Makassar')).toBe('18 Dec')
    expect(periodLabel('2026-12-17T16:00:00Z', 'day', 'en', 'Asia/Jakarta')).toBe('17 Dec')
  })
  it('says so when the range has no data', () => {
    expect(html(<SensorChart history={history({})} locale="en" />)).toContain('No data for this period')
  })
  it('offers the three ranges and one chart per channel', () => {
    const h = html(<SensorDrawer farmId="f1" place={place} locale="en" onClose={() => {}} />)
    for (const label of ['24 h', '7 days', '30 days', 'Temperature', 'Milk']) expect(h).toContain(label)
  })
})

describe('tank and cold room forms', () => {
  it('shows add buttons to managers and owners only', () => {
    expect(html(<AddPlaceButtons farms={[farm('manager')]} locale="en" onAdd={() => {}} />)).toContain('Add tank')
    expect(html(<AddPlaceButtons farms={[farm('owner')]} locale="id" onAdd={() => {}} />)).toContain('Tambah ruang pendingin')
    expect(html(<AddPlaceButtons farms={[farm('supervisor')]} locale="en" onAdd={() => {}} />)).toBe('')
    expect(canManage(farm('field_operator'))).toBe(false)
  })
  it('never sends contents when editing, and leaves a blank capacity out', () => {
    expect(buildForm(placeFields('tank', false), { code: 'T1', name: 'A', contents: 'water' }))
      .toEqual({ code: 'T1', name: 'A', contents: 'water' })
    expect(buildForm(placeFields('tank', true), { name: 'B', contents: 'fuel', capacityL: '' })).toEqual({ name: 'B' })
    expect(buildForm(placeFields('cold_room', false), { code: 'C1', name: 'Milk' })).toEqual({ code: 'C1', name: 'Milk' })
  })
})
