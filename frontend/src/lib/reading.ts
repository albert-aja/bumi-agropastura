import type { Quality, Source } from '../types/api'

export interface FieldState { value: string; source: Source; quality: Exclude<Quality, 'missing'> }

export const blank = (): FieldState => ({ value: '', source: 'manual', quality: 'measured' })

/** A stored value with its provenance. A missing value leaves the field blank, ready for a person's reading. */
export function fromReading(value: number | null, source: Source | null, quality: Quality | null): FieldState {
  if (value == null || source == null || quality == null || quality === 'missing') return blank()
  return { value: String(value), source, quality }
}

export const isApiEstimate = (f: FieldState) => f.source === 'weather_api' && f.quality === 'imported'

/** Typing over an API estimate makes it the person's own measurement. */
export const edit = (f: FieldState, value: string): FieldState =>
  isApiEstimate(f) ? { value, source: 'manual', quality: 'measured' } : { ...f, value }
