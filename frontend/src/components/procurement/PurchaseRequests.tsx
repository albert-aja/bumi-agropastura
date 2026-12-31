import { useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtDate, fmtNum } from '../../lib/locale'
import type { PurchaseRequest, PurchaseSuggestion, PurchaseSuggestions } from '../../types/api'
import { Badge, Button, EmptyState } from '../ui'
import ResponsiveTable from './ResponsiveTable'
import type { OrderDraft } from './StockOrderForm'

/** The approved lines that are not on an order yet. */
export function orderDraft(request: PurchaseRequest): OrderDraft {
  return {
    lines: request.lines.filter((l) => !l.orderCode)
      .map((l) => ({ itemId: l.itemId, quantity: l.quantity, requestLineId: l.id })),
  }
}

export function Suggestions({ data, onCreate, busy, locale }: {
  data: PurchaseSuggestions; busy: boolean; locale: Locale
  onCreate: (lines: { itemId: string; quantity: number; neededBy: string | null; source: string }[]) => void
}) {
  const [picked, setPicked] = useState<Record<string, string>>({})
  const lines = data.suggestions.filter((s) => s.itemId in picked).map((s) => ({
    itemId: s.itemId, quantity: Number(picked[s.itemId].replace(',', '.')), neededBy: s.neededBy,
    source: s.reasons.includes('FORECAST') ? 'forecast' : 'low_stock',
  }))
  const toggle = (s: PurchaseSuggestion) => setPicked((p) => {
    const next = { ...p }
    if (s.itemId in next) delete next[s.itemId]
    else next[s.itemId] = String(s.suggestedQty)
    return next
  })

  return (
    <section className="space-y-2">
      <h3>{t(locale, 'prc.suggestions')}</h3>
      <p className="muted text-sm">{t(locale, 'prc.suggestionsHelp')}</p>
      {data.unlinkedForecastLines > 0 && <p className="muted text-sm">{t(locale, 'prc.unlinked', { count: data.unlinkedForecastLines })}</p>}
      {data.suggestions.length === 0 ? <EmptyState>{t(locale, 'prc.noSuggestions')}</EmptyState> : (
        <>
          <ResponsiveTable<PurchaseSuggestion> rows={data.suggestions} rowKey={(s) => s.itemId} columns={[
            { label: t(locale, 'prc.item'), render: (s) => (
              <label className="flex items-center gap-2">
                <input type="checkbox" checked={s.itemId in picked} onChange={() => toggle(s)} />
                <span>{s.itemName} {s.placeholder && <Badge tone="warn">{t(locale, 'mrp.placeholderTag')}</Badge>}</span>
              </label>
            ) },
            { label: t(locale, 'prc.why'), render: (s) => s.reasons.map((r) => t(locale, `prc.why.${r}`)).join(', ') },
            { label: t(locale, 'prc.incoming'), render: (s) => `${fmtNum(s.incomingQty, locale)} ${s.uomCode}` },
            { label: t(locale, 'prc.neededBy'), render: (s) => s.neededBy ? fmtDate(s.neededBy, locale) : '—' },
            { label: t(locale, 'prc.orderBy'), render: (s) => s.orderBy
              ? <span className={s.orderBy < new Date().toLocaleDateString('en-CA') ? 'inv-warn' : ''}>{fmtDate(s.orderBy, locale)}</span> : '—' },
            { label: t(locale, 'prc.quantity'), render: (s) => s.itemId in picked
              ? <input inputMode="decimal" aria-label={`${t(locale, 'prc.quantity')} ${s.itemName}`} value={picked[s.itemId]}
                  onChange={(e) => setPicked({ ...picked, [s.itemId]: e.target.value })} />
              : `${fmtNum(s.suggestedQty, locale)} ${s.uomCode}` },
          ]} />
          <Button variant="primary" disabled={busy || lines.length === 0 || lines.some((l) => !(l.quantity > 0))}
            onClick={() => { onCreate(lines); setPicked({}) }}>
            {t(locale, 'prc.createDraft')}
          </Button>
        </>
      )}
    </section>
  )
}

