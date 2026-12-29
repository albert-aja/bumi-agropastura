import { useRef, useState, type FormEvent } from 'react'
import { t, type Locale } from '../i18n'
import { newKey } from '../lib/idempotency'
import { buildForm, buildLines, type Body, type FieldSpec, type LinesSpec } from '../lib/forms'
import { Button, Notice, useConfirm } from './ui'

export type Choices = Record<string, [value: string, label: string][]>

interface Props {
  /** Prefix of the field labels: `${prefix}.${key}`. */
  prefix: string
  fields: FieldSpec[]
  locale: Locale
  choices?: Choices
  lines?: LinesSpec
  initial?: Record<string, string>
  /** Extra check across fields; false keeps Save disabled. */
  ready?: (body: Body) => boolean
  /** Lets the parent react to picks, e.g. load the list that depends on another field. */
  onValues?: (values: Record<string, string>) => void
  submitLabel?: string
  /** A question to confirm before this body is sent; return null to send without asking. */
  confirm?: (body: Body) => string | null
  onSubmit: (body: Body, idempotencyKey: string) => Promise<unknown>
}

export default function ApiForm({ prefix, fields, locale, choices = {}, lines, initial = {}, ready, onValues, submitLabel, confirm, onSubmit }: Props) {
  const [ask, dialog] = useConfirm(locale)
  const [values, setValues] = useState<Record<string, string>>(initial)
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState('')
  const [done, setDone] = useState(false)
  // same content keeps the same key, so pressing Save again after a lost reply cannot post twice
  const sent = useRef({ body: '', key: '' })
  const [rows, setRows] = useState<Record<string, string>[]>(lines ? Array(lines.min).fill({}) : [])
  const head = buildForm(fields, values)
  const tail = lines ? buildLines(lines, rows) : null
  const body: Body | null = !lines ? head : head && tail ? { ...head, [lines.key]: tail } : null
  const ok = body !== null && (ready ? ready(body) : true)

  const set = (key: string, value: string) => {
    const next = { ...values, [key]: value }
    for (const field of fields) {
      if (field.dependsOn === key) delete next[field.key]
    }
    setValues(next)
    setDone(false)
    onValues?.(next)
  }

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!body || !ok) return
    const question = confirm?.(body)
    if (question && !(await ask(question))) return
    const text = JSON.stringify(body)
    if (sent.current.body !== text) sent.current = { body: text, key: newKey() }
    setBusy(true); setErr(''); setDone(false)
    try {
      await onSubmit(body, sent.current.key)
      sent.current = { body: '', key: '' }
      setValues(initial)
      setRows(lines ? Array(lines.min).fill({}) : [])
      onValues?.(initial)
      setDone(true)
    } catch (x) {
      setErr(x instanceof Error ? x.message : String(x))
    } finally {
      setBusy(false)
    }
  }

  const optionLabel = (key: string, value: string) => t(locale, `opt.${key}.${value}`)

  const field = (f: FieldSpec, current: Record<string, string>, change: (key: string, value: string) => void) => {
        const list = f.options?.map((o) => [o, optionLabel(f.key, o)] as const) ?? choices[f.key] ?? []
        const label = `${t(locale, `${prefix}.${f.key}`)}${f.optional ? ` (${t(locale, 'common.optional')})` : ''}`
        if (f.kind === 'checkbox') {
          return (
            <label key={f.key} className="map-inline-check">
              <input type="checkbox" checked={current[f.key] === 'true'} onChange={(e) => change(f.key, String(e.target.checked))} />
              {t(locale, `${prefix}.${f.key}`)}
            </label>
          )
        }
        return (
          <label key={f.key}>
            {label}
            {f.kind === 'select' ? (
              <select value={current[f.key] ?? ''} onChange={(e) => change(f.key, e.target.value)}>
                <option value="">{t(locale, 'common.none')}</option>
                {list.map(([value, text]) => <option key={value} value={value}>{text}</option>)}
              </select>
            ) : (
              <input
                type={f.kind === 'datetime' ? 'datetime-local' : f.kind}
                step={f.kind === 'number' ? 'any' : undefined}
                min={f.min}
                max={f.max}
                maxLength={f.maxLength}
                value={current[f.key] ?? ''}
                onChange={(e) => change(f.key, e.target.value)}
              />
            )}
          </label>
        )
  }

  return (
    <form className="form-grid" onSubmit={submit}>
      {fields.map((f) => field(f, values, set))}
      {lines && rows.map((row, i) => (
        <fieldset key={i} className="form-line">
          <legend>{t(locale, `${prefix}.${lines.key}`)} {i + 1}</legend>
          {lines.fields.map((f) => field(f, row, (key, value) => {
            setDone(false)
            setRows((all) => all.map((r, n) => (n === i ? { ...r, [key]: value } : r)))
          }))}
          {rows.length > lines.min && (
            <Button onClick={() => setRows((all) => all.filter((_, n) => n !== i))}>{t(locale, 'form.removeLine')}</Button>
          )}
        </fieldset>
      ))}
      {lines && <Button onClick={() => setRows((all) => [...all, {}])}>{t(locale, 'form.addLine')}</Button>}
      <Button type="submit" variant="primary" disabled={busy || !ok}>{busy ? t(locale, 'common.saving') : submitLabel ?? t(locale, 'common.save')}</Button>
      {err && <Notice tone="error">{err}</Notice>}
      {done && <span className="text-ok" role="status">{t(locale, 'form.saved')}</span>}
      {dialog}
    </form>
  )
}
