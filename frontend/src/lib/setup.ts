import type { Role } from '../types/api'
import type { FieldSpec } from './forms'

export type SetupAction = 'event' | 'plan' | 'baseline' | 'attributes' | 'location' | 'treatment'

const SOURCES = ['manual', 'weather_api', 'simulated', 'iot_sensor']
const zoneId: FieldSpec = { key: 'zoneId', kind: 'select' }

export const SETUP: Record<SetupAction, { role: Role; fields: FieldSpec[] }> = {
  event: {
    role: 'field_operator',
    fields: [
      zoneId,
      { key: 'irrigationLineId', kind: 'select' },
      { key: 'eventDate', kind: 'date' },
      { key: 'durationMin', kind: 'number', min: 0 },
      { key: 'volumeL', kind: 'number', min: 0, optional: true },
      { key: 'source', kind: 'select', options: SOURCES },
      { key: 'quality', kind: 'select', options: ['measured', 'imported', 'estimated', 'carried_forward'] },
    ],
  },
  plan: {
    role: 'supervisor',
    fields: [
      zoneId,
      { key: 'irrigationLineId', kind: 'select', optional: true },
      { key: 'planDate', kind: 'date' },
      { key: 'plannedDepthMm', kind: 'number', min: 0 },
      { key: 'note', kind: 'text', optional: true },
    ],
  },
  baseline: {
    role: 'supervisor',
    fields: [
      zoneId,
      { key: 'asOfDate', kind: 'date' },
      { key: 'storageMm', kind: 'number', min: 0 },
      { key: 'source', kind: 'select', options: SOURCES },
      { key: 'quality', kind: 'select', options: ['measured', 'imported', 'estimated'] },
    ],
  },
  attributes: {
    role: 'manager',
    fields: [
      zoneId,
      { key: 'effectiveFrom', kind: 'date' },
      { key: 'exposureIndex', kind: 'number', min: 0.001 },
      { key: 'fCover', kind: 'number', min: 0, max: 1 },
      { key: 'notes', kind: 'text', optional: true },
    ],
  },
  treatment: {
    role: 'field_operator',
    fields: [
      zoneId,
      { key: 'productName', kind: 'text' },
      { key: 'appliedAt', kind: 'datetime' },
      { key: 'phiDays', kind: 'number', min: 0, max: 3650, integer: true },
      { key: 'notes', kind: 'text', optional: true },
    ],
  },
  location: {
    role: 'manager',
    fields: [
      { key: 'latitude', kind: 'number', min: -90, max: 90, optional: true },
      { key: 'longitude', kind: 'number', min: -180, max: 180, optional: true },
      { key: 'elevationM', kind: 'number', optional: true },
    ],
  },
}

/** Latitude and longitude go together; at least one thing must change. */
export const locationReady = (b: Record<string, unknown>) =>
  ('latitude' in b) === ('longitude' in b) && Object.keys(b).length > 0
