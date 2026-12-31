import { useCallback, useEffect, useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtDate, fmtNum } from '../../lib/locale'
import type { StockCount, StockCountLine } from '../../types/api'
import { Badge, Button, EmptyState, Notice } from '../ui'
import ResponsiveTable from '../procurement/ResponsiveTable'

export interface Choice { apply?: boolean; reason?: string; timing?: string }

const difference = (l: StockCountLine) =>
  l.countedQty == null || l.bookAtCount == null ? null : l.countedQty - l.bookAtCount

/** Lines a supervisor has to decide: a counted lot that differs, or one that moved afterwards. */
export const needsDecision = (l: StockCountLine) =>
  l.id != null && l.countedQty != null && !l.flags.includes('UNKNOWN_LOT')
  && (difference(l) !== 0 || l.flags.includes('MOVED_SINCE_COUNT') || l.flags.includes('COUNTED_AGAIN'))

/** The decisions to send, or null while one is incomplete. */
export function postDecisions(count: StockCount, choices: Record<string, Choice>) {
  const lines = []
  for (const l of count.lines.filter(needsDecision)) {
    const choice = choices[l.id!] ?? {}
    const apply = choice.apply ?? !l.flags.includes('COUNTED_AGAIN')
    const reason = choice.reason?.trim() || null
    if (!apply && !reason) return null
    if (apply && l.flags.includes('COUNTED_AGAIN')) return null
    if (apply && l.flags.includes('MOVED_SINCE_COUNT') && !choice.timing) return null
    lines.push({ lineId: l.id!, apply, reason, movementTiming: apply ? choice.timing ?? null : null })
  }
  return lines
}

export function CountCard({ count, showCost, busy, onPost, onReject, locale }: {
  count: StockCount; showCost: boolean; busy: boolean; locale: Locale
  onPost: (lines: NonNullable<ReturnType<typeof postDecisions>>, note: string | null) => void
  onReject: (note: string) => void
}) {
  const [choices, setChoices] = useState<Record<string, Choice>>({})
  const [note, setNote] = useState('')
  const open = count.status === 'submitted'
  const decisions = postDecisions(count, choices)
  const set = (id: string, next: Choice) => setChoices((c) => ({ ...c, [id]: { ...c[id], ...next } }))
  // Once posted, show what was applied rather than the raw gap.
  const shown = (l: StockCountLine) => count.status === 'posted' ? l.correctionQty ?? difference(l) : difference(l)
  const qty = (n: number | null | undefined, l: StockCountLine) => n == null ? '—' : `${fmtNum(n, locale)} ${l.uomCode}`

  return (
    <article className="card space-y-2 p-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <strong>{count.binCode} · {fmtDate(new Date(count.countedAt).toLocaleDateString('en-CA'), locale)}</strong>
        <Badge tone={count.status === 'posted' ? 'ok' : 'flag'}>{t(locale, `count.status.${count.status}`)}</Badge>
      </div>
      {count.notes && <p className="muted text-sm">{count.notes}</p>}
      {count.decisionNote && <p className="muted text-sm">{count.decisionNote}</p>}
      {count.samePerson && <p className="muted text-sm">{t(locale, 'prc.samePerson')}</p>}
      <ResponsiveTable<StockCountLine> rows={count.lines} rowKey={(l) => l.id ?? `missing-${l.lotId}`} columns={[
        { label: t(locale, 'prc.item'), render: (l) => (
          <span>{l.itemName} · {l.lotCode}{' '}
            {l.flags.map((f) => <Badge key={f} tone="warn">{t(locale, `count.flag.${f}`)}</Badge>)}
          </span>
        ) },
        { label: t(locale, 'count.counted'), render: (l) => qty(l.countedQty, l) },
        { label: t(locale, 'count.book'), render: (l) => qty(l.bookAtCount, l) },
        { label: t(locale, 'count.difference'), render: (l) => qty(shown(l), l) },
        ...(showCost ? [{ label: t(locale, 'count.value'), render: (l: StockCountLine) => {
          const d = shown(l)
          return d == null || l.unitCostIdr == null ? '—' : `Rp ${fmtNum(d * l.unitCostIdr, locale)}`
        } }] : []),
        { label: t(locale, 'count.decision'), render: (l) => !open || !needsDecision(l) ? '—' : (
          <span className="flex flex-col gap-1">
            <label className="flex items-center gap-2">
              <input type="checkbox" checked={choices[l.id!]?.apply ?? !l.flags.includes('COUNTED_AGAIN')}
                disabled={l.flags.includes('COUNTED_AGAIN')} onChange={(e) => set(l.id!, { apply: e.target.checked })} />
              {t(locale, 'count.apply')}
            </label>
            {l.flags.includes('MOVED_SINCE_COUNT') && (
              <select aria-label={`${t(locale, 'count.timing')} ${l.itemName}`} value={choices[l.id!]?.timing ?? ''}
                onChange={(e) => set(l.id!, { timing: e.target.value })}>
                <option value="">{t(locale, 'count.timing')}</option>
                <option value="after_count">{t(locale, 'count.afterCount')}</option>
                <option value="before_count">{t(locale, 'count.beforeCount')}</option>
              </select>
            )}
            <input aria-label={`${t(locale, 'count.reason')} ${l.itemName}`} placeholder={t(locale, 'count.reason')} maxLength={300}
              value={choices[l.id!]?.reason ?? ''} onChange={(e) => set(l.id!, { reason: e.target.value })} />
          </span>
        ) },
      ]} />
      {open && (
        <>
          <label>{t(locale, 'prc.note')}<input maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} /></label>
          <span className="flex flex-wrap gap-2">
            <Button variant="primary" disabled={busy || !decisions} onClick={() => onPost(decisions!, note.trim() || null)}>
              {t(locale, 'count.post')}
            </Button>
            <Button disabled={busy || !note.trim()} onClick={() => onReject(note.trim())}>{t(locale, 'prc.reject')}</Button>
          </span>
        </>
      )}
    </article>
  )
}

export default function StockCountReview({ farmId, showCost, onStockChanged, locale }: {
  farmId: string; showCost: boolean; onStockChanged: () => void; locale: Locale
}) {
  const [counts, setCounts] = useState<StockCount[]>([])
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const load = useCallback(async () => setCounts(await api.invCounts(farmId)), [farmId])
  const fail = (e: unknown) => setError(e instanceof Error ? e.message : String(e))
  useEffect(() => { void load().catch(fail) }, [load])

  const run = async (call: () => Promise<unknown>) => {
    setBusy(true)
    setError(null)
    try {
      await call()
      await load()
      onStockChanged()
    } catch (e) { fail(e) } finally { setBusy(false) }
  }

  return (
    <section className="space-y-3">
      <Notice tone="warn">{t(locale, 'count.syncFirst')}</Notice>
      {error && <Notice tone="error">{error}</Notice>}
      {counts.length === 0 && <EmptyState>{t(locale, 'count.none')}</EmptyState>}
      {counts.map((c) => (
        <CountCard key={c.id} count={c} showCost={showCost} busy={busy} locale={locale}
          onPost={(lines, note) => void run(() => api.invPostCount(farmId, c.id, { lines, note }))}
          onReject={(note) => void run(() => api.invRejectCount(farmId, c.id, { note }))} />
      ))}
    </section>
  )
}