export default function PurchaseRequests({ farmId, requests, suggestions, isManager, onOrder, onChanged, onError, locale }: {
  farmId: string; requests: PurchaseRequest[]; suggestions: PurchaseSuggestions; isManager: boolean
  onOrder: (draft: OrderDraft) => void; onChanged: () => Promise<void>; onError: (e: unknown) => void; locale: Locale
}) {
  const [notes, setNotes] = useState<Record<string, string>>({})
  const [busy, setBusy] = useState(false)

  const run = async (call: () => Promise<unknown>) => {
    setBusy(true)
    try {
      await call()
      await onChanged()
    } catch (e) { onError(e) } finally { setBusy(false) }
  }
  const act = (r: PurchaseRequest, action: 'submit' | 'approve' | 'reject' | 'cancel') =>
    void run(() => api.prcRequestAction(farmId, r.id, action,
      action === 'approve' || action === 'reject' ? { note: notes[r.id]?.trim() || null } : undefined))

  return (
    <div className="space-y-4">
      <Suggestions data={suggestions} busy={busy} locale={locale}
        onCreate={(lines) => void run(() => api.prcCreateRequest(farmId, { note: null, lines }, crypto.randomUUID()))} />
      <section className="space-y-2">
        <h3>{t(locale, 'prc.requests')}</h3>
        {requests.length === 0 && <EmptyState>{t(locale, 'prc.noRequests')}</EmptyState>}
        {requests.map((r) => (
          <article key={r.id} className="card space-y-2 p-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <strong>{fmtDate(new Date(r.createdAt).toLocaleDateString('en-CA'), locale)}</strong>
              <Badge tone={r.status === 'approved' ? 'ok' : 'flag'}>{t(locale, `prc.requestStatus.${r.status}`)}</Badge>
            </div>
            <ul className="text-sm">
              {r.lines.map((l) => (
                <li key={l.id}>
                  {l.itemName}: {fmtNum(l.quantity, locale)} {l.uomCode}
                  {l.orderCode && <span className="muted"> · {t(locale, 'prc.onOrder', { code: l.orderCode })}</span>}
                </li>
              ))}
            </ul>
            {r.decisionNote && <p className="muted text-sm">{r.decisionNote}</p>}
            {r.samePerson && <p className="muted text-sm">{t(locale, 'prc.samePerson')}</p>}
            {r.status === 'submitted' && isManager && (
              <label>{t(locale, 'prc.note')}<input maxLength={500} value={notes[r.id] ?? ''} onChange={(e) => setNotes({ ...notes, [r.id]: e.target.value })} /></label>
            )}
            <span className="flex flex-wrap gap-2">
              {r.status === 'draft' && <Button variant="primary" disabled={busy} onClick={() => act(r, 'submit')}>{t(locale, 'prc.submit')}</Button>}
              {r.status === 'submitted' && isManager && <>
                <Button variant="primary" disabled={busy} onClick={() => act(r, 'approve')}>{t(locale, 'prc.approve')}</Button>
                <Button disabled={busy || !notes[r.id]?.trim()} onClick={() => act(r, 'reject')}>{t(locale, 'prc.reject')}</Button>
              </>}
              {r.status === 'approved' && isManager && r.lines.some((l) => !l.orderCode) && (
                <Button variant="primary" onClick={() => onOrder(orderDraft(r))}>{t(locale, 'prc.createOrder')}</Button>
              )}
              {(r.status === 'draft' || r.status === 'submitted' || (r.status === 'approved' && isManager)) && (
                <Button disabled={busy} onClick={() => act(r, 'cancel')}>{t(locale, 'prc.cancelRequest')}</Button>
              )}
            </span>
          </article>
        ))}
      </section>
    </div>
  )
}
