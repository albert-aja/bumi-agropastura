/** Field-driven forms: what each field is and how the typed text becomes a request body. */
export interface FieldSpec {
  key: string
  kind: 'text' | 'number' | 'date' | 'datetime' | 'select' | 'checkbox'
  optional?: boolean
  min?: number
  max?: number
  /** For selects whose choices come from data, the caller supplies them by this key. */
  options?: string[]
}

export type Body = Record<string, string | number | boolean>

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
    if (f.kind === 'number') {
      const n = Number(raw)
      if (!Number.isFinite(n) || (f.min !== undefined && n < f.min) || (f.max !== undefined && n > f.max)) return null
      body[f.key] = n
    } else if (f.kind === 'datetime') {
      const at = new Date(raw)
      if (Number.isNaN(at.getTime())) return null
      body[f.key] = at.toISOString()
    } else body[f.key] = raw
  }
  return body
}
