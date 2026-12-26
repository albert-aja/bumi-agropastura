/** Field-driven forms: what each field is and how the typed text becomes a request body. */
export interface FieldSpec {
  key: string
  kind: 'text' | 'number' | 'date' | 'time' | 'datetime' | 'select' | 'checkbox'
  optional?: boolean
  min?: number
  max?: number
  maxLength?: number
  /** Reset this field when its parent choice changes. */
  dependsOn?: string
  /** A number that must be whole. */
  integer?: boolean
  /** For selects whose choices come from data, the caller supplies them by this key. */
  options?: string[]
}

export type Body = { [key: string]: string | number | boolean | Body[] }

/** A repeatable group of rows sent as an array under `key`. */
export interface LinesSpec { key: string; fields: FieldSpec[]; min: number }

export function buildLines(spec: LinesSpec, rows: Record<string, string>[]): Body[] | null {
  const built = rows.map((r) => buildForm(spec.fields, r))
  return rows.length >= spec.min && built.every((b) => b !== null) ? (built as Body[]) : null
}

/**
 * Null while a required field is blank or a number is unusable or out of range.
 * A blank field is left out, never sent as 0 or ''.
 */
export function buildForm(fields: FieldSpec[], values: Record<string, string>): Body | null {
  const body: Body = {}
  for (const f of fields) {
    if (f.kind === 'checkbox') {
      body[f.key] = values[f.key] === 'true'
      continue
    }
    const raw = (values[f.key] ?? '').trim()
    if (!raw) {
      if (f.optional) continue
      return null
    }
    if (f.maxLength !== undefined && raw.length > f.maxLength) return null
    if (f.kind === 'number') {
      const n = Number(raw)
      if (!Number.isFinite(n) || (f.integer && !Number.isInteger(n)) || (f.min !== undefined && n < f.min) || (f.max !== undefined && n > f.max)) return null
      body[f.key] = n
    } else if (f.kind === 'datetime') {
      const at = new Date(raw)
      if (Number.isNaN(at.getTime())) return null
      body[f.key] = at.toISOString()
    } else body[f.key] = raw
  }
  return body
}
