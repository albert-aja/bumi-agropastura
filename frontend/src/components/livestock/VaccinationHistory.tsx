import { useEffect, useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtDate } from '../../lib/locale'
import type { AnimalGroup, Farm, LivestockAnimal, Vaccination } from '../../types/api'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, TableCard } from '../ui'
import { failure } from './vaccine'

/** Every shot of one herd, voided ones too. `revision` changes when shots may have changed. */
export default function VaccinationHistory({ farm, locale, groups, animals, canManage, revision, herdId, onHerd, onChanged }: {
  farm: Farm; locale: Locale; groups: AnimalGroup[]; animals: LivestockAnimal[]; canManage: boolean; revision: number
  herdId: string; onHerd: (id: string) => void; onChanged: () => void
}) {
  const [shots, setShots] = useState<Vaccination[] | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [reload, setReload] = useState(0)
  const groupId = groups.some((group) => group.id === herdId) ? herdId : groups[0]?.id ?? ''

  useEffect(() => { setShots(null) }, [groupId])
  useEffect(() => {
    if (!groupId) return
    let current = true
    setError('')
    api.vaccinations(farm.id, groupId).then((rows) => { if (current) setShots(rows) })
      .catch((e: unknown) => { if (current) setError(failure(e, locale)) })
    return () => { current = false }
  }, [farm.id, groupId, revision, reload])

  const voidShot = async (shot: Vaccination) => {
    const reason = window.prompt(t(locale, 'vaccine.voidReason'))?.trim()
    if (!reason) return
    setBusy(true)
    setError('')
    try {
      await api.voidVaccination(farm.id, shot.id, reason)
      onChanged()
    } catch (e) { setError(failure(e, locale)) } finally { setBusy(false) }
  }

  const givenTo = (shot: Vaccination) => [
    ...shot.animalIds.map((id) => animals.find((animal) => animal.id === id)?.tag ?? id),
    ...(shot.untaggedHeads > 0 ? [t(locale, 'vaccine.untaggedHeads', { count: shot.untaggedHeads })] : []),
  ].join(', ') || '—'

  if (groups.length === 0) return null
  return (
    <Card>
      <SectionHeader title={t(locale, 'vaccine.history')} />
      {error && <Notice tone="error">{error} <Button onClick={() => setReload((n) => n + 1)}>{t(locale, 'sensors.retry')}</Button></Notice>}
      <div className="filter-row mb-3">
        <label>{t(locale, 'vaccine.herd')}<select value={groupId} onChange={(e) => onHerd(e.target.value)}>
          {groups.map((group) => <option key={group.id} value={group.id}>{group.code} · {group.name}</option>)}
        </select></label>
      </div>
      {shots === null ? !error && <p role="status">{t(locale, 'ui.loading')}</p>
        : shots.length === 0 ? <EmptyState>{t(locale, 'vaccine.noHistory')}</EmptyState> : (
          <TableCard>
            <thead><tr>
              <th>{t(locale, 'vaccine.form.givenOn')}</th><th>{t(locale, 'vaccine.disease')}</th><th>{t(locale, 'vaccine.dose')}</th>
              <th>{t(locale, 'vaccine.vaccine')}</th><th>{t(locale, 'vaccine.givenTo')}</th><th>{t(locale, 'vaccine.state')}</th>
              {canManage && <th>{t(locale, 'vaccine.actions')}</th>}
            </tr></thead>
            <tbody>{shots.map((shot) => <tr key={shot.id}>
              <td>{fmtDate(shot.givenOn, locale)}</td><td>{shot.disease}</td><td>{t(locale, `vaccine.dose.${shot.dose}`)}</td>
              <td>{shot.vaccine}{shot.batchNo && <div className="muted">{shot.batchNo}</div>}</td>
              <td>{givenTo(shot)}</td>
              <td>
                {shot.voidedAt ? <Badge tone="failed">{t(locale, 'vaccine.voided')}</Badge> : <Badge tone="OK">{t(locale, 'vaccine.valid')}</Badge>}
                {shot.elsewhere && <Badge>{t(locale, 'vaccine.elsewhere')}</Badge>}
                {shot.vaccineExpired && <Badge tone="WARNING">{t(locale, 'vaccine.expired')}</Badge>}
                {shot.voidReason && <div className="muted">{shot.voidReason}</div>}
              </td>
              {canManage && <td>{!shot.voidedAt && <Button disabled={busy} onClick={() => void voidShot(shot)}>{t(locale, 'vaccine.void')}</Button>}</td>}
            </tr>)}</tbody>
          </TableCard>
        )}
    </Card>
  )
}
