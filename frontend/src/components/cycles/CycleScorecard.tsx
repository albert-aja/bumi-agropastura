import { useEffect, useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { formatEnumLabel } from '../../lib/format'
import { fmtDate, fmtFixed, fmtNum } from '../../lib/locale'
import { makeIdempotencyKey } from '../../lib/wizard'
import type { CycleMetric, CycleScorecard as Scorecard, CycleType } from '../../types/api'
import { Badge, Button, Card, Notice, SectionHeader } from '../ui'

export const LABELS: Record<CycleMetric['key'], string> = {
  duration_days: 'cycle.metric.duration',
  yield_kg: 'cycle.metric.yield',
  survival_pct: 'cycle.metric.survival',
  fcr: 'cycle.metric.fcr',
  unit_cost_idr: 'cycle.metric.unitCost',
}

const REASONS: Record<string, string> = {
  no_harvest: 'cycle.reason.noHarvest',
  no_harvest_weight: 'cycle.reason.noHarvestWeight',
  no_stocked_count: 'cycle.reason.noStockedCount',
  no_stocked_weight: 'cycle.reason.noStockedWeight',
  count_incomplete: 'cycle.reason.countIncomplete',
  no_gain: 'cycle.reason.noGain',
  not_fed: 'cycle.reason.notFed',
  no_cost: 'cycle.reason.noCost',
  no_output: 'cycle.reason.noOutput',
  no_sale: 'cycle.reason.noSale',
  no_sale_weight: 'cycle.reason.noSaleWeight',
  no_weighing: 'cycle.reason.noWeighing',
}

const NOTES: Record<string, string> = {
  labour_not_included: 'cycle.note.labour',
  equipment_not_included: 'cycle.note.equipment',
  yield_estimated: 'cycle.note.yieldEstimated',
}

const SEVERITY: Record<string, string> = {
  CRITICAL: 'cycle.severity.critical',
  WARNING: 'cycle.severity.warning',
  INFO: 'cycle.severity.info',
}

export function amount(key: CycleMetric['key'], value: number, locale: Locale): string {
  switch (key) {
    case 'duration_days': return t(locale, value === 1 ? 'cycle.unit.day' : 'cycle.unit.days', { n: fmtNum(value, locale) })
    case 'yield_kg': return `${fmtNum(value, locale)} kg`
    case 'survival_pct': return `${fmtNum(value, locale)}%`
    case 'fcr': return fmtFixed(value, locale, 2)
    case 'unit_cost_idr': return `Rp ${fmtNum(value, locale, 0)}`
  }
}

function difference(key: CycleMetric['key'], diff: number, locale: Locale): string {
  const sign = diff > 0 ? '+' : diff < 0 ? '−' : ''
  const size = Math.abs(diff)
  // a difference of two percentages is in points, not percent
  return sign + (key === 'survival_pct' ? t(locale, 'cycle.unit.points', { n: fmtNum(size, locale) }) : amount(key, size, locale))
}

/** The saved plan-against-result card of a closed cycle, newest revision first. */
export default function CycleScorecard({ farmId, type, subjectId, locale, canRevise }: {
  farmId: string
  type: CycleType
  subjectId: string
  locale: Locale
  canRevise: boolean
}) {
  const [cards, setCards] = useState<Scorecard[] | null>(null)
  const [picked, setPicked] = useState<number | null>(null)
  const [writing, setWriting] = useState(false)
  const [reason, setReason] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    let live = true
    setCards(null)
    setPicked(null)
    setWriting(false)
    setReason('')
    setError('')
    api.cycleScorecards(farmId, type, subjectId)
      .then((list) => { if (live) setCards(list) })
      .catch((e: Error) => { if (live) setError(e.message) })
    return () => { live = false }
  }, [farmId, type, subjectId])

  const save = async (why: string | null) => {
    setBusy(true)
    setError('')
    try {
      await api.reviseCycleScorecard(farmId, type, subjectId, why, makeIdempotencyKey())
      setCards(await api.cycleScorecards(farmId, type, subjectId))
      setPicked(null)
      setWriting(false)
      setReason('')
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  const submit = (e: FormEvent) => {
    e.preventDefault()
    void save(reason.trim())
  }

  if (!cards) return error ? <Notice tone="error">{error}</Notice> : null

  const card = cards.find((c) => c.revision === picked) ?? cards[0]
  if (!card) {
    return (
      <Card>
        {error && <Notice tone="error">{error}</Notice>}
        <p className="muted text-sm">{t(locale, 'cycle.preparing')}</p>
        {canRevise && (
          <Button disabled={busy} onClick={() => void save(null)}>{t(locale, 'cycle.create')}</Button>
        )}
      </Card>
    )
  }

  return (
    <Card>
      <SectionHeader title={t(locale, 'cycle.result.title', { label: card.label })}
        description={t(locale, 'cycle.result.period', { from: fmtDate(card.startedOn, locale), to: fmtDate(card.endedOn, locale) })} />
      {error && <Notice tone="error">{error}</Notice>}
      <div className="text-xs muted">
        {t(locale, card.automatic ? 'cycle.revision.automatic' : 'cycle.revision', { n: card.revision })}
        {card.reason && <> · {card.reason}</>}
      </div>
      {cards.length > 1 && (
        <label>
          {t(locale, 'cycle.revision.pick')}
          <select value={card.revision} onChange={(e) => setPicked(Number(e.target.value))}>
            {cards.map((c) => (
              <option key={c.revision} value={c.revision}>{t(locale, 'cycle.revision', { n: c.revision })}</option>
            ))}
          </select>
        </label>
      )}
      <div className="overflow-x-auto">
        <table>
          <thead>
            <tr>
              <th />
              <th>{t(locale, 'cycle.col.plan')}</th>
              <th>{t(locale, 'cycle.col.result')}</th>
              <th>{t(locale, 'cycle.col.difference')}</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {card.metrics.map((m) => (
              <tr key={m.key}>
                <th scope="row">{t(locale, LABELS[m.key])}</th>
                <td>{m.planned == null ? t(locale, 'cycle.noTarget') : amount(m.key, m.planned, locale)}</td>
                <td>
                  {m.actual == null
                    ? m.missing.map((r) => <div key={r} className="text-xs muted">{REASONS[r] ? t(locale, REASONS[r]) : r}</div>)
                    : amount(m.key, m.actual, locale)}
                  {m.actual == null && m.missing.length === 0 && '—'}
                </td>
                <td>{m.diff == null ? '' : difference(m.key, m.diff, locale)}</td>
                <td>
                  {m.verdict && (
                    <Badge tone={m.verdict === 'worse' ? 'warn' : 'flag'}>{t(locale, `cycle.verdict.${m.verdict}`)}</Badge>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {card.notes.map((n) => (
        <div key={n} className="text-xs muted">{NOTES[n] ? t(locale, NOTES[n]) : n}</div>
      ))}
      <div className="stack gap-1 mt-3">
        <strong className="text-sm">{t(locale, 'cycle.alerts.title')}</strong>
        {card.alerts.length === 0 && <div className="text-xs muted">{t(locale, 'cycle.alerts.none')}</div>}
        {card.alerts.map((a) => (
          <div key={a.code} className="text-sm">
            {SEVERITY[a.severity] ? t(locale, SEVERITY[a.severity]) : a.severity}
            {' · '}{formatEnumLabel(a.code, locale)}{' · '}
            {t(locale, a.occurrences === 1 ? 'cycle.alerts.once' : 'cycle.alerts.times', { n: a.occurrences })}
          </div>
        ))}
      </div>
      {canRevise && !writing && (
        <Button onClick={() => setWriting(true)}>{t(locale, 'cycle.update')}</Button>
      )}
      {canRevise && writing && (
        <form onSubmit={submit} className="stack gap-2 mt-3">
          <label>
            {t(locale, 'cycle.update.reason')}
            <textarea required maxLength={1000} value={reason} onChange={(e) => setReason(e.target.value)} />
          </label>
          <Button type="submit" variant="primary" disabled={busy || reason.trim() === ''}>{t(locale, 'cycle.update.save')}</Button>
        </form>
      )}
    </Card>
  )
}
