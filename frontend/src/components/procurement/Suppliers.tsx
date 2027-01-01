import { useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtNum } from '../../lib/locale'
import type { Scorecard, Supplier } from '../../types/api'
import { Button, EmptyState } from '../ui'

export function ScorecardView({ card, locale }: { card: Scorecard; locale: Locale }) {
  if (!card.enoughData) return <p className="muted text-sm">{t(locale, 'prc.score.notEnough', { count: card.finishedOrders })}</p>
  const sample = t(locale, 'prc.score.sample', { count: card.finishedOrders })
  const pct = (n: number | null) => n == null ? '—' : `${fmtNum(n, locale)}%`
  return (
    <dl className="grid grid-cols-2 gap-2 text-sm lg:grid-cols-4">
      {[
        ['lead', card.medianLeadDays == null ? '—' : t(locale, 'prc.score.days', { count: card.medianLeadDays }), sample],
        ['onTime', pct(card.onTimePct), t(locale, 'prc.score.sample', { count: card.onTimeSample })],
        ['filled', pct(card.fillPct), sample],
        ['rejected', pct(card.rejectedLinePct), sample],
      ].map(([key, value, note]) => (
        <div key={key}><dt className="muted text-xs">{t(locale, `prc.score.${key}`)}</dt><dd>{value} <span className="muted text-xs">{note}</span></dd></div>
      ))}
    </dl>
  )
}

const EMPTY = { code: '', name: '', contactName: '', phone: '', email: '', address: '' }

export default function Suppliers({ farmId, suppliers, scorecards, isManager, onChanged, onError, locale }: {
  farmId: string; suppliers: Supplier[]; scorecards: Scorecard[]; isManager: boolean
  onChanged: () => Promise<void>; onError: (e: unknown) => void; locale: Locale
}) {
  const [form, setForm] = useState(EMPTY)
  const [busy, setBusy] = useState(false)

  const save = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true)
    try {
      const body = Object.fromEntries(Object.entries(form).map(([k, v]) => [k, v.trim() || null]))
      await api.prcCreateSupplier(farmId, { ...body, partyKind: 'supplier' })
      setForm(EMPTY)
      await onChanged()
    } catch (error) { onError(error) } finally { setBusy(false) }
  }

  return (
    <div className="space-y-3">
      {isManager && (
        <form className="card grid gap-2 p-3 sm:grid-cols-2" onSubmit={(e) => void save(e)}>
          {(Object.keys(EMPTY) as (keyof typeof EMPTY)[]).map((key) => (
            <label key={key}>{t(locale, `prc.supplier.${key}`)}
              <input value={form[key]} required={key === 'code' || key === 'name'} maxLength={key === 'code' || key === 'phone' ? 40 : 120}
                onChange={(e) => setForm({ ...form, [key]: e.target.value })} />
            </label>
          ))}
          <div className="sm:col-span-2">
            <Button variant="primary" type="submit" disabled={busy || !form.code.trim() || !form.name.trim()}>{t(locale, 'prc.supplier.add')}</Button>
          </div>
        </form>
      )}
      {suppliers.length === 0 && <EmptyState>{t(locale, 'prc.supplier.none')}</EmptyState>}
      {suppliers.map((s) => {
        const card = scorecards.find((c) => c.supplierId === s.id)
        return (
          <article key={s.id} className="card space-y-2 p-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <strong>{s.code} · {s.name}</strong>
              <span className="muted text-sm">{[s.contactName, s.phone, s.email].filter(Boolean).join(' · ')}</span>
            </div>
            {card && <ScorecardView card={card} locale={locale} />}
            {card && card.overdueOpenOrders > 0 && <p className="inv-warn text-sm">{t(locale, 'prc.score.overdue', { count: card.overdueOpenOrders })}</p>}
          </article>
        )
      })}
    </div>
  )
}
