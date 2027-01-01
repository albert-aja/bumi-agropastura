import { useEffect, useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale, type TranslationKey } from '../../i18n'
import { farmTodayIso } from '../../lib/farmDate'
import { fmtDate, fmtNum } from '../../lib/locale'
import { atLeast } from '../../lib/roles'
import type { Colony, ColonyInspection, ColonyList, Farm } from '../../types/api'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, TableCard } from '../ui'
import { DateInput } from '../ui/DateInput'

type Action = 'harvest' | 'inspect' | 'split'

const LEVELS = ['none', 'low', 'normal', 'high'] as const
const TEMPERAMENTS = ['calm', 'nervous', 'aggressive'] as const

const message = (e: unknown) => (e instanceof Error ? e.message : String(e))

/** When a harvest entered by day happened: now for today, otherwise noon. */
export function harvestTime(day: string, today: string, now: Date = new Date()): string {
  return (day === today ? now : new Date(`${day}T12:00:00`)).toISOString()
}

/** Only what was observed; a field left empty says nothing. */
function findings(i: ColonyInspection, locale: Locale): string[] {
  return [
    i.queenSeen == null ? null : t(locale, i.queenSeen ? 'colony.queenSeen' : 'colony.queenNotSeen'),
    i.brood && `${t(locale, 'colony.brood')}: ${t(locale, `colony.level.${i.brood}` as TranslationKey)}`,
    i.stores && `${t(locale, 'colony.stores')}: ${t(locale, `colony.level.${i.stores}` as TranslationKey)}`,
    i.temperament && t(locale, `colony.temperament.${i.temperament}` as TranslationKey),
    i.pestNote && `${t(locale, 'colony.pests')}: ${i.pestNote}`,
    i.note,
  ].filter((s): s is string => !!s)
}

export function ColonyTable({ list, locale, canRecord, canSplit, onAction }: {
  list: ColonyList
  locale: Locale
  /** false for a vet, who reads hives but records nothing here */
  canRecord: boolean
  canSplit: boolean
  onAction: (colony: Colony, action: Action) => void
}) {
  const herdCode = new Map(list.herds.map((h) => [h.id, h.code]))
  return (
    <TableCard>
      <thead>
        <tr>
          <th>{t(locale, 'colony.hive')}</th>
          <th>{t(locale, 'colony.herd')}</th>
          <th>{t(locale, 'colony.parent')}</th>
          <th>{t(locale, 'colony.started')}</th>
          <th>{t(locale, 'colony.honey')}</th>
          <th>{t(locale, 'colony.lastInspection')}</th>
          <th>{t(locale, 'colony.actions')}</th>
        </tr>
      </thead>
      <tbody>
        {list.colonies.map((c) => (
          <tr key={c.id}>
            <td>
              <strong>{c.tag}</strong>{' '}
              {c.status !== 'active' && <Badge tone="neutral">{t(locale, `colony.status.${c.status}` as TranslationKey)}</Badge>}
            </td>
            <td>{herdCode.get(c.groupId) ?? '—'}</td>
            <td>{c.parentTag ?? '—'}</td>
            <td>{c.startedOn ? fmtDate(c.startedOn, locale) : '—'}</td>
            <td>
              {c.honeyKg == null ? '—' : `${fmtNum(c.honeyKg, locale)} kg`}
              {c.lastHarvestOn && <div className="muted">{fmtDate(c.lastHarvestOn, locale)}</div>}
            </td>
            <td>
              {c.lastInspection ? (
                <>
                  {fmtDate(c.lastInspection.inspectedOn, locale)}
                  <div className="muted">{findings(c.lastInspection, locale).join(' · ')}</div>
                </>
              ) : '—'}
            </td>
            <td>
              {c.status === 'active' && canRecord ? (
                <div className="flex flex-wrap gap-2">
                  <Button onClick={() => onAction(c, 'harvest')}>{t(locale, 'colony.harvest')}</Button>
                  <Button onClick={() => onAction(c, 'inspect')}>{t(locale, 'colony.inspect')}</Button>
                  {canSplit && <Button onClick={() => onAction(c, 'split')}>{t(locale, 'colony.split')}</Button>}
                </div>
              ) : '—'}
            </td>
          </tr>
        ))}
      </tbody>
    </TableCard>
  )
}

/** Hives of the herds that are counted by colony: split them, inspect them and record the honey of each. */
export default function ColonyPanel({ farm, locale }: { farm: Farm; locale: Locale }) {
  const [list, setList] = useState<ColonyList | null>(null)
  const [err, setErr] = useState('')
  const [reload, setReload] = useState(0)
  const [open, setOpen] = useState<{ colony: Colony; action: Action } | null>(null)

  useEffect(() => {
    let current = true
    setErr('')
    api.colonies(farm.id).then(
      (l) => { if (current) setList(l) },
      (e) => { if (current) setErr(message(e)) },
    )
    return () => { current = false }
  }, [farm.id, reload])

  return (
    <section className="page">
      <SectionHeader title={t(locale, 'colony.heading')} description={t(locale, 'colony.help')} />
      {err && <Notice tone="error">{err} <Button onClick={() => setReload((n) => n + 1)}>{t(locale, 'colony.retry')}</Button></Notice>}
      {open && (
        <ColonyForm key={`${open.colony.id}-${open.action}`} farm={farm} locale={locale} colony={open.colony}
          action={open.action} onClose={() => setOpen(null)}
          onSaved={() => { setOpen(null); setReload((n) => n + 1) }} />
      )}
      {!list ? (!err && <p className="muted" role="status">{t(locale, 'colony.loading')}</p>)
        : list.herds.length === 0 ? <EmptyState>{t(locale, 'colony.noHerds')}</EmptyState>
        : list.colonies.length === 0 ? <EmptyState>{t(locale, 'colony.noHives')}</EmptyState>
        : (
          <>
            <p className="muted">{t(locale, 'colony.period', { from: fmtDate(list.from, locale), to: fmtDate(list.to, locale) })}</p>
            <ColonyTable list={list} locale={locale} canRecord={atLeast(farm.role, 'field_operator')}
              canSplit={atLeast(farm.role, 'supervisor')}
              onAction={(colony, action) => setOpen({ colony, action })} />
          </>
        )}
    </section>
  )
}

