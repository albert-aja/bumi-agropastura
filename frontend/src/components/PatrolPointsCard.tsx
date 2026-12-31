import { useEffect, useMemo, useState, type FormEvent } from 'react'
import { MapPin } from 'lucide-react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import type { PatrolPoint, PatrolPointRequest, PatrolPointVisit } from '../types/api'
import FireMap, { type FirePoint } from './FireMap'
import { Badge, Button, Card, EmptyState, Notice } from './ui'
import { farmTodayIso } from '../lib/farmDate'

export interface PointFormValues {
  name: string
  lat: string
  lon: string
  radiusM: string
  note: string
}

export const EMPTY_POINT_FORM: PointFormValues = { name: '', lat: '', lon: '', radiusM: '50', note: '' }

/** Same validation rules as the server, so invalid entries fail before hitting the API. */
export function pointFormError(v: PointFormValues): string | null {
  const name = v.name.trim()
  if (name.length < 1 || name.length > 100) return 'invalidName'
  const lat = Number(v.lat), lon = Number(v.lon)
  if (v.lat.trim() === '' || v.lon.trim() === '' || !Number.isFinite(lat) || !Number.isFinite(lon)
    || lat < -90 || lat > 90 || lon < -180 || lon > 180) return 'invalidCoords'
  const radius = Number(v.radiusM)
  if (v.radiusM.trim() === '' || !Number.isInteger(radius) || radius < 10 || radius > 500) return 'invalidRadius'
  return null
}

