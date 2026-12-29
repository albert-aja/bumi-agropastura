import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import type { Quality, RunResult, Source } from '../types/api'
import { Badge, Button, DateInput, Notice, useToast } from './ui'
import { formatEnumLabel } from '../lib/format'
import { blank, edit, fromReading, isApiEstimate, waterV2Fields, waterV2ReadingPatch, type FieldState, type WaterV2Draft } from '../lib/reading'
import { farmTodayIso } from '../lib/farmDate'

const SOURCES: Source[] = ['manual', 'weather_api', 'simulated', 'iot_sensor']
const PRESENT_QUALITIES: Exclude<Quality, 'missing'>[] = ['measured', 'imported', 'estimated', 'carried_forward']


/** Empty value = missing (sent as null + quality 'missing'). It is never sent as 0. */
function Measure({ label, unit, f, set, optional, stored, locale, min, max }: {
  label: string; unit: string; f: FieldState; set: (f: FieldState) => void; optional?: boolean
  min?: number; max?: number
  /** what the server holds for this day */
  stored?: FieldState; locale: Locale
}) {
  const empty = f.value.trim() === ''
  return (
    <div className="measure">
      <label>{label} ({unit}){optional ? ` — ${t(locale, 'input.optional')}` : ''}
        <input type="number" step="0.1" min={min} max={max} value={f.value} placeholder={t(locale, 'input.placeholderMissing')}
               onChange={(e) => set(edit(f, e.target.value))} />
      </label>
      <label className="pill-field">{t(locale, 'input.source')}
        <select value={f.source} onChange={(e) => set({ ...f, source: e.target.value as Source })}>
          {SOURCES.map((s) => <option key={s} value={s}>{formatEnumLabel(s, locale)}</option>)}
        </select>
      </label>
      <label className="pill-field">{t(locale, 'input.quality')}
        {empty ? <input value={t(locale, 'input.qualityMissing')} disabled /> : (
          <select value={f.quality} onChange={(e) => set({ ...f, quality: e.target.value as FieldState['quality'] })}>
            {PRESENT_QUALITIES.map((q) => <option key={q} value={q}>{formatEnumLabel(q, locale)}</option>)}
          </select>
        )}
      </label>
      {stored && isApiEstimate(stored) && (
        <div>
          <Badge>{t(locale, 'input.apiImported')}</Badge>
          <span className="muted">{t(locale, empty ? 'input.apiKept' : isApiEstimate(f) ? 'input.apiOverrideHint' : 'input.apiOverriding')}</span>
        </div>
      )}
    </div>
  )
}

const num = (f: FieldState) => (f.value.trim() === '' ? null : Number(f.value))

