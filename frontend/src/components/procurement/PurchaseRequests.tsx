import { useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtDate, fmtNum } from '../../lib/locale'
import { makeIdempotencyKey } from '../../lib/wizard'
import type { InvItem, PurchaseRequest, PurchaseSuggestion, PurchaseSuggestions } from '../../types/api'
import { Badge, Button, Card, EmptyState } from '../ui'
import ResponsiveTable from './ResponsiveTable'
import type { OrderDraft } from './StockOrderForm'

type DraftLine = { itemId: string; quantity: string; neededBy: string; source: string }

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

function RequestLineEditor({
  items,
  lines,
  note,
  busy,
  submitLabel,
  onChangeLines,
  onChangeNote,
  onSubmit,
  onCancel,
  locale,
}: {
  items: InvItem[]
  lines: DraftLine[]
  note: string
  busy: boolean
  submitLabel: string
  onChangeLines: (next: DraftLine[]) => void
  onChangeNote: (next: string) => void
  onSubmit: () => void
  onCancel?: () => void
  locale: Locale
}) {
  const valid = lines.length > 0 && lines.every((l) => l.itemId && Number(l.quantity.replace(',', '.')) > 0)
  return (
    <div className="space-y-2">
      <label className="block text-sm">
        {t(locale, 'prc.note')}
        <input maxLength={1000} value={note} onChange={(e) => onChangeNote(e.target.value)} />
      </label>
      {lines.map((line, i) => (
        <div key={i} className="grid gap-2 sm:grid-cols-4 items-end">
          <label className="text-sm">
            {t(locale, 'prc.item')}
            <select value={line.itemId} onChange={(e) => onChangeLines(lines.map((x, j) => j === i ? { ...x, itemId: e.target.value } : x))}>
              <option value="">—</option>
              {items.map((it) => <option key={it.id} value={it.id}>{it.name} ({it.uomCode})</option>)}
            </select>
          </label>
          <label className="text-sm">
            {t(locale, 'prc.quantity')}
            <input inputMode="decimal" value={line.quantity}
              onChange={(e) => onChangeLines(lines.map((x, j) => j === i ? { ...x, quantity: e.target.value } : x))} />
          </label>
          <label className="text-sm">
            {t(locale, 'prc.neededBy')}
            <input type="date" value={line.neededBy}
              onChange={(e) => onChangeLines(lines.map((x, j) => j === i ? { ...x, neededBy: e.target.value } : x))} />
          </label>
          <Button disabled={busy || lines.length === 1}
            onClick={() => onChangeLines(lines.filter((_, j) => j !== i))}>
            {t(locale, 'prc.removeLine')}
          </Button>
        </div>
      ))}
      <div className="flex flex-wrap gap-2">
        <Button disabled={busy || items.length === 0}
          onClick={() => onChangeLines([...lines, { itemId: items[0]?.id ?? '', quantity: '', neededBy: '', source: 'manual' }])}>
          {t(locale, 'prc.addLine')}
        </Button>
        <Button variant="primary" disabled={busy || !valid} onClick={onSubmit}>{submitLabel}</Button>
        {onCancel && <Button disabled={busy} onClick={onCancel}>{t(locale, 'common.cancel')}</Button>}
      </div>
    </div>
  )
}

