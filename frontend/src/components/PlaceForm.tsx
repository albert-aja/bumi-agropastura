import { useEffect, useState } from 'react'
import { Plus } from 'lucide-react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import type { FieldSpec } from '../lib/forms'
import { atLeast } from '../lib/roles'
import type { Farm } from '../types/api'
import ApiForm from './ApiForm'
import { Button, Modal, Notice, SkeletonLoader } from './ui'

export type PlaceKind = 'tank' | 'cold_room'

export const canManage = (farm: Farm) => atLeast(farm.role, 'manager')

/** A code and a tank's contents are fixed once created, so the edit form has neither. */
export function placeFields(kind: PlaceKind, editing: boolean): FieldSpec[] {
  const fields: FieldSpec[] = editing ? [{ key: 'name', kind: 'text' }] : [{ key: 'code', kind: 'text' }, { key: 'name', kind: 'text' }]
  if (kind !== 'tank') return fields
  if (!editing) fields.push({ key: 'contents', kind: 'select', options: ['water', 'fuel'] })
  return [...fields, { key: 'capacityL', kind: 'number', min: 0.01, optional: true }]
}

export function AddPlaceButtons({ farms, locale, onAdd }: { farms: Farm[]; locale: Locale; onAdd: (kind: PlaceKind) => void }) {
  if (!farms.some(canManage)) return null
  return (
    <div className="mb-3 flex justify-end gap-2">
      <Button icon={Plus} onClick={() => onAdd('tank')}>{t(locale, 'sensors.addTank')}</Button>
      <Button icon={Plus} onClick={() => onAdd('cold_room')}>{t(locale, 'sensors.addColdRoom')}</Button>
    </div>
  )
}

/** Adds a place, or edits the one with `placeId` on `farmId`. */
export default function PlaceForm({ farms, kind, farmId, placeId, locale, onSaved, onClose }: {
  farms: Farm[]
  kind: PlaceKind
  farmId?: string
  placeId?: string
  locale: Locale
  onSaved: () => void
  onClose: () => void
}) {
  const managed = farms.filter(canManage)
  const [farm, setFarm] = useState(farmId ?? managed[0]?.id ?? '')
  const [initial, setInitial] = useState<Record<string, string> | null>(placeId ? null : {})
  const [failed, setFailed] = useState('')

  useEffect(() => {
    if (!placeId) return
    let live = true
    const list: Promise<{ id: string; name: string; capacityL?: number | null }[]> =
      kind === 'tank' ? api.tanks(farm) : api.coldRooms(farm)
    list.then((rows) => {
      const row = rows.find((r) => r.id === placeId)
      if (live && row) setInitial({ name: row.name, capacityL: row.capacityL == null ? '' : String(row.capacityL) })
    }).catch((e: unknown) => { if (live) setFailed(e instanceof Error ? e.message : String(e)) })
    return () => { live = false }
  }, [farm, kind, placeId])

  const title = t(locale, `sensors.${placeId ? 'edit' : 'add'}${kind === 'tank' ? 'Tank' : 'ColdRoom'}`)
  return (
    <Modal title={title} closeLabel={t(locale, 'ui.cancel')} onClose={onClose}>
      {!placeId && managed.length > 1 && (
        <label className="mb-2 block">{t(locale, 'gis.farm')}
          <select value={farm} onChange={(e) => setFarm(e.target.value)}>
            {managed.map((f) => <option key={f.id} value={f.id}>{f.name}</option>)}
          </select>
        </label>
      )}
      {failed ? <Notice tone="error">{failed}</Notice> : !initial ? <SkeletonLoader rows={3} label={t(locale, 'ui.loading')} /> : (
        <ApiForm
          prefix="sensors.field"
          fields={placeFields(kind, Boolean(placeId))}
          locale={locale}
          initial={initial}
          onSubmit={async (body) => {
            if (placeId) await (kind === 'tank' ? api.updateTank(farm, placeId, body) : api.updateColdRoom(farm, placeId, body))
            else await (kind === 'tank' ? api.createTank(farm, body) : api.createColdRoom(farm, body))
            onSaved()
          }}
        />
      )}
    </Modal>
  )
}
