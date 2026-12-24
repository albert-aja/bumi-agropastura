import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { atLeast } from '../lib/roles'
import { locationReady, SETUP, type SetupAction } from '../lib/setup'
import type { Farm, IrrigationLine, ZoneAttribute, ZoneSummary } from '../types/api'
import ApiForm from './ApiForm'

export default function SetupPanel({ farms, zones, locale, onSaved }: {
  farms: Farm[]
  zones: ZoneSummary[]
  locale: Locale
  onSaved: () => void
}) {
  const [farmId, setFarmId] = useState('')
  const [action, setAction] = useState<SetupAction>('event')
  const [zoneId, setZoneId] = useState('')
  const [lines, setLines] = useState<IrrigationLine[]>([])
  const [history, setHistory] = useState<ZoneAttribute[]>([])
  const [saved, setSaved] = useState(0)
  const [err, setErr] = useState('')
  const farm = farms.find((f) => f.id === (farmId || farms[0]?.id))
  const id = farm?.id ?? ''
  const actions = (Object.keys(SETUP) as SetupAction[]).filter((a) => atLeast(farm?.role, SETUP[a].role))
  const active = actions.includes(action) ? action : actions[0]

  useEffect(() => {
    let current = true
    setLines([]); setErr(''); setZoneId('')
    if (id) api.irrigationLines(id).then((l) => { if (current) setLines(l) })
      .catch((e: unknown) => { if (current) setErr(e instanceof Error ? e.message : String(e)) })
    return () => { current = false }
  }, [id])

  useEffect(() => {
    let current = true
    setHistory([])
    if (id && zoneId && active === 'attributes') {
      api.zoneAttributes(id, zoneId).then((h) => { if (current) setHistory(h) }).catch(() => {})
    }
    return () => { current = false }
  }, [id, zoneId, active, saved])

  const choices = {
    zoneId: zones.filter((z) => z.farmId === id).map((z): [string, string] => [z.id, `${z.code} · ${z.name}`]),
    irrigationLineId: lines.filter((l) => l.zoneId === zoneId).map((l): [string, string] => [l.lineId, `${l.code} · ${l.name}`]),
  }

  return (
    <section className="right">
      <h2>{t(locale, 'setup.heading')}</h2>
      <div className="label-controls">
        <label>{t(locale, 'gis.farm')}
          <select value={id} onChange={(e) => setFarmId(e.target.value)}>
            {farms.map((f) => <option key={f.id} value={f.id}>{f.name}</option>)}
          </select>
        </label>
      </div>
      {err && <div className="error">{err}</div>}
      {!active ? <p>{t(locale, 'form.noAccess')}</p> : (
        <>
          <div className="tabs">
            {actions.map((a) => (
              <button key={a} type="button" className={a === active ? 'on' : ''} onClick={() => { setAction(a); setZoneId('') }}>
                {t(locale, `setup.action.${a}`)}
              </button>
            ))}
          </div>
          <p>{t(locale, `setup.help.${active}`)}</p>
          {active === 'location' && farm && (
            <p className="muted">
              {t(locale, 'setup.current', {
                lat: farm.latitude ?? '—', lon: farm.longitude ?? '—', elevation: farm.elevationM ?? '—',
              })}
            </p>
          )}
          <ApiForm
            key={`${id}:${active}`}
            prefix="setup.field"
            fields={SETUP[active].fields}
            locale={locale}
            choices={choices}
            initial={zoneId ? { zoneId } : {}}
            ready={active === 'location' ? locationReady : undefined}
            onValues={(v) => setZoneId(v.zoneId ?? '')}
            onSubmit={async (body, key) => {
              await api.setup(id, active, body, key)
              setSaved((n) => n + 1)
              onSaved()
            }}
          />
          {history.length > 0 && (
            <>
              <h3>{t(locale, 'setup.history')}</h3>
              <table className="bench-table">
                <thead>
                  <tr>{['effectiveFrom', 'exposureIndex', 'fCover', 'notes'].map((k) => <th key={k}>{t(locale, `setup.field.${k}`)}</th>)}</tr>
                </thead>
                <tbody>
                  {history.map((h) => (
                    <tr key={h.id}><td>{h.effectiveFrom}</td><td>{h.exposureIndex}</td><td>{h.fCover}</td><td>{h.notes ?? '—'}</td></tr>
                  ))}
                </tbody>
              </table>
            </>
          )}
        </>
      )}
    </section>
  )
}
