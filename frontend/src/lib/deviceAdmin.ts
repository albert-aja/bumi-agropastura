import type { FieldSpec } from './forms'

export const DEVICE_TYPES = ['WEATHER_STATION', 'SOIL_PROBE', 'FLOW_METER']

export const REGISTER_FIELDS: FieldSpec[] = [
  { key: 'serial', kind: 'text' },
  { key: 'name', kind: 'text' },
  { key: 'deviceTypeCode', kind: 'select', options: DEVICE_TYPES },
  { key: 'simulated', kind: 'checkbox' },
]

export const ATTACH_FIELDS: FieldSpec[] = [
  { key: 'targetType', kind: 'select', options: ['zone', 'irrigation_line', 'tank', 'cold_room', 'herd_pen', 'warehouse', 'pump'] },
  { key: 'targetId', kind: 'select' },
  { key: 'meterRole', kind: 'select', options: ['line_meter', 'zone_meter'], optional: true },
  { key: 'from', kind: 'datetime' },
]

/** A meter role only means something for water: on fields and water lines. */
export function attachFields(targetType: string): FieldSpec[] {
  const metered = targetType === '' || targetType === 'zone' || targetType === 'irrigation_line'
  return metered ? ATTACH_FIELDS : ATTACH_FIELDS.filter((f) => f.key !== 'meterRole')
}
