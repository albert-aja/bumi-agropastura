import { useRef, useState, type FormEvent } from 'react'
import { t, type Locale } from '../i18n'
import { buildForm, type Body, type FieldSpec } from '../lib/forms'

export type Choices = Record<string, [value: string, label: string][]>

interface Props {
  /** Prefix of the field labels: `${prefix}.${key}`. */
  prefix: string
  fields: FieldSpec[]
  locale: Locale
  choices?: Choices
  initial?: Record<string, string>
  /** Extra check across fields; false keeps Save disabled. */
  ready?: (body: Body) => boolean
  /** Lets the parent react to picks, e.g. load the list that depends on another field. */
  onValues?: (values: Record<string, string>) => void
  submitLabel?: string
  onSubmit: (body: Body, idempotencyKey: string) => Promise<unknown>
}

export default function ApiForm({ prefix, fields, locale, choices = {}, initial = {}, ready, onValues, submitLabel, onSubmit }: Props) {
  const [values, setValues] = useState<Record<string, string>>(initial)
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState('')
  const [done, setDone] = useState(false)
  // same content keeps the same key, so pressing Save again after a lost reply cannot post twice
  const sent = useRef({ body: '', key: '' })
  const body = buildForm(fields, values)
  const ok = body !== null && (ready ? ready(body) : true)

  const set = (key: string, value: string) => {
    const next = { ...values, [key]: value }
    setValues(next)
    setDone(false)
    onValues?.(next)
  }

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!body || !ok) return
    const text = JSON.stringify(body)
    if (sent.current.body !== text) sent.current = { body: text, key: crypto.randomUUID() }
    setBusy(true); setErr(''); setDone(false)
    try {
      await onSubmit(body, sent.current.key)
      sent.current = { body: '', key: '' }
      setValues(initial)
      onValues?.(initial)
      setDone(true)
    } catch (x) {
      setErr(x instanceof Error ? x.message : String(x))
    } finally {
      setBusy(false)
    }
  }

  const optionLabel = (key: string, value: string) => t(locale, `opt.${key}.${value}`)

  return (
    <form className="label-controls" onSubmit={submit}>
      {fields.map((f) => {
        const list = f.options?.map((o) => [o, optionLabel(f.key, o)] as const) ?? choices[f.key] ?? []
        const label = `${t(locale, `${prefix}.${f.key}`)}${f.optional ? ` (${t(locale, 'common.optional')})` : ''}`
        if (f.kind === 'checkbox') {
          return (
            <label key={f.key} className="map-inline-check">
              <input type="checkbox" checked={values[f.key] === 'true'} onChange={(e) => set(f.key, String(e.target.checked))} />
              {t(locale, `${prefix}.${f.key}`)}
            </label>
          )
        }
        return (
          <label key={f.key}>
            {label}
            {f.kind === 'select' ? (
              <select value={values[f.key] ?? ''} onChange={(e) => set(f.key, e.target.value)}>
                <option value="">{t(locale, 'common.none')}</option>
                {list.map(([value, text]) => <option key={value} value={value}>{text}</option>)}
              </select>
            ) : (
              <input
                type={f.kind === 'datetime' ? 'datetime-local' : f.kind}
                step={f.kind === 'number' ? 'any' : undefined}
                min={f.min}
                max={f.max}
                value={values[f.key] ?? ''}
                onChange={(e) => set(f.key, e.target.value)}
              />
            )}
          </label>
        )
      })}
      <button type="submit" disabled={busy || !ok}>{busy ? t(locale, 'common.saving') : submitLabel ?? t(locale, 'common.save')}</button>
      {err && <div className="error">{err}</div>}
      {done && <span>{t(locale, 'form.saved')}</span>}
    </form>
  )
}