export default function PurchaseRequests({ farmId, items = [], requests, suggestions, isManager, onOrder, onChanged, onError, locale }: {
  farmId: string; items?: InvItem[]; requests: PurchaseRequest[]; suggestions: PurchaseSuggestions; isManager: boolean
  onOrder: (draft: OrderDraft) => void; onChanged: () => Promise<void>; onError: (e: unknown) => void; locale: Locale
}) {
  const [notes, setNotes] = useState<Record<string, string>>({})
  const [busy, setBusy] = useState(false)

  // Manual non-suggested purchase request state
  const [manualOpen, setManualOpen] = useState(false)
  const [manualNote, setManualNote] = useState('')
  const [manualKey, setManualKey] = useState(() => makeIdempotencyKey())
  const [manualLines, setManualLines] = useState<DraftLine[]>([{ itemId: items[0]?.id ?? '', quantity: '', neededBy: '', source: 'manual' }])

  // Inline draft editing state
  const [editingId, setEditingId] = useState<string | null>(null)
  const [editNote, setEditNote] = useState('')
  const [editLines, setEditLines] = useState<DraftLine[]>([])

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

  const toPayloadLines = (lines: DraftLine[]) => lines.map((l) => ({
    itemId: l.itemId,
    quantity: Number(l.quantity.replace(',', '.')),
    neededBy: l.neededBy.trim() || null,
    source: l.source || 'manual',
  }))

  const openManual = () => {
    setManualOpen(true)
    setManualNote('')
    setManualKey(makeIdempotencyKey())
    setManualLines([{ itemId: items[0]?.id ?? '', quantity: '', neededBy: '', source: 'manual' }])
  }

  const startEdit = (r: PurchaseRequest) => {
    setEditingId(r.id)
    setEditNote(r.note ?? '')
    setEditLines(r.lines.map((l) => ({
      itemId: l.itemId,
      quantity: String(l.quantity),
      neededBy: l.neededBy ?? '',
      source: l.source || 'manual',
    })))
  }

  return (
    <div className="space-y-4">
      <Suggestions data={suggestions} busy={busy} locale={locale}
        onCreate={(lines) => void run(() => api.prcCreateRequest(farmId, { note: null, lines }, makeIdempotencyKey()))} />

      {items.length > 0 && (
        <section className="space-y-2">
          {!manualOpen ? (
            <Button disabled={busy} onClick={openManual}>{t(locale, 'prc.newManual')}</Button>
          ) : (
            <Card className="space-y-2">
              <h3>{t(locale, 'prc.manualTitle')}</h3>
              <RequestLineEditor
                items={items}
                lines={manualLines}
                note={manualNote}
                busy={busy}
                submitLabel={t(locale, 'prc.createDraft')}
                onChangeLines={setManualLines}
                onChangeNote={setManualNote}
                onCancel={() => setManualOpen(false)}
                onSubmit={() => void run(async () => {
                  await api.prcCreateRequest(farmId, {
                    note: manualNote.trim() || null,
                    lines: toPayloadLines(manualLines),
                  }, manualKey)
                  setManualOpen(false)
                  setManualKey(makeIdempotencyKey())
                })}
                locale={locale}
              />
            </Card>
          )}
        </section>
      )}

      <section className="space-y-2">
        <h3>{t(locale, 'prc.requests')}</h3>
        {requests.length === 0 && <EmptyState>{t(locale, 'prc.noRequests')}</EmptyState>}
        {requests.map((r) => (
          <article key={r.id} className="card space-y-2 p-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <strong>{fmtDate(new Date(r.createdAt).toLocaleDateString('en-CA'), locale)}</strong>
              <Badge tone={r.status === 'approved' ? 'ok' : 'flag'}>{t(locale, `prc.requestStatus.${r.status}`)}</Badge>
            </div>
            {editingId === r.id ? (
              <RequestLineEditor
                items={items}
                lines={editLines}
                note={editNote}
                busy={busy}
                submitLabel={t(locale, 'prc.saveDraft')}
                onChangeLines={setEditLines}
                onChangeNote={setEditNote}
                onCancel={() => setEditingId(null)}
                onSubmit={() => void run(async () => {
                  await api.prcUpdateRequest(farmId, r.id, {
                    note: editNote.trim() || null,
                    lines: toPayloadLines(editLines),
                  })
                  setEditingId(null)
                })}
                locale={locale}
              />
            ) : (
              <>
                <ul className="text-sm">
                  {r.lines.map((l) => (
                    <li key={l.id}>
                      {l.itemName}: {fmtNum(l.quantity, locale)} {l.uomCode}
                      {l.neededBy && <span className="muted"> · {fmtDate(l.neededBy, locale)}</span>}
                      {l.orderCode && <span className="muted"> · {t(locale, 'prc.onOrder', { code: l.orderCode })}</span>}
                    </li>
                  ))}
                </ul>
                {r.note && <p className="muted text-sm">{r.note}</p>}
              </>
            )}
            {r.decisionNote && <p className="muted text-sm">{r.decisionNote}</p>}
            {r.samePerson && <p className="muted text-sm">{t(locale, 'prc.samePerson')}</p>}
            {r.status === 'submitted' && isManager && (
              <label>{t(locale, 'prc.note')}<input maxLength={500} value={notes[r.id] ?? ''} onChange={(e) => setNotes({ ...notes, [r.id]: e.target.value })} /></label>
            )}
            {editingId !== r.id && (
              <span className="flex flex-wrap gap-2">
                {r.status === 'draft' && items.length > 0 && (
                  <Button disabled={busy} onClick={() => startEdit(r)}>{t(locale, 'prc.editDraft')}</Button>
                )}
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
            )}
          </article>
        ))}
      </section>
    </div>
  )
}
