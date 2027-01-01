import { useEffect, useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale, type TranslationKey } from '../../i18n'
import { fmtDate } from '../../lib/locale'
import { atLeast } from '../../lib/roles'
import type { Farm, ParasiteCueList, ParasiteCueRow, ParasiteCueState } from '../../types/api'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, TableCard } from '../ui'

const STATE_TONES: Record<ParasiteCueState, 'bad' | 'warn' | 'ok' | 'neutral'> = {
  OVERDUE: 'bad',
  FOLLOW_UP_DUE: 'warn',
  DUE_SOON: 'warn',
  DEFERRED: 'neutral',
  ON_TRACK: 'ok',
  UNSCHEDULED: 'neutral',
}

function makeUuid(): string {
  return crypto.randomUUID()
}

export function ParasiteCueTable({
  cues,
  locale,
  canAck,
  canDefer,
  saving,
  asOf,
  onSelectAction,
}: {
  cues: ParasiteCueRow[]
  locale: Locale
  canAck: boolean
  canDefer: boolean
  saving: boolean
  asOf: string
  onSelectAction: (cue: ParasiteCueRow, action: 'acknowledge' | 'defer') => void
}) {
  return (
    <TableCard>
      <thead>
        <tr>
          <th>{t(locale, 'parasite.col.herd')}</th>
          <th>{t(locale, 'parasite.col.type')}</th>
          <th>{t(locale, 'parasite.col.state')}</th>
          <th>{t(locale, 'parasite.col.interval')}</th>
          <th>{t(locale, 'parasite.col.lastTreatment')}</th>
          <th>{t(locale, 'parasite.col.nextDue')}</th>
          <th>{t(locale, 'parasite.col.days')}</th>
          <th>{t(locale, 'parasite.col.rotation')}</th>
          <th>{t(locale, 'parasite.col.actions')}</th>
        </tr>
      </thead>
      <tbody>
        {cues.map((cue) => (
          <tr key={cue.cueKey}>
            <td>
              <strong>{cue.groupCode ?? cue.groupName ?? cue.groupId}</strong>
              {cue.groupName && cue.groupCode && cue.groupName !== cue.groupCode && (
                <div className="muted">{cue.groupName}</div>
              )}
              {cue.targetNote && <div className="muted">{cue.targetNote}</div>}
            </td>
            <td>
              <Badge tone="neutral">{t(locale, `parasite.type.${cue.cueType}` as TranslationKey)}</Badge>
              {cue.paddockLabel && <div className="muted">{t(locale, 'parasite.paddockDetail', { label: cue.paddockLabel })}</div>}
              {cue.seasonLabel && <div className="muted">{t(locale, 'parasite.seasonDetail', { label: cue.seasonLabel })}</div>}
            </td>
            <td>
              <Badge tone={STATE_TONES[cue.state]}>
                {t(locale, `parasite.state.${cue.state}` as TranslationKey)}
              </Badge>
              {cue.deferred && cue.deferredUntil && (
                <div className="muted">{t(locale, 'parasite.deferredUntil', { date: fmtDate(cue.deferredUntil, locale) })}</div>
              )}
              {cue.acknowledged && !cue.deferred && (
                <div className="muted">{t(locale, 'parasite.acknowledged')}</div>
              )}
            </td>
            <td>{cue.intervalDays == null ? '—' : t(locale, 'parasite.daysLabel', { days: cue.intervalDays })}</td>
            <td>{cue.lastTreatmentDate == null ? '—' : fmtDate(cue.lastTreatmentDate, locale)}</td>
            <td>{cue.nextDueDate == null ? '—' : fmtDate(cue.nextDueDate, locale)}</td>
            <td>{cue.daysUntilDue == null ? '—' : t(locale, 'parasite.daysLabel', { days: cue.daysUntilDue })}</td>
            <td>
              {cue.rotationHint?.lastModeOfActionGroup ? (
                <Badge tone={cue.rotationHint.warning ? 'warn' : 'neutral'}>
                  {t(
                    locale,
                    cue.rotationHint.warning ? 'parasite.rotationWarning' : 'parasite.rotationOk',
                    { group: cue.rotationHint.lastModeOfActionGroup, count: cue.rotationHint.consecutiveCount },
                  )}
                </Badge>
              ) : '—'}
            </td>
            <td>
              <div className="flex gap-2">
                {canAck && (
                  <Button disabled={saving} onClick={() => onSelectAction(cue, 'acknowledge')}>
                    {t(locale, 'parasite.acknowledge')}
                  </Button>
                )}
                {canDefer && (
                  <Button disabled={saving} onClick={() => onSelectAction(cue, 'defer')}>
                    {t(locale, 'parasite.defer')}
                  </Button>
                )}
              </div>
            </td>
          </tr>
        ))}
      </tbody>
    </TableCard>
  )
}

