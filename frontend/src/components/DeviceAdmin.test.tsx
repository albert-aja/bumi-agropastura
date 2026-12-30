import { describe, expect, it, vi } from 'vitest'
import { renderToString } from 'react-dom/server'
import { buildForm } from '../lib/forms'
import { ATTACH_FIELDS, DEVICE_TYPES, REGISTER_FIELDS, attachFields, registerFields } from '../lib/deviceAdmin'
import { en } from '../i18n/en'
import { id } from '../i18n/id'

vi.mock('../api/client', () => ({ api: {} }))
const { ApiKeyNotice, loadRows, targetChoices } = await import('./DeviceAdmin')

describe('device management', () => {
  it('always says whether a new device is simulated', () => {
    const v = { serial: 'S-1', name: 'Rain', deviceTypeCode: 'WEATHER_STATION' }
    expect(buildForm(REGISTER_FIELDS, v)).toEqual({ ...v, simulated: false })
  })
  it('sends the attach time as an ISO instant and omits a blank meter role', () => {
    const body = buildForm(ATTACH_FIELDS, { targetType: 'zone', targetId: 'z', from: '2026-04-01T08:00' })
    expect(body?.from).toBe(new Date('2026-04-01T08:00').toISOString())
    expect(body).not.toHaveProperty('meterRole')
  })
  it('offers every target type and lists that farm\'s rows', () => {
    expect(ATTACH_FIELDS[0].options).toEqual(['zone', 'irrigation_line', 'tank', 'cold_room', 'herd_pen', 'warehouse', 'pump', 'water_unit', 'biogas_digester', 'animal', 'equipment'])
    const row = { id: 'x1', code: 'C', name: 'N' }
    for (const type of ['tank', 'cold_room', 'herd_pen', 'warehouse', 'pump', 'water_unit', 'biogas_digester']) {
      expect(targetChoices(type, 'f1', { zones: [], lines: [], places: { [type]: [row] } })).toEqual([['x1', 'C · N']])
    }
    const zones = [{ id: 'z1', farmId: 'f1', code: 'A', name: 'One' }, { id: 'z2', farmId: 'f2', code: 'B', name: 'Two' }]
    expect(targetChoices('zone', 'f1', { zones: zones as never, lines: [], places: {} })).toEqual([['z1', 'A · One']])
    expect(targetChoices('tank', 'f1', { zones: [], lines: [], places: {} })).toEqual([])
  })
  it('loads only the list of the picked target type', async () => {
    const asked: string[] = []
    const list = (name: string) => async () => { asked.push(name); return [] }
    const from = { tanks: list('tanks'), coldRooms: list('coldRooms'), pens: list('pens'), invWarehouses: list('warehouses'), pumps: list('pumps'), waterUnits: list('waterUnits'), digesters: list('digesters') }
    await loadRows('tank', 'f1', from)
    expect(asked).toEqual(['tanks'])
    expect(loadRows('zone', 'f1', from)).toBeNull()
  })
  it('asks for a meter role only where water is metered', () => {
    const values = { targetType: 'tank', targetId: 't', meterRole: 'line_meter', from: '2026-04-01T08:00' }
    expect(buildForm(attachFields('tank'), values)).not.toHaveProperty('meterRole')
    expect(buildForm(attachFields('irrigation_line'), { ...values, targetType: 'irrigation_line' })).toHaveProperty('meterRole')
  })
  it('warns that the API key is shown only once', () => {
    const h = renderToString(<ApiKeyNotice serial="S-1" apiKey="secret-key" locale="en" onClose={() => {}} />)
    expect(h).toContain('secret-key')
    expect(h).toContain('only once')
  })
  it('uses reference-lists device types including GPS trackers and has EN/ID labels', () => {
    const fields = registerFields(DEVICE_TYPES)
    const typeField = fields.find((f) => f.key === 'deviceTypeCode')
    expect(typeField?.options).toHaveLength(19)
    expect(typeField?.options).toContain('ANIMAL_COLLAR')
    expect(typeField?.options).toContain('TRACTOR_TRACKER')
    expect(en['opt.deviceTypeCode.ANIMAL_COLLAR']).toBe('Animal GPS collar')
    expect(id['opt.deviceTypeCode.ANIMAL_COLLAR']).toBe('Kalung GPS ternak')
    expect(en['opt.deviceTypeCode.TRACTOR_TRACKER']).toBe('Tractor GPS tracker')
    expect(id['opt.deviceTypeCode.TRACTOR_TRACKER']).toBe('Pelacak GPS traktor')
  })
  it('pairs ANIMAL_COLLAR to active animals and TRACTOR_TRACKER to active non-retired tractor/vehicle equipment', async () => {
    expect(attachFields('', 'ANIMAL_COLLAR').find((f) => f.key === 'targetType')?.options).toEqual(['animal'])
    expect(attachFields('', 'ANIMAL_COLLAR').some((f) => f.key === 'meterRole')).toBe(false)
    expect(attachFields('', 'TRACTOR_TRACKER').find((f) => f.key === 'targetType')?.options).toEqual(['equipment'])
    expect(attachFields('', 'TRACTOR_TRACKER').some((f) => f.key === 'meterRole')).toBe(false)

    const noop = async () => []
    const from = {
      tanks: noop, coldRooms: noop, pens: noop, invWarehouses: noop, pumps: noop, waterUnits: noop, digesters: noop,
      livestockAnimals: async () => [
        { id: 'a1', tag: 'COW-01', status: 'active' },
        { id: 'a2', tag: 'COW-02', status: 'sold' },
      ],
      equipment: async () => [
        { id: 'e1', code: 'TR-1', name: 'Tractor 1', category: 'tractor', status: 'operational' },
        { id: 'e2', code: 'TR-2', name: 'Old Tractor', category: 'tractor', status: 'retired' },
        { id: 'e3', code: 'SP-1', name: 'Sprayer', category: 'sprayer', status: 'operational' },
        { id: 'e4', code: 'VH-1', name: 'Utility Truck', category: 'vehicle', status: 'operational' },
      ],
    }
    const animals = await loadRows('animal', 'f1', from)
    expect(animals).toEqual([{ id: 'a1', code: 'COW-01', name: 'COW-01' }])
    const equip = await loadRows('equipment', 'f1', from)
    expect(equip).toEqual([
      { id: 'e1', code: 'TR-1', name: 'Tractor 1' },
      { id: 'e4', code: 'VH-1', name: 'Utility Truck' },
    ])
  })
})
