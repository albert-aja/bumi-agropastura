import type { Role } from '../types/api'
import type { FieldSpec } from './forms'

export type SetupAction = 'event' | 'plan' | 'baseline' | 'attributes' | 'location' |
  'soilTest' | 'lineAttributes' | 'powerSupply' | 'powerLimit' | 'powerLoad' | 'treatment'

const SOURCES = ['manual', 'weather_api', 'simulated', 'iot_sensor']
const zoneId: FieldSpec = { key: 'zoneId', kind: 'select' }

export const SETUP: Record<SetupAction, { role: Role; fields: FieldSpec[] }> = {
  event: {
    role: 'field_operator',
    fields: [
      zoneId,
      { key: 'irrigationLineId', kind: 'select', dependsOn: 'zoneId' },
      { key: 'eventDate', kind: 'date' },
      { key: 'startTime', kind: 'time', optional: true },
      { key: 'durationMin', kind: 'number', min: 0, max: 1440 },
      { key: 'volumeL', kind: 'number', min: 0, optional: true },
      { key: 'source', kind: 'select', options: SOURCES },
      { key: 'quality', kind: 'select', options: ['measured', 'imported', 'estimated', 'carried_forward'] },
    ],
  },
  plan: {
    role: 'supervisor',
    fields: [
      zoneId,
      { key: 'irrigationLineId', kind: 'select', optional: true, dependsOn: 'zoneId' },
      { key: 'planDate', kind: 'date' },
      { key: 'plannedDepthMm', kind: 'number', min: 0 },
      { key: 'startTime', kind: 'time', optional: true },
      { key: 'durationMin', kind: 'number', min: 0.1, max: 1440, optional: true },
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
  soilTest: {
    role: 'supervisor',
    fields: [
      zoneId,
      { key: 'sampleDate', kind: 'date' },
      { key: 'ecEDsM', kind: 'number', min: 0, max: 999 },
      { key: 'source', kind: 'select', options: SOURCES },
      { key: 'quality', kind: 'select', options: ['measured', 'imported', 'estimated'] },
      { key: 'notes', kind: 'text', optional: true },
    ],
  },
  lineAttributes: {
    role: 'manager',
    fields: [
      { key: 'irrigationLineId', kind: 'select' },
      { key: 'effectiveFrom', kind: 'date' },
      { key: 'method', kind: 'select', options: ['drip', 'micro_sprinkler', 'sprinkler', 'furrow', 'flood'] },
      { key: 'wettedFraction', kind: 'number', min: 0.001, max: 1, optional: true },
      { key: 'waterEcDsM', kind: 'number', min: 0, optional: true },
      { key: 'nominalPressureKpa', kind: 'number', min: 0.1, max: 999999, optional: true },
      { key: 'notes', kind: 'text', optional: true },
    ],
  },
  powerSupply: {
    role: 'manager',
    fields: [
      { key: 'code', kind: 'text', maxLength: 40 },
      { key: 'name', kind: 'text', maxLength: 120 },
      { key: 'effectiveFrom', kind: 'date' },
      { key: 'maxPowerW', kind: 'number', min: 0.1, max: 99999999999 },
    ],
  },
  powerLimit: {
    role: 'manager',
    fields: [
      { key: 'supplyId', kind: 'select' },
      { key: 'effectiveFrom', kind: 'date' },
      { key: 'maxPowerW', kind: 'number', min: 0.1, max: 99999999999 },
    ],
  },
  powerLoad: {
    role: 'manager',
    fields: [
      { key: 'supplyId', kind: 'select' },
      { key: 'pumpId', kind: 'select' },
      { key: 'effectiveFrom', kind: 'date' },
      { key: 'ratedPowerW', kind: 'number', min: 0.1, max: 99999999999 },
    ],
  },
}

/** Latitude and longitude go together; at least one thing must change. */
export const locationReady = (b: Record<string, unknown>) =>
  ('latitude' in b) === ('longitude' in b) && Object.keys(b).length > 0

export const planReady = (b: Record<string, unknown>) =>
  'startTime' in b ? 'durationMin' in b && 'irrigationLineId' in b : !('durationMin' in b)
