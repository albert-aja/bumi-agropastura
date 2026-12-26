import type { Quality, ReadingRequest, Source } from '../types/api'

export interface FieldState { value: string; source: Source; quality: Exclude<Quality, 'missing'> }

export const blank = (): FieldState => ({ value: '', source: 'manual', quality: 'measured' })

/** A stored value with its provenance. A missing value leaves the field blank, ready for a person's reading. */
export function fromReading(value: number | null | undefined, source: Source | null | undefined, quality: Quality | null | undefined): FieldState {
  if (value == null || source == null || quality == null || quality === 'missing') return blank()
  return { value: String(value), source, quality }
}

export const isApiEstimate = (f: FieldState) => f.source === 'weather_api' && f.quality === 'imported'

/** Typing over an API estimate makes it the person's own measurement. */
export const edit = (f: FieldState, value: string): FieldState =>
  isApiEstimate(f) ? { value, source: 'manual', quality: 'measured' } : { ...f, value }

export const waterV2Fields = [
  { key: 'tempMinC', prefix: 'tempMin', unit: '°C' },
  { key: 'rhMeanPct', prefix: 'rhMean', unit: '%', min: 0, max: 100 },
  { key: 'et0ForecastMm', prefix: 'et0Forecast', unit: 'mm', min: 0 },
] as const

export type WaterV2Draft = Partial<Record<typeof waterV2Fields[number]['key'], FieldState>>

export function waterV2ReadingPatch(draft: WaterV2Draft): Partial<ReadingRequest> {
  const patch: Partial<ReadingRequest> = {}
  for (const { key, prefix } of waterV2Fields) {
    const field = draft[key]
    if (!field) continue
    const value = field.value.trim() === '' ? null : Number(field.value)
    patch[key] = value
    patch[`${prefix}Source`] = field.source
    patch[`${prefix}Quality`] = value === null ? 'missing' : field.quality
  }
  return patch
}
