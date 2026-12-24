import type { FieldSpec } from './forms'

export const DEVICE_TYPES = ['WEATHER_STATION', 'SOIL_PROBE', 'FLOW_METER']

export const REGISTER_FIELDS: FieldSpec[] = [
  { key: 'serial', kind: 'text' },
  { key: 'name', kind: 'text' },
  { key: 'deviceTypeCode', kind: 'select', options: DEVICE_TYPES },
  { key: 'simulated', kind: 'checkbox' },
]

/** Pumps are accepted by the API but no endpoint lists them, so they are not offered. */
export const ATTACH_FIELDS: FieldSpec[] = [
  { key: 'targetType', kind: 'select', options: ['zone', 'irrigation_line'] },
  { key: 'targetId', kind: 'select' },
  { key: 'meterRole', kind: 'select', options: ['line_meter', 'zone_meter'], optional: true },
  { key: 'from', kind: 'datetime' },
]