export default function ParasiteControlPanel({ farm, locale }: { farm: Farm; locale: Locale }) {
  const [data, setData] = useState<ParasiteCueList | null>(null)
  const [loading, setLoading] = useState(true)
  const [err, setErr] = useState('')
  const [notice, setNotice] = useState('')
  const [reload, setReload] = useState(0)

  const [activeAction, setActiveAction] = useState<{ cue: ParasiteCueRow; action: 'acknowledge' | 'defer' } | null>(null)
  const [reason, setReason] = useState('')
  const [deferUntil, setDeferUntil] = useState('')
  const [saving, setSaving] = useState(false)

  const [schedGroupId, setSchedGroupId] = useState('')
  const [schedEnabled, setSchedEnabled] = useState(true)
  const [schedInterval, setSchedInterval] = useState('60')
  const [schedDueSoon, setSchedDueSoon] = useState('7')
  const [schedNote, setSchedNote] = useState('')
  const [moveEnabled, setMoveEnabled] = useState(false)
  const [moveOffsetDays, setMoveOffsetDays] = useState('7')
  const [seasonEnabled, setSeasonEnabled] = useState(false)
  const [seasonLabel, setSeasonLabel] = useState('')
  const [seasonStartMonth, setSeasonStartMonth] = useState('11')
  const [seasonStartDay, setSeasonStartDay] = useState('1')
  const [seasonEndMonth, setSeasonEndMonth] = useState('3')
  const [seasonEndDay, setSeasonEndDay] = useState('31')

  const isVet = farm.role === 'vet'
  const canAck = isVet || atLeast(farm.role, 'field_operator')
  const canDefer = isVet || atLeast(farm.role, 'supervisor')
  const canSchedule = isVet || atLeast(farm.role, 'manager')

  useEffect(() => {
    let active = true
    setLoading(true)
    setErr('')
    api.parasiteControlCues(farm.id)
      .then((res) => {
        if (!active) return
        setData(res)
        if (!schedGroupId) {
          const firstHerd = res.cues.find((c) => c.cueType === 'INTERVAL')
          if (firstHerd) setSchedGroupId(firstHerd.groupId)
        }
      })
      .catch((e) => { if (active) setErr(e instanceof Error ? e.message : String(e)) })
      .finally(() => { if (active) setLoading(false) })
    return () => { active = false }
  }, [farm.id, reload])

  const submitAction = async (e: FormEvent) => {
    e.preventDefault()
    if (!activeAction || !reason.trim()) return
    setSaving(true)
    setErr('')
    setNotice('')
    const id = makeUuid()
    try {
      if (activeAction.action === 'acknowledge') {
        await api.acknowledgeParasiteCue(farm.id, {
          id,
          groupId: activeAction.cue.groupId,
          cueKey: activeAction.cue.cueKey,
          reason: reason.trim(),
        }, id)
      } else {
        await api.deferParasiteCue(farm.id, {
          id,
          groupId: activeAction.cue.groupId,
          cueKey: activeAction.cue.cueKey,
          deferUntil,
          reason: reason.trim(),
        }, id)
      }
      setActiveAction(null)
      setReason('')
      setDeferUntil('')
      setNotice(t(locale, 'parasite.actionSaved'))
      setReload((n) => n + 1)
    } catch (ex) {
      setErr(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setSaving(false)
    }
  }

  const submitSchedule = async (e: FormEvent) => {
    e.preventDefault()
    if (!schedGroupId) return
    setSaving(true)
    setErr('')
    setNotice('')
    const id = makeUuid()
    try {
      await api.saveParasiteSchedule(farm.id, {
        id,
        groupId: schedGroupId,
        enabled: schedEnabled,
        intervalDays: schedEnabled ? Number(schedInterval) : null,
        dueSoonDays: Number(schedDueSoon),
        targetNote: schedNote.trim() || null,
        paddockMoveEnabled: moveEnabled,
        paddockMoveOffsetDays: moveEnabled ? Number(moveOffsetDays) : null,
        seasonEnabled,
        seasonStartMonth: seasonEnabled ? Number(seasonStartMonth) : null,
        seasonStartDay: seasonEnabled ? Number(seasonStartDay) : null,
        seasonEndMonth: seasonEnabled ? Number(seasonEndMonth) : null,
        seasonEndDay: seasonEnabled ? Number(seasonEndDay) : null,
        seasonLabel: seasonEnabled ? (seasonLabel.trim() || null) : null,
      }, id)
      setSchedNote('')
      setNotice(t(locale, 'parasite.scheduleSaved'))
      setReload((n) => n + 1)
    } catch (ex) {
      setErr(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setSaving(false)
    }
  }

  const herds = data
    ? Array.from(new Map(data.cues.filter((c) => c.cueType === 'INTERVAL').map((c) => [c.groupId, c])).values())
    : []

  return (
    <section className="page">
      <SectionHeader title={t(locale, 'parasite.heading')} />
      <Notice tone="warn">{t(locale, 'parasite.advisory')}</Notice>
      {data && <p className="muted">{t(locale, 'parasite.asOf', { date: fmtDate(data.asOf, locale), tz: data.timezone })}</p>}
      {err && <Notice tone="error">{err}</Notice>}
      {notice && <p role="status" className="muted">{notice}</p>}
      {loading && <p role="status">{t(locale, 'ui.loading')}</p>}

      {!loading && data && data.cues.length === 0 && (
        <EmptyState>{t(locale, 'parasite.empty')}</EmptyState>
      )}

      {!loading && data && data.cues.length > 0 && (
        <ParasiteCueTable
          cues={data.cues}
          locale={locale}
          canAck={canAck}
          canDefer={canDefer}
          saving={saving}
          asOf={data.asOf}
          onSelectAction={(cue, action) => {
            setActiveAction({ cue, action })
            setReason('')
            setDeferUntil(action === 'defer' ? data.asOf : '')
          }}
        />
      )}

      {activeAction && (
        <Card className="mt-4">
          <h3>
            {t(locale, activeAction.action === 'acknowledge' ? 'parasite.acknowledge' : 'parasite.defer')} ·{' '}
            {activeAction.cue.groupCode ?? activeAction.cue.groupName ?? activeAction.cue.groupId}
          </h3>
          <form className="grid gap-3 md:grid-cols-2" onSubmit={submitAction}>
            {activeAction.action === 'defer' && (
              <label>
                {t(locale, 'parasite.deferUntilLabel')}
                <input
                  type="date"
                  value={deferUntil}
                  min={data?.asOf}
                  onChange={(e) => setDeferUntil(e.target.value)}
                  required
                />
              </label>
            )}
            <label>
              {t(locale, 'parasite.reasonLabel')}
              <input
                type="text"
                value={reason}
                maxLength={500}
                onChange={(e) => setReason(e.target.value)}
                required
              />
            </label>
            <div className="flex gap-2">
              <Button variant="primary" type="submit" disabled={saving}>{t(locale, 'parasite.submit')}</Button>
              <Button type="button" disabled={saving} onClick={() => setActiveAction(null)}>{t(locale, 'parasite.cancel')}</Button>
            </div>
          </form>
        </Card>
      )}

      {canSchedule && herds.length > 0 && (
        <Card className="mt-4">
          <h3>{t(locale, 'parasite.scheduleHeading')}</h3>
          <form className="grid gap-3 md:grid-cols-3" onSubmit={submitSchedule}>
            <label>
              {t(locale, 'parasite.col.herd')}
              <select value={schedGroupId} onChange={(e) => setSchedGroupId(e.target.value)} required>
                {herds.map((h) => (
                  <option key={h.groupId} value={h.groupId}>{h.groupCode ?? h.groupName ?? h.groupId}</option>
                ))}
              </select>
            </label>
            <label className="flex items-center gap-2">
              <input
                type="checkbox"
                checked={schedEnabled}
                onChange={(e) => setSchedEnabled(e.target.checked)}
              />
              {t(locale, 'parasite.scheduleEnabled')}
            </label>
            {schedEnabled && (
              <label>
                {t(locale, 'parasite.intervalDays')}
                <input
                  type="number"
                  min={7}
                  max={365}
                  value={schedInterval}
                  onChange={(e) => setSchedInterval(e.target.value)}
                  required
                />
              </label>
            )}
            <label>
              {t(locale, 'parasite.dueSoonDays')}
              <input
                type="number"
                min={1}
                max={60}
                value={schedDueSoon}
                onChange={(e) => setSchedDueSoon(e.target.value)}
                required
              />
            </label>
            <label>
              {t(locale, 'parasite.targetNote')}
              <input
                type="text"
                maxLength={300}
                value={schedNote}
                onChange={(e) => setSchedNote(e.target.value)}
              />
            </label>
            <label className="flex items-center gap-2">
              <input
                type="checkbox"
                checked={moveEnabled}
                onChange={(e) => setMoveEnabled(e.target.checked)}
              />
              {t(locale, 'parasite.paddockMoveEnabled')}
            </label>
            {moveEnabled && (
              <label>
                {t(locale, 'parasite.paddockMoveOffsetDays')}
                <input
                  type="number"
                  min={0}
                  max={60}
                  value={moveOffsetDays}
                  onChange={(e) => setMoveOffsetDays(e.target.value)}
                  required
                />
              </label>
            )}
            <label className="flex items-center gap-2">
              <input
                type="checkbox"
                checked={seasonEnabled}
                onChange={(e) => setSeasonEnabled(e.target.checked)}
              />
              {t(locale, 'parasite.seasonEnabled')}
            </label>
            {seasonEnabled && (
              <>
                <label>
                  {t(locale, 'parasite.seasonLabel')}
                  <input
                    type="text"
                    maxLength={80}
                    value={seasonLabel}
                    onChange={(e) => setSeasonLabel(e.target.value)}
                  />
                </label>
                <label>
                  {t(locale, 'parasite.seasonStart')}
                  <div className="flex gap-2">
                    <input type="number" min={1} max={12} value={seasonStartMonth} onChange={(e) => setSeasonStartMonth(e.target.value)} required />
                    <input type="number" min={1} max={31} value={seasonStartDay} onChange={(e) => setSeasonStartDay(e.target.value)} required />
                  </div>
                </label>
                <label>
                  {t(locale, 'parasite.seasonEnd')}
                  <div className="flex gap-2">
                    <input type="number" min={1} max={12} value={seasonEndMonth} onChange={(e) => setSeasonEndMonth(e.target.value)} required />
                    <input type="number" min={1} max={31} value={seasonEndDay} onChange={(e) => setSeasonEndDay(e.target.value)} required />
                  </div>
                </label>
              </>
            )}
            <div>
              <Button variant="primary" type="submit" disabled={saving}>{t(locale, 'parasite.saveSchedule')}</Button>
            </div>
          </form>
        </Card>
      )}
    </section>
  )
}
