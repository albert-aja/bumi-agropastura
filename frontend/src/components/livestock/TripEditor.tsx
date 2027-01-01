import { useEffect, useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import type {
  Farm,
  LivestockAnimal,
  AnimalGroup,
  Trip,
  TripDestinationFarm,
  TripPurpose,
  TripRoute,
} from '../../types/api'
import { Button, Card, Notice } from '../ui'

const PURPOSES: TripPurpose[] = ['sale', 'slaughter', 'own_farm', 'there_and_back']
const ROUTES: TripRoute[] = ['within_regency', 'between_regencies', 'between_provinces', 'between_islands']

interface Props {
  farm: Farm
  locale: Locale
  initial?: Trip | null
  onSaved: (trip: Trip) => void
  onCancel: () => void
}

export default function TripEditor({ farm, locale, initial, onSaved, onCancel }: Props) {
  const [formId] = useState(() => initial?.id ?? crypto.randomUUID())
  const [purpose, setPurpose] = useState<TripPurpose>(initial?.purpose ?? 'sale')
  const [route, setRoute] = useState<TripRoute>(initial?.route ?? 'between_regencies')
  const [destFarmId, setDestFarmId] = useState(initial?.destFarmId ?? '')
  const [destName, setDestName] = useState(initial?.destName ?? '')
  const [destAddress, setDestAddress] = useState(initial?.destAddress ?? '')
  const [destRegency, setDestRegency] = useState(initial?.destRegency ?? '')
  const [destProvince, setDestProvince] = useState(initial?.destProvince ?? '')
  const [vehicleType, setVehicleType] = useState(initial?.vehicleType ?? '')
  const [vehiclePlate, setVehiclePlate] = useState(initial?.vehiclePlate ?? '')
  const [driver, setDriver] = useState(initial?.driver ?? '')
  const [plannedOn, setPlannedOn] = useState(initial?.plannedOn ?? '')
  const [note, setNote] = useState(initial?.note ?? '')
  const [selected, setSelected] = useState<string[]>(() => initial?.animals.map((a) => a.animalId) ?? [])
  const [untagged, setUntagged] = useState<Record<string, string>>(() => {
    const out: Record<string, string> = {}
    for (const h of initial?.untagged ?? []) out[h.groupId] = String(h.heads)
    return out
  })
  const [groups, setGroups] = useState<AnimalGroup[]>([])
  const [animals, setAnimals] = useState<LivestockAnimal[]>([])
  const [destinations, setDestinations] = useState<TripDestinationFarm[]>([])
  const [saving, setSaving] = useState(false)
  const [err, setErr] = useState('')

  useEffect(() => {
    let alive = true
    Promise.all([
      api.animalGroups(farm.id),
      api.livestockAnimals(farm.id),
      api.tripDestinations(farm.id),
    ]).then(([g, a, d]) => {
      if (!alive) return
      setGroups(g)
      setAnimals(a.filter((x) => x.status === 'active'))
      setDestinations(d)
    }).catch((e) => {
      if (alive) setErr(e instanceof Error ? e.message : String(e))
    })
    return () => { alive = false }
  }, [farm.id])

  const toggle = (id: string) =>
    setSelected((prev) => (prev.includes(id) ? prev.filter((x) => x !== id) : [...prev, id]))

  const save = async () => {
    setErr('')
    setSaving(true)
    try {
      const untaggedList = Object.entries(untagged)
        .map(([groupId, v]) => ({ groupId, heads: Number(v) }))
        .filter((h) => Number.isFinite(h.heads) && h.heads > 0)
      const body = {
        id: formId,
        purpose,
        route,
        destFarmId: purpose === 'own_farm' ? (destFarmId || null) : null,
        destName: purpose === 'own_farm' ? null : (destName || null),
        destAddress: destAddress || null,
        destRegency: destRegency || null,
        destProvince: destProvince || null,
        vehicleType: vehicleType || null,
        vehiclePlate: vehiclePlate || null,
        driver: driver || null,
        plannedOn: plannedOn || null,
        note: note || null,
        animalIds: selected,
        untagged: untaggedList,
      }
      const saved = initial
        ? await api.updateTrip(farm.id, initial.id, body)
        : await api.createTrip(farm.id, body)
      onSaved(saved)
    } catch (e) {
      setErr(e instanceof Error ? e.message : String(e))
    } finally {
      setSaving(false)
    }
  }

  return (
    <Card>
      <h3>{initial ? `${t(locale, 'trip.edit')} ${initial.code}` : t(locale, 'trip.new')}</h3>
      {err && <Notice tone="error">{err}</Notice>}
      <div className="form-grid">
        <label>
          {t(locale, 'trip.purpose')}
          <select value={purpose} onChange={(e) => setPurpose(e.target.value as TripPurpose)}>
            {PURPOSES.map((p) => (
              <option key={p} value={p}>{t(locale, `trip.purpose.${p}`)}</option>
            ))}
          </select>
        </label>
        <label>
          {t(locale, 'trip.route')}
          <select value={route} onChange={(e) => setRoute(e.target.value as TripRoute)}>
            {ROUTES.map((r) => (
              <option key={r} value={r}>{t(locale, `trip.route.${r}`)}</option>
            ))}
          </select>
        </label>
        <label>
          {t(locale, 'trip.plannedOn')}
          <input type="date" value={plannedOn} onChange={(e) => setPlannedOn(e.target.value)} />
        </label>
        {purpose === 'own_farm' ? (
          <label>
            {t(locale, 'trip.destFarm')}
            <select value={destFarmId} onChange={(e) => setDestFarmId(e.target.value)}>
              <option value="">—</option>
              {destinations.map((d) => (
                <option key={d.id} value={d.id}>{d.name}</option>
              ))}
            </select>
          </label>
        ) : (
          <label>
            {t(locale, 'trip.destName')}
            <input value={destName} onChange={(e) => setDestName(e.target.value)} />
          </label>
        )}
        <label>
          {t(locale, 'trip.destAddress')}
          <input value={destAddress} onChange={(e) => setDestAddress(e.target.value)} />
        </label>
        <label>
          {t(locale, 'trip.destRegency')}
          <input value={destRegency} onChange={(e) => setDestRegency(e.target.value)} />
        </label>
        <label>
          {t(locale, 'trip.destProvince')}
          <input value={destProvince} onChange={(e) => setDestProvince(e.target.value)} />
        </label>
        <label>
          {t(locale, 'trip.vehicleType')}
          <input value={vehicleType} onChange={(e) => setVehicleType(e.target.value)} />
        </label>
        <label>
          {t(locale, 'trip.vehiclePlate')}
          <input value={vehiclePlate} onChange={(e) => setVehiclePlate(e.target.value)} />
        </label>
        <label>
          {t(locale, 'trip.driver')}
          <input value={driver} onChange={(e) => setDriver(e.target.value)} />
        </label>
        <label>
          {t(locale, 'trip.note')}
          <input value={note} onChange={(e) => setNote(e.target.value)} />
        </label>
      </div>
      <p className="muted">{t(locale, 'trip.routeSource')}</p>

      <h4>{t(locale, 'trip.animals')}</h4>
      {groups.filter((g) => !g.closedOn).map((g) => {
        const herdAnimals = animals.filter((a) => a.groupId === g.id)
        return (
          <div key={g.id} style={{ marginBottom: 12 }}>
            <strong>{g.name} ({g.species})</strong>
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: 10, marginTop: 4 }}>
              {herdAnimals.map((a) => (
                <label key={a.id} style={{ display: 'inline-flex', gap: 4, alignItems: 'center' }}>
                  <input
                    type="checkbox"
                    checked={selected.includes(a.id)}
                    onChange={() => toggle(a.id)}
                  />
                  {a.tag}
                </label>
              ))}
              <label style={{ display: 'inline-flex', gap: 6, alignItems: 'center' }}>
                {t(locale, 'trip.untagged')}:
                <input
                  type="number"
                  min={0}
                  style={{ width: 70 }}
                  value={untagged[g.id] ?? ''}
                  onChange={(e) => setUntagged((prev) => ({ ...prev, [g.id]: e.target.value }))}
                />
              </label>
            </div>
          </div>
        )
      })}

      <div className="row" style={{ gap: 8, marginTop: 12 }}>
        <Button variant="primary" disabled={saving} onClick={save}>{t(locale, 'trip.save')}</Button>
        <Button disabled={saving} onClick={onCancel}>{t(locale, 'trip.back')}</Button>
      </div>
    </Card>
  )
}
