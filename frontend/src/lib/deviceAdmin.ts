import type { FieldSpec } from './forms'

export const DEVICE_TYPES = ['WEATHER_STATION', 'SOIL_PROBE', 'FLOW_METER', 'WATER_METER', 'TANK_LEVEL', 'WATER_QUALITY', 'PUMP_MONITOR',
  'RAIN_GAUGE', 'WIND_SENSOR', 'SUNLIGHT_SENSOR', 'PEN_CLIMATE', 'ANIMAL_SCALE', 'EGG_COUNTER', 'SILO_SENSOR', 'COLD_ROOM_SENSOR', 'FUEL_TANK', 'BIOGAS_METER',
  'ANIMAL_COLLAR', 'TRACTOR_TRACKER']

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

export const PLACE_TARGETS = ['zone', 'irrigation_line', 'tank', 'cold_room', 'herd_pen', 'warehouse', 'pump', 'water_unit', 'biogas_digester'] as const
export const ALL_TARGETS = [...PLACE_TARGETS, 'animal', 'equipment'] as const

export const ATTACH_FIELDS: FieldSpec[] = [
  { key: 'targetType', kind: 'select', options: [...ALL_TARGETS] },
  { key: 'targetId', kind: 'select' },
  { key: 'meterRole', kind: 'select', options: ['line_meter', 'zone_meter'], optional: true },
  { key: 'from', kind: 'datetime' },
]

/** Allowed attachment targets for a device type (matches backend pairing guards). */
export function attachTargetTypesForDevice(typeCode?: string): string[] {
  if (typeCode === 'ANIMAL_COLLAR') return ['animal']
  if (typeCode === 'TRACTOR_TRACKER') return ['equipment']
  if (typeCode === 'BIOGAS_METER') return ['biogas_digester']
  return PLACE_TARGETS.filter((t) => t !== 'biogas_digester')
}

/** A meter role only means something for water: on fields and water lines. */
export function attachFields(targetType: string, deviceTypeCode?: string): FieldSpec[] {
  const metered = (targetType === '' || targetType === 'zone' || targetType === 'irrigation_line')
    && deviceTypeCode !== 'ANIMAL_COLLAR'
    && deviceTypeCode !== 'TRACTOR_TRACKER'
    && deviceTypeCode !== 'BIOGAS_METER'
  const allowedTargets = deviceTypeCode ? attachTargetTypesForDevice(deviceTypeCode) : [...ALL_TARGETS]
  return ATTACH_FIELDS
    .filter((f) => metered || f.key !== 'meterRole')
    .map((f) => (f.key === 'targetType' ? { ...f, options: allowedTargets } : f))
}