/** Pure presentational view for SSR testing and rendering inside PatrolPointsCard. */
export function PatrolPointsView({ visits, activePoints, date, locale, when, farmLat, farmLon, editing, values,
  busy, error, canManage = true, onDateChange, onStartAdd, onStartEdit, onRetire, onPick, onChangeValues, onSubmit, onCancel }: {
  visits: PatrolPointVisit[]
  activePoints: PatrolPoint[]
  date: string
  locale: Locale
  when: (iso: string) => string
  farmLat?: number | null
  farmLon?: number | null
  editing?: string | 'new' | null
  values?: PointFormValues
  busy?: boolean
  error?: string
  canManage?: boolean
  onDateChange?: (date: string) => void
  onStartAdd?: () => void
  onStartEdit?: (p: PatrolPoint) => void
  onRetire?: (id: string) => void
  onPick?: (lat: number, lon: number) => void
  onChangeValues?: (v: PointFormValues) => void
  onSubmit?: (e: FormEvent) => void
  onCancel?: () => void
}) {
  const tr = (key: string, params?: Record<string, string | number>) => t(locale, `fire.points.${key}`, params)
  const unvisited = visits.filter((v) => v.visitedAt == null)
  const visited = visits.filter((v) => v.visitedAt != null)
  const activeById = useMemo(() => new Map(activePoints.map((p) => [p.id, p])), [activePoints])

  const mapPoints = useMemo<FirePoint[]>(() => {
    const out: FirePoint[] = []
    if (farmLat != null && farmLon != null) {
      out.push({ lat: farmLat, lon: farmLon, label: t(locale, 'fire.title'), kind: 'farm' })
    }
    for (const v of visits) {
      out.push({
        lat: v.lat,
        lon: v.lon,
        label: v.name,
        kind: v.visitedAt ? 'pointVisited' : 'pointUnvisited',
      })
    }
    return out
  }, [farmLat, farmLon, visits, locale])

  const formOpen = Boolean(editing && values)
  const canPick = formOpen && Boolean(onPick)

  return (
    <Card>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3>{tr('title')}</h3>
        <div className="flex flex-wrap items-center gap-2">
          <label className="flex items-center gap-2">
            <span className="muted">{tr('date')}</span>
            <input type="date" value={date} onChange={(e) => onDateChange?.(e.target.value)} />
          </label>
          {canManage && !formOpen && onStartAdd && (
            <Button variant="secondary" onClick={onStartAdd}>{tr('add')}</Button>
          )}
        </div>
      </div>
      <p className="muted">{tr('unsyncedHint')}</p>
      {error && <Notice tone="error">{error}</Notice>}

      {(mapPoints.length > 0 || canPick) && (
        <>
          {canPick && <p className="muted">{tr('mapHint')}</p>}
          <FireMap
            points={mapPoints}
            label={tr('title')}
            onPick={canPick ? onPick : undefined}
            center={farmLat != null && farmLon != null ? [farmLon, farmLat] : undefined}
          />
        </>
      )}

      {formOpen && values && (
        <form className="grid gap-3 md:grid-cols-2" onSubmit={onSubmit} style={{ marginTop: 12 }}>
          <label>{tr('name')}<input type="text" maxLength={100} required value={values.name}
            onChange={(e) => onChangeValues?.({ ...values, name: e.target.value })} /></label>
          <label>{tr('radius')}<input type="number" min={10} max={500} step={1} required value={values.radiusM}
            onChange={(e) => onChangeValues?.({ ...values, radiusM: e.target.value })} /></label>
          <label>{tr('lat')}<input type="number" min={-90} max={90} step="any" required value={values.lat}
            onChange={(e) => onChangeValues?.({ ...values, lat: e.target.value })} /></label>
          <label>{tr('lon')}<input type="number" min={-180} max={180} step="any" required value={values.lon}
            onChange={(e) => onChangeValues?.({ ...values, lon: e.target.value })} /></label>
          <label className="md:col-span-2">{tr('note')}<input type="text" maxLength={500} value={values.note}
            onChange={(e) => onChangeValues?.({ ...values, note: e.target.value })} /></label>
          <div className="flex gap-2">
            <Button variant="primary" type="submit" disabled={busy}>{tr('save')}</Button>
            <Button onClick={onCancel} disabled={busy}>{tr('cancel')}</Button>
          </div>
        </form>
      )}

      {visits.length === 0 && activePoints.length === 0 ? (
        <EmptyState icon={MapPin}>{tr('empty')}</EmptyState>
      ) : (
        <div className="grid gap-3" style={{ marginTop: 12 }}>
          <div>
            <strong>{tr('notVisited', { n: unvisited.length })}</strong>
            {unvisited.map((v) => {
              const active = activeById.get(v.pointId)
              return (
                <div key={v.pointId} className="flex flex-wrap items-center justify-between gap-2" style={{ padding: '6px 0' }}>
                  <div>
                    <span>{v.name}</span>{' '}
                    <span className="muted">{tr('radiusHint', { m: v.radiusM })}</span>{' '}
                    <span className="muted">
                      {v.lastVisitedAt ? tr('lastVisited', { time: when(v.lastVisitedAt) }) : tr('neverVisited')}
                    </span>
                  </div>
                  {active && (
                    <div className="flex gap-2">
                      <Button variant="secondary" onClick={() => onStartEdit?.(active)}>{tr('edit')}</Button>
                      <Button variant="secondary" disabled={busy} onClick={() => onRetire?.(active.id)}>{tr('retire')}</Button>
                    </div>
                  )}
                </div>
              )
            })}
          </div>
          {visited.length > 0 && (
            <div>
              <strong>{tr('visited', { n: visited.length })}</strong>
              {visited.map((v) => {
                const active = activeById.get(v.pointId)
                return (
                  <div key={v.pointId} className="flex flex-wrap items-center justify-between gap-2" style={{ padding: '6px 0' }}>
                    <div className="flex flex-wrap items-center gap-2">
                      <span>{v.name}</span>
                      <span className="muted">{when(v.visitedAt!)}</span>
                      <Badge tone={v.proven ? 'ok' : 'warn'}>{tr(v.proven ? 'proven' : 'notProven')}</Badge>
                    </div>
                    {canManage && active && (
                      <div className="flex gap-2">
                        <Button variant="secondary" onClick={() => onStartEdit?.(active)}>{tr('edit')}</Button>
                        <Button variant="secondary" disabled={busy} onClick={() => onRetire?.(active.id)}>{tr('retire')}</Button>
                      </div>
                    )}
                  </div>
                )
              })}
            </div>
          )}
        </div>
      )}
    </Card>
  )
}