function ColonyForm({ farm, locale, colony, action, onClose, onSaved }: {
  farm: Farm
  locale: Locale
  colony: Colony
  action: Action
  onClose: () => void
  onSaved: () => void
}) {
  const today = farmTodayIso(farm.timezone)
  const [values, setValues] = useState<Record<string, string>>({ day: today })
  // one key per content: a retry of the same form cannot record it twice, a changed form is a new record
  const [key, setKey] = useState(() => crypto.randomUUID())
  const [err, setErr] = useState('')
  const [saving, setSaving] = useState(false)
  const value = (name: string) => values[name] ?? ''
  const text = (name: string) => value(name).trim() || null
  const set = (name: string, next: string) => {
    setValues((old) => ({ ...old, [name]: next }))
    setKey(crypto.randomUUID())
  }

  const send = () => {
    if (action === 'split') {
      return api.splitColony(farm.id, colony.id, { newTag: value('tag').trim(), splitOn: value('day'), note: text('note') }, key)
    }
    if (action === 'harvest') {
      return api.recordGroupEvent(farm.id, colony.groupId, {
        id: key, type: 'output', product: 'honey', quantity: Number(value('kg')), uom: 'kg', animalId: colony.id,
        observedAt: harvestTime(value('day'), today), note: text('note'),
      })
    }
    return api.inspectColony(farm.id, colony.id, {
      inspectedOn: value('day'), queenSeen: value('queen') === '' ? null : value('queen') === 'yes',
      brood: text('brood'), stores: text('stores'), temperament: text('temperament'), pestNote: text('pests'),
      note: text('note'),
    }, key)
  }

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (action === 'inspect' && !['queen', 'brood', 'stores', 'temperament', 'pests', 'note'].some((n) => text(n))) {
      setErr(t(locale, 'colony.needFinding'))
      return
    }
    setSaving(true)
    setErr('')
    try {
      await send()
      onSaved()
    } catch (e) {
      setErr(message(e))
      setSaving(false)
    }
  }

  const select = (name: string, label: TranslationKey, options: readonly string[], prefix: string) => (
    <label>{t(locale, label)}
      <select value={value(name)} onChange={(e) => set(name, e.target.value)}>
        <option value="">{t(locale, 'colony.notChecked')}</option>
        {options.map((o) => <option key={o} value={o}>{t(locale, `${prefix}.${o}` as TranslationKey)}</option>)}
      </select>
    </label>
  )

  return (
    <Card className="mb-4">
      <h3>{t(locale, `colony.${action}Title` as TranslationKey, { hive: colony.tag })}</h3>
      <form className="form-grid" onSubmit={(e) => void submit(e)}>
        <label>{t(locale, 'colony.day')}
          <DateInput locale={locale} required max={today} min={colony.startedOn ?? undefined}
            value={value('day')} onChange={(e) => set('day', e.target.value)} />
        </label>
        {action === 'split' && (
          <label>{t(locale, 'colony.newTag')}
            <input required maxLength={60} value={value('tag')} onChange={(e) => set('tag', e.target.value)} />
          </label>
        )}
        {action === 'harvest' && (
          <label>{t(locale, 'colony.honeyKg')}
            <input required type="number" min="0.001" step="0.001" value={value('kg')} onChange={(e) => set('kg', e.target.value)} />
          </label>
        )}
        {action === 'inspect' && (
          <>
            {select('queen', 'colony.queen', ['yes', 'no'], 'colony.queenOption')}
            {select('brood', 'colony.brood', LEVELS, 'colony.level')}
            {select('stores', 'colony.stores', LEVELS, 'colony.level')}
            {select('temperament', 'colony.temperament', TEMPERAMENTS, 'colony.temperament')}
            <label>{t(locale, 'colony.pests')}
              <input maxLength={300} value={value('pests')} onChange={(e) => set('pests', e.target.value)} />
            </label>
          </>
        )}
        <label>{t(locale, 'colony.note')}
          <input maxLength={300} value={value('note')} onChange={(e) => set('note', e.target.value)} />
        </label>
        <div className="flex gap-2">
          <Button variant="primary" type="submit" disabled={saving}>{t(locale, 'colony.save')}</Button>
          <Button disabled={saving} onClick={onClose}>{t(locale, 'colony.cancel')}</Button>
        </div>
      </form>
      {err && <Notice tone="error">{err}</Notice>}
    </Card>
  )
}
