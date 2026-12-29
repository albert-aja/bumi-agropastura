import type { FieldSpec } from './forms'

export const DEVICE_TYPES = ['WEATHER_STATION', 'SOIL_PROBE', 'FLOW_METER', 'WATER_METER', 'TANK_LEVEL', 'WATER_QUALITY', 'PUMP_MONITOR',
  'RAIN_GAUGE', 'WIND_SENSOR', 'SUNLIGHT_SENSOR', 'PEN_CLIMATE', 'ANIMAL_SCALE', 'EGG_COUNTER', 'SILO_SENSOR', 'COLD_ROOM_SENSOR', 'FUEL_TANK', 'BIOGAS_METER']

export const REGISTER_FIELDS: FieldSpec[] = [
  { key: 'serial', kind: 'text' },
  { key: 'name', kind: 'text' },
  { key: 'deviceTypeCode', kind: 'select', options: DEVICE_TYPES },
  { key: 'simulated', kind: 'checkbox' },
]

/** Builds register form fields from API reference-lists device types (falls back to DEVICE_TYPES while loading). */
export function registerFields(deviceTypes?: readonly string[]): FieldSpec[] {
  const options = deviceTypes && deviceTypes.length > 0 ? [...deviceTypes] : DEVICE_TYPES
  return REGISTER_FIELDS.map((f) => (f.key === 'deviceTypeCode' ? { ...f, options } : f))
}

export const ATTACH_FIELDS: FieldSpec[] = [
  { key: 'targetType', kind: 'select', options: ['zone', 'irrigation_line', 'tank', 'cold_room', 'herd_pen', 'warehouse', 'pump', 'water_unit', 'biogas_digester'] },
  { key: 'targetId', kind: 'select' },
  { key: 'meterRole', kind: 'select', options: ['line_meter', 'zone_meter'], optional: true },
  { key: 'from', kind: 'datetime' },
]

/** A meter role only means something for water: on fields and water lines. */
export function attachFields(targetType: string): FieldSpec[] {
  const metered = targetType === '' || targetType === 'zone' || targetType === 'irrigation_line'
  return metered ? ATTACH_FIELDS : ATTACH_FIELDS.filter((f) => f.key !== 'meterRole')
}