export default function PatrolPointsCard({ farmId, farmLat, farmLon, locale, when, defaultDate, timeZone, canManage = false }: {
  farmId: string
  farmLat?: number | null
  farmLon?: number | null
  locale: Locale
  when: (iso: string) => string
  defaultDate?: string
  timeZone?: string
  canManage?: boolean
}) {
  const [date, setDate] = useState(() => defaultDate ?? farmTodayIso(timeZone))
  const [visits, setVisits] = useState<PatrolPointVisit[] | null>(null)
  const [points, setPoints] = useState<PatrolPoint[]>([])
  const [editing, setEditing] = useState<string | 'new' | null>(null)
  const [values, setValues] = useState<PointFormValues>(EMPTY_POINT_FORM)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [reload, setReload] = useState(0)

  useEffect(() => {
    let cancelled = false
    Promise.all([api.firePointVisits(farmId, date), api.firePoints(farmId)])
      .then(([v, p]) => { if (!cancelled) { setVisits(v); setPoints(p); setError('') } })
      .catch(() => { /* older server without patrol points */ })
    return () => { cancelled = true }
  }, [farmId, date, reload])

  if (visits === null) return null

  const startAdd = () => {
    setError('')
    setEditing('new')
    setValues({
      ...EMPTY_POINT_FORM,
      lat: farmLat != null ? farmLat.toFixed(6) : '',
      lon: farmLon != null ? farmLon.toFixed(6) : '',
    })
  }

  const startEdit = (p: PatrolPoint) => {
    setError('')
    setEditing(p.id)
    setValues({
      name: p.name,
      lat: p.lat.toFixed(6),
      lon: p.lon.toFixed(6),
      radiusM: String(p.radiusM),
      note: p.note ?? '',
    })
  }

  const submit = (e: FormEvent) => {
    e.preventDefault()
    const bad = pointFormError(values)
    if (bad) { setError(t(locale, `fire.points.${bad}`)); return }
    const body: PatrolPointRequest = {
      name: values.name.trim(),
      lat: Number(values.lat),
      lon: Number(values.lon),
      radiusM: Number(values.radiusM),
      note: values.note.trim() === '' ? null : values.note.trim(),
    }
    setBusy(true)
    setError('')
    const work = editing === 'new'
      ? api.createFirePoint(farmId, body)
      : api.updateFirePoint(farmId, editing!, body)
    work.then(() => {
      setEditing(null)
      setReload((n) => n + 1)
    }).catch((err) => {
      setError(err instanceof Error ? err.message : String(err))
    }).finally(() => setBusy(false))
  }

  const retire = (id: string) => {
    setBusy(true)
    setError('')
    api.retireFirePoint(farmId, id)
      .then(() => {
        if (editing === id) setEditing(null)
        setReload((n) => n + 1)
      })
      .catch((err) => setError(err instanceof Error ? err.message : String(err)))
      .finally(() => setBusy(false))
  }

  return (
    <PatrolPointsView
      visits={visits}
      activePoints={points}
      date={date}
      locale={locale}
      when={when}
      farmLat={farmLat}
      farmLon={farmLon}
      editing={editing}
      values={values}
      busy={busy}
      error={error}
      canManage={canManage}
      onDateChange={setDate}
      onStartAdd={canManage ? startAdd : undefined}
      onStartEdit={canManage ? startEdit : undefined}
      onRetire={canManage ? retire : undefined}
      onPick={(lat, lon) => setValues((cur) => ({ ...cur, lat: lat.toFixed(6), lon: lon.toFixed(6) }))}
      onChangeValues={setValues}
      onSubmit={submit}
      onCancel={() => { setEditing(null); setError('') }}
    />
  )
}

