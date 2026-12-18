import { useState } from 'react'
import { api } from '../api/client'
import type { Quality, RunResult, Source } from '../types/api'

const SOURCES: Source[] = ['manual', 'weather_api', 'simulated', 'iot_sensor']
const PRESENT_QUALITIES: Exclude<Quality, 'missing'>[] = ['measured', 'imported', 'estimated', 'carried_forward']

interface FieldState { value: string; source: Source; quality: Exclude<Quality, 'missing'> }
const blank = (): FieldState => ({ value: '', source: 'manual', quality: 'measured' })

/** Empty value = missing (sent as null + quality 'missing'). It is never sent as 0. */
function Measure({ label, unit, f, set, optional }: {
  label: string; unit: string; f: FieldState; set: (f: FieldState) => void; optional?: boolean
}) {
  const empty = f.value.trim() === ''
  return (
    <div className="field">
      <label>{label} ({unit}){optional ? ' — optional' : ''}
        <input type="number" step="0.1" value={f.value} placeholder="leave empty if unknown"
               onChange={(e) => set({ ...f, value: e.target.value })} />
      </label>
      <label>Source
        <select value={f.source} onChange={(e) => set({ ...f, source: e.target.value as Source })}>
          {SOURCES.map((s) => <option key={s}>{s}</option>)}
        </select>
      </label>
      <label>Quality
        {empty ? <input value="missing" disabled /> : (
          <select value={f.quality} onChange={(e) => set({ ...f, quality: e.target.value as FieldState['quality'] })}>
            {PRESENT_QUALITIES.map((q) => <option key={q}>{q}</option>)}
          </select>
        )}
      </label>
    </div>
  )
}

const num = (f: FieldState) => (f.value.trim() === '' ? null : Number(f.value))

export default function DailyInputForm({ farmId, zoneId, canRun, onRun }: {
  farmId: string
  zoneId: string
  canRun: boolean
  onRun: (r: RunResult) => void
}) {
  const [date, setDate] = useState(new Date().toISOString().slice(0, 10))
  const [rain, setRain] = useState(blank())
  const [temp, setTemp] = useState(blank())
  const [et0, setEt0] = useState(blank())
  const [soil, setSoil] = useState(blank())
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState('')
  const [msg, setMsg] = useState('')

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
      })
      if (!canRun) {
        setMsg('Reading saved. A supervisor must run the calculation.')
        return
      }
      const res = await api.run(farmId, zoneId, date, crypto.randomUUID())
      setMsg(`Run ${res.status}${res.errorDetail ? `: ${res.errorDetail}` : ''}`)
      onRun(res)
    } catch (ex) {
      setErr((ex as Error).message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <form className="card" onSubmit={submit}>
      <label style={{ maxWidth: 200, marginBottom: 10 }}>Date
        <input type="date" value={date} onChange={(e) => setDate(e.target.value)} required />
      </label>
      <Measure label="Rainfall" unit="mm" f={rain} set={setRain} />
      <Measure label="Max temperature" unit="°C" f={temp} set={setTemp} optional />
      <Measure label="ET0" unit="mm" f={et0} set={setEt0} />
      <Measure label="Soil moisture sensor" unit="mm" f={soil} set={setSoil} optional />
      <p className="muted">
        Irrigation plans, logged events and the opening-storage baseline are separate inputs (API ready). A day with
        planned but unlogged irrigation stays incomplete.
      </p>
      <button className="primary" disabled={busy}>{busy ? 'Saving…' : canRun ? 'Save reading & run' : 'Save reading'}</button>
      {msg && <p>{msg}</p>}
      {err && <div className="error">{err}</div>}
    </form>
  )
}
