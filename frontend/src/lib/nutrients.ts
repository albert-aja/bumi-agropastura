import type { FertPolicy, Role } from '../types/api'
import type { FieldSpec } from './forms'

export type NutrientAction = 'entry' | 'plan' | 'policy'

const kg = (key: string): FieldSpec => ({ key, kind: 'number', min: 0 })
const range = (key: string, min: number, max: number): FieldSpec => ({ key, kind: 'number', min, max })
const date = (key: string): FieldSpec => ({ key, kind: 'date' })
const block: FieldSpec = { key: 'blockId', kind: 'select' }

/** The server checks the same ranges; these only keep Save disabled until the values can pass. */
export const NUTRIENT: Record<NutrientAction, { role: Role; fields: FieldSpec[] }> = {
  entry: {
    role: 'supervisor',
    fields: [
      block,
      { key: 'zoneId', kind: 'select', optional: true },
      { key: 'kind', kind: 'select', options: ['soil_baseline', 'purchased_input', 'crop_removal'] },
      date('entryDate'),
      kg('nKg'), kg('pKg'), kg('kKg'),
      { key: 'pkUnit', kind: 'select', options: ['element', 'oxide'], optional: true },
      { key: 'note', kind: 'text', optional: true },
    ],
  },
  plan: {
    role: 'manager',
    fields: [block, { key: 'season', kind: 'text' }, date('startsOn'), date('endsOn'), kg('nKg'), kg('pKg'), kg('kKg')],
  },
  policy: {
    role: 'manager',
    fields: [
      date('effectiveFrom'),
      range('minDaysSolid', 1, 365), range('minDaysLiquid', 1, 365),
      range('maxTemperatureC', 20, 80), range('maxMoisturePct', 10, 95), range('maxCnRatio', 5, 60),
      range('nLossPctSolid', 0, 90), range('nLossPctLiquid', 0, 90),
      { key: 'reviewerName', kind: 'text', optional: true },
      { key: 'reviewedOn', kind: 'date', optional: true },
      { key: 'note', kind: 'text', optional: true },
    ],
  },
}

/** A new version starts from the values in force; the reviewer is never carried over. */
export function policyInitial(p: FertPolicy, today: string): Record<string, string> {
  const keys = ['minDaysSolid', 'minDaysLiquid', 'maxTemperatureC', 'maxMoisturePct', 'maxCnRatio',
    'nLossPctSolid', 'nLossPctLiquid'] as const
  return { effectiveFrom: today, ...Object.fromEntries(keys.map((k) => [k, String(p[k])])) }
}
