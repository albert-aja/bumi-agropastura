import { useEffect, useState, type FormEvent } from 'react'
import { t, type Locale } from '../i18n'
import { api } from '../api/client'
import type { FireSettings } from '../types/api'
import { Button, Card, Notice } from './ui'

export const FIRE_DEFAULTS = { radiusKm: '10', watchDays: '7', highDays: '14' }
type Values = typeof FIRE_DEFAULTS

/** Same limits as the server, so a bad value is caught before sending. Returns the message key or null. */
export function settingsError(v: Values): string | null {
  const radius = Number(v.radiusKm), watch = Number(v.watchDays), high = Number(v.highDays)
  if (v.radiusKm.trim() === '' || !Number.isFinite(radius) || radius < 1 || radius > 50) return 'invalidRadius'
  if (!Number.isInteger(watch) || !Number.isInteger(high) || v.watchDays.trim() === '' || v.highDays.trim() === ''
    || watch < 1 || high < 2 || high > 60 || watch >= high) return 'invalidDays'
  return null
}

const toValues = (s: FireSettings): Values =>
  ({ radiusKm: String(s.radiusKm), watchDays: String(s.watchDays), highDays: String(s.highDays) })

export function FireSettingsForm({ settings, values, locale, when, message, busy, onChange, onSubmit, onDefaults }: {
  settings: FireSettings; values: Values; locale: Locale; when: (iso: string) => string
  message?: { tone: 'ok' | 'error'; text: string }; busy?: boolean
  onChange: (v: Values) => void; onSubmit: (e: FormEvent) => void; onDefaults: () => void
}) {
  const tr = (key: string, params?: Record<string, string | number>) => t(locale, `fire.settings.${key}`, params)
  const ro = !settings.canEdit
  const field = (key: keyof Values, label: string, props: { min: number; max: number; step: string }) => (
    <label>{tr(label)}<input type="number" {...props} required readOnly={ro} disabled={ro} value={values[key]}
      onChange={(e) => onChange({ ...values, [key]: e.target.value })} /></label>
  )
  return (
    <Card>
      <h3>{tr('title')}</h3>
      <p className="muted">{tr('scope')}</p>
      <form className="grid gap-3 md:grid-cols-3" onSubmit={onSubmit}>
        {field('radiusKm', 'radius', { min: 1, max: 50, step: '0.1' })}
        {field('watchDays', 'watch', { min: 1, max: 59, step: '1' })}
        {field('highDays', 'high', { min: 2, max: 60, step: '1' })}
        {!ro && (
          <div className="flex gap-2">
            <Button variant="primary" type="submit" disabled={busy}>{tr('save')}</Button>
            <Button onClick={onDefaults} disabled={busy}>{tr('defaults')}</Button>
          </div>
        )}
      </form>
      <p className="muted">{tr('radiusNote')}</p>
      <p className="muted">
        {settings.isDefault ? tr('isDefault') : settings.updatedAt && tr('updated', { time: when(settings.updatedAt) })}
      </p>
      {ro && <p className="muted">{tr('readOnly')}</p>}
      {message && (message.tone === 'error' ? <Notice tone="error">{message.text}</Notice> : <p role="status">{message.text}</p>)}
    </Card>
  )
}

export default function FireSettingsCard({ farmId, locale, when, onSaved }: {
  farmId: string; locale: Locale; when: (iso: string) => string; onSaved: () => void
}) {
  const [settings, setSettings] = useState<FireSettings>()
  const [values, setValues] = useState<Values>(FIRE_DEFAULTS)
  const [message, setMessage] = useState<{ tone: 'ok' | 'error'; text: string }>()
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    let cancelled = false
    setSettings(undefined)
    setMessage(undefined)
    api.fireSettings(farmId)
      .then((s) => { if (!cancelled) { setSettings(s); setValues(toValues(s)) } })
      .catch(() => { /* an older server has no settings; the page still works */ })
    return () => { cancelled = true }
  }, [farmId])

  if (!settings) return null

  const save = (v: Values) => {
    const bad = settingsError(v)
    if (bad) { setMessage({ tone: 'error', text: t(locale, `fire.settings.${bad}`) }); return }
    setBusy(true)
    setMessage(undefined)
    api.saveFireSettings(farmId, { radiusKm: Number(v.radiusKm), watchDays: Number(v.watchDays), highDays: Number(v.highDays) })
      .then((s) => {
        setSettings(s); setValues(toValues(s))
        setMessage({ tone: 'ok', text: t(locale, 'fire.settings.saved') })
        onSaved()
      })
      .catch((e) => setMessage({ tone: 'error', text: e instanceof Error ? e.message : String(e) }))
      .finally(() => setBusy(false))
  }

  return (
    <FireSettingsForm settings={settings} values={values} locale={locale} when={when} message={message} busy={busy}
      onChange={setValues} onSubmit={(e) => { e.preventDefault(); save(values) }}
      onDefaults={() => { setValues(FIRE_DEFAULTS); save(FIRE_DEFAULTS) }} />
  )
}
