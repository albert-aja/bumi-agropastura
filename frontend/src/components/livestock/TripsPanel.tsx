import { useEffect, useState } from 'react'
import { api } from '../../api/client'
import { atLeast } from '../../lib/roles'
import { t, type Locale } from '../../i18n'
import type { Farm, Trip, TripSummary } from '../../types/api'
import { Badge, Button, Card, EmptyState, Notice, TableCard, CardTable } from '../ui'
import TripArrival from './TripArrival'
import TripEditor from './TripEditor'
import TripView from './TripView'

interface Props {
  farm: Farm
  locale: Locale
}

export default function TripsPanel({ farm, locale }: Props) {
  const [list, setList] = useState<TripSummary[]>([])
  const [arriving, setArriving] = useState<Trip[]>([])
  const [showAll, setShowAll] = useState(false)
  const [selected, setSelected] = useState<Trip | null>(null)
  const [arrivingSelected, setArrivingSelected] = useState<Trip | null>(null)
  const [creating, setCreating] = useState(false)
  const [loading, setLoading] = useState(false)
  const [err, setErr] = useState('')
  const [reload, setReload] = useState(0)

  const canWrite = atLeast(farm.role, 'supervisor')

  useEffect(() => {
    let alive = true
    setLoading(true)
    setErr('')
    Promise.all([api.trips(farm.id, showAll), api.arrivingTrips(farm.id)])
      .then(([trips, arr]) => {
        if (!alive) return
        setList(trips)
        setArriving(arr)
      })
      .catch((e) => {
        if (alive) setErr(e instanceof Error ? e.message : t(locale, 'trip.loadError'))
      })
      .finally(() => {
        if (alive) setLoading(false)
      })
    return () => { alive = false }
  }, [farm.id, showAll, reload, locale])

  const openTrip = async (id: string) => {
    setErr('')
    try {
      setSelected(await api.trip(farm.id, id))
    } catch (e) {
      setErr(e instanceof Error ? e.message : String(e))
    }
  }

  if (creating) {
    return (
      <section className="page">
        <TripEditor
          farm={farm}
          locale={locale}
          onSaved={(trip) => { setCreating(false); setSelected(trip); setReload((n) => n + 1) }}
          onCancel={() => setCreating(false)}
        />
      </section>
    )
  }

  if (arrivingSelected) {
    return (
      <section className="page">
        <TripArrival
          farm={farm}
          locale={locale}
          trip={arrivingSelected}
          onArrived={() => { setArrivingSelected(null); setReload((n) => n + 1) }}
          onCancel={() => setArrivingSelected(null)}
        />
      </section>
    )
  }

  if (selected) {
    return (
      <section className="page">
        <TripView
          farm={farm}
          locale={locale}
          trip={selected}
          canWrite={canWrite}
          onBack={() => { setSelected(null); setReload((n) => n + 1) }}
          onChanged={(u) => { setSelected(u); setReload((n) => n + 1) }}
        />
      </section>
    )
  }

  return (
    <section className="page">
      <div className="row" style={{ justifyContent: 'space-between', flexWrap: 'wrap', gap: 8 }}>
        <div>
          <h2>{t(locale, 'trip.heading')}</h2>
          <p className="muted">{t(locale, 'trip.help')}</p>
        </div>
        {canWrite && (
          <Button variant="primary" onClick={() => setCreating(true)}>{t(locale, 'trip.new')}</Button>
        )}
      </div>

      {err && <Notice tone="error">{err}</Notice>}

      {arriving.length > 0 && (
        <Card style={{ marginBottom: 12 }}>
          <h3>{t(locale, 'trip.arriving')} ({arriving.length})</h3>
          {arriving.map((tr) => (
            <div key={tr.id} className="row" style={{ justifyContent: 'space-between', padding: '6px 0' }}>
              <div>
                <strong>{tr.code}</strong> · {tr.leftOn ?? '—'} · {tr.animals.length + tr.untagged.reduce((s, h) => s + h.heads, 0)} {t(locale, 'trip.heads')}
              </div>
              {canWrite && (
                <Button variant="primary" onClick={() => setArrivingSelected(tr)}>
                  {t(locale, 'trip.arrive')}
                </Button>
              )}
            </div>
          ))}
        </Card>
      )}

      <div className="row" style={{ marginBottom: 8 }}>
        <label style={{ display: 'inline-flex', gap: 6, alignItems: 'center' }}>
          <input type="checkbox" checked={showAll} onChange={(e) => setShowAll(e.target.checked)} />
          {t(locale, 'trip.showAll')}
        </label>
      </div>

      {!loading && !err && list.length === 0 ? (
        <EmptyState>{t(locale, 'trip.empty')}</EmptyState>
      ) : (
        <TableCard>
          <CardTable>
            <thead>
              <tr>
                <th>{t(locale, 'trip.code')}</th>
                <th>{t(locale, 'trip.status')}</th>
                <th>{t(locale, 'trip.purpose')}</th>
                <th>{t(locale, 'trip.plannedOn')}</th>
                <th>{t(locale, 'trip.destination')}</th>
                <th>{t(locale, 'trip.heads')}</th>
                <th>{t(locale, 'trip.papers')}</th>
              </tr>
            </thead>
            <tbody>
              {list.map((tr) => (
                <tr key={tr.id} style={{ cursor: 'pointer' }} onClick={() => openTrip(tr.id)}>
                  <td>
                    <button
                      type="button"
                      className="map-link-btn"
                      onClick={(e) => { e.stopPropagation(); openTrip(tr.id) }}
                    >
                      <strong>{tr.code}</strong>
                    </button>
                  </td>
                  <td>
                    <Badge tone={tr.status === 'closed' ? 'ok' : tr.status === 'cancelled' ? 'muted' : 'warn'}>
                      {t(locale, `trip.status.${tr.status}`)}
                    </Badge>
                  </td>
                  <td>{t(locale, `trip.purpose.${tr.purpose}`)}</td>
                  <td>{tr.leftOn ?? tr.plannedOn ?? '—'}</td>
                  <td>{tr.destName ?? '—'}</td>
                  <td>{tr.totalHeads}</td>
                  <td>
                    <Badge tone={tr.paperState === 'valid' ? 'ok' : 'warn'}>
                      {t(locale, `trip.paper.state.${tr.paperState}`)}
                    </Badge>
                  </td>
                </tr>
              ))}
            </tbody>
          </CardTable>
        </TableCard>
      )}
    </section>
  )
}