export default function DailyInputForm({ farmId, zoneId, canRun, onRun, locale = 'en', timeZone }: {
  farmId: string
  zoneId: string
  canRun: boolean
  onRun: (r: RunResult) => void
  locale?: Locale
  timeZone?: string
}) {
  const [date, setDate] = useState(farmTodayIso(timeZone))
  const [rain, setRain] = useState(blank())
  const [temp, setTemp] = useState(blank())
  const [et0, setEt0] = useState(blank())
  const [soil, setSoil] = useState(blank())
  const [stored, setStored] = useState<{ rain?: FieldState; temp?: FieldState; et0?: FieldState }>({})
  const [waterV2Stored, setWaterV2Stored] = useState<WaterV2Draft>({})
  const [waterV2Draft, setWaterV2Draft] = useState<WaterV2Draft>({})
  const [loading, setLoading] = useState(true)
  const [saved, setSaved] = useState(0)
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState('')
  const [msg, setMsg] = useState('')

  // show what the day already holds, so an API estimate is not mistaken for an empty field
  useEffect(() => {
    let current = true
    setLoading(true); setStored({}); setRain(blank()); setTemp(blank()); setEt0(blank()); setSoil(blank())
    setWaterV2Stored({}); setWaterV2Draft({})
    api.currentReading(farmId, zoneId, date).then((r) => {
      if (!current || !r) return
      const next = {
        rain: fromReading(r.rainfallMm, r.rainfallSource, r.rainfallQuality),
        temp: fromReading(r.tempMaxC, r.tempMaxSource, r.tempMaxQuality),
        et0: fromReading(r.et0Mm, r.et0Source, r.et0Quality),
      }
      setStored(next); setRain(next.rain); setTemp(next.temp); setEt0(next.et0)
      setSoil(fromReading(r.soilMoistureMm, r.soilMoistureSource, r.soilMoistureQuality))
      setWaterV2Stored(Object.fromEntries(waterV2Fields.map(({ key, prefix }) => [
        key, fromReading(r[key], r[`${prefix}Source`], r[`${prefix}Quality`]),
      ])))
    }).catch((e: unknown) => { if (current) setErr((e as Error).message) })
      .finally(() => { if (current) setLoading(false) })
    return () => { current = false }
  }, [farmId, zoneId, date, saved])

  const toast = useToast()
  const submit = async (e: React.FormEvent) => {
    e.preventDefault()
    setBusy(true); setErr(''); setMsg('')
    try {
      await api.saveReading(farmId, {
        zoneId, readingDate: date,
        rainfallMm: num(rain), rainfallSource: rain.source, rainfallQuality: num(rain) === null ? 'missing' : rain.quality,
        tempMaxC: num(temp), tempMaxSource: temp.source, tempMaxQuality: num(temp) === null ? 'missing' : temp.quality,
        et0Mm: num(et0), et0Source: et0.source, et0Quality: num(et0) === null ? 'missing' : et0.quality,
        soilMoistureMm: num(soil),
        soilMoistureSource: num(soil) === null ? null : soil.source,
        soilMoistureQuality: num(soil) === null ? null : soil.quality,
        ...waterV2ReadingPatch(waterV2Draft),
      })
      setSaved((n) => n + 1)
      if (!canRun) {
        const savedText = t(locale, 'input.savedOperatorMsg')
        setMsg(savedText)
        toast.success(savedText)
        return
      }
      const res = await api.run(farmId, zoneId, date, crypto.randomUUID())
      const statusText = `${t(locale, 'input.runStatus', { status: res.status })}${res.errorDetail ? `: ${res.errorDetail}` : ''}`
      setMsg(statusText)
      toast.success(statusText)
      onRun(res)
    } catch (ex) {
      const m = (ex as Error).message
      setErr(m)
      toast.error(m || t(locale, 'toast.error'))
    } finally {
      setBusy(false)
    }
  }

  return (
    <form className="card max-w-3xl" onSubmit={submit}>
      <p className="muted mb-3">{t(locale, 'input.emptyHint')}</p>
      <label className="mb-3 max-w-[220px]">{t(locale, 'input.date')}
        <DateInput locale={locale} value={date} onChange={(e) => setDate(e.target.value)} required />
      </label>
      <Measure label={t(locale, 'input.rainfall')} unit="mm" f={rain} set={setRain} stored={stored.rain} locale={locale} />
      <Measure label={t(locale, 'input.tempMax')} unit="°C" f={temp} set={setTemp} stored={stored.temp} optional locale={locale} />
      <Measure label={t(locale, 'input.et0')} unit="mm" f={et0} set={setEt0} stored={stored.et0} locale={locale} />
      <Measure label={t(locale, 'input.soilMoisture')} unit="mm" f={soil} set={setSoil} optional locale={locale} />
      <p className="muted">{t(locale, 'input.waterV2Hint')}</p>
      {waterV2Fields.map((field) => <Measure key={field.key} label={t(locale, `input.${field.prefix}`)}
        unit={field.unit} min={'min' in field ? field.min : undefined} max={'max' in field ? field.max : undefined}
        f={waterV2Draft[field.key] ?? waterV2Stored[field.key] ?? blank()}
        set={(f) => setWaterV2Draft((values) => ({ ...values, [field.key]: f }))}
        stored={waterV2Draft[field.key] ? undefined : waterV2Stored[field.key]} optional locale={locale} />)}
      <p className="muted">{t(locale, 'input.note')}</p>
      <Button type="submit" variant="primary" disabled={busy || loading}>
        {busy ? t(locale, 'input.saving') : canRun ? t(locale, 'input.saveAndRun') : t(locale, 'input.saveOnly')}
      </Button>
      {msg && <p>{msg}</p>}
      {err && <Notice tone="error">{err}</Notice>}
    </form>
  )
}
