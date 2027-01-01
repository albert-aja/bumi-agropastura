import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { makeIdempotencyKey } from '../lib/wizard'
import type { ShiftHandover } from '../types/api'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader } from './ui'

const SHIFTS = ['morning', 'afternoon', 'night', 'daily'] as const
const DOMAINS = ['all', 'crop', 'livestock', 'aquaculture', 'water', 'equipment', 'inventory'] as const

const formatTs = (iso: string, locale: Locale) => {
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? '—' : d.toLocaleString(locale)
}

export function ShiftHandoverView({
  rows,
  locale,
  busy = false,
  error = '',
  onSubmit,
}: {
  rows: ShiftHandover[]
  locale: Locale
  busy?: boolean
  error?: string
  onSubmit: (body: { shiftLabel: string; domain: string; note: string }) => void
}) {
  const [shiftLabel, setShiftLabel] = useState<string>('morning')
  const [domain, setDomain] = useState<string>('all')
  const [note, setNote] = useState('')

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault()
    if (!note.trim()) return
    onSubmit({ shiftLabel, domain, note: note.trim() })
    setNote('')
  }

  return (
    <Card>
      <div className="space-y-4">
        <SectionHeader title={t(locale, 'handover.heading')} description={t(locale, 'handover.subtitle')} />
        {error && <Notice tone="error">{error}</Notice>}
        <form className="space-y-3" onSubmit={handleSubmit}>
          <div className="form-grid">
            <label>
              {t(locale, 'handover.shift')}
              <select value={shiftLabel} onChange={(e) => setShiftLabel(e.target.value)}>
                {SHIFTS.map((s) => (
                  <option key={s} value={s}>{t(locale, `handover.shiftName.${s}`)}</option>
                ))}
              </select>
            </label>
            <label>
              {t(locale, 'handover.domain')}
              <select value={domain} onChange={(e) => setDomain(e.target.value)}>
                {DOMAINS.map((d) => (
                  <option key={d} value={d}>{t(locale, `handover.domainName.${d}`)}</option>
                ))}
              </select>
            </label>
          </div>
          <label className="block">
            <span className="text-sm font-medium">{t(locale, 'handover.note')}</span>
            <textarea
              className="mt-1 w-full rounded border p-2 text-sm"
              rows={2}
              required
              value={note}
              onChange={(e) => setNote(e.target.value)}
            />
          </label>
          <Button type="submit" variant="primary" disabled={busy || !note.trim()}>
            {t(locale, 'handover.submit')}
          </Button>
        </form>

        {rows.length === 0 ? (
          <EmptyState>{t(locale, 'handover.empty')}</EmptyState>
        ) : (
          <ul className="space-y-3">
            {rows.map((h) => (
              <li key={h.id} className="rounded border p-3">
                <div className="flex flex-wrap items-center gap-2 text-xs">
                  <Badge tone="flag">{t(locale, `handover.shiftName.${h.shiftLabel}`)}</Badge>
                  <Badge tone="ok">{t(locale, `handover.domainName.${h.domain}`)}</Badge>
                  <span className="font-medium">{h.recordedByName ?? t(locale, 'team.unnamed')}</span>
                  <span className="muted">{formatTs(h.createdAt, locale)}</span>
                </div>
                <p className="mt-2 text-sm">{h.note}</p>
                <div className="muted mt-2 flex flex-wrap gap-3 text-xs">
                  <span>{t(locale, 'handover.snapCritical', { count: h.openCriticalAlerts ?? '—' })}</span>
                  <span>{t(locale, 'handover.snapFeedings', { count: h.unsettledFeedings ?? '—' })}</span>
                  <span>{t(locale, 'handover.snapPlans', { count: h.pendingIrrigationPlans ?? '—' })}</span>
                </div>
              </li>
            ))}
          </ul>
        )}
      </div>
    </Card>
  )
}

export default function ShiftHandoverPanel({ farmId, locale, onLogged }: { farmId: string; locale: Locale; onLogged?: () => void }) {
  const [rows, setRows] = useState<ShiftHandover[]>([])
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  const load = useCallback(async () => {
    try {
      setRows(await api.listShiftHandovers(farmId, 10))
    } catch (e) {
      setError((e instanceof Error ? e.message : String(e)) || t(locale, 'ui.offline'))
    }
  }, [farmId, locale])

  useEffect(() => {
    void load()
  }, [load])

  return (
    <ShiftHandoverView
      rows={rows}
      locale={locale}
      busy={busy}
      error={error}
      onSubmit={(body) => {
        setBusy(true)
        setError('')
        api.createShiftHandover(farmId, body, makeIdempotencyKey())
          .then(() => { onLogged?.(); return load() })
          .catch((e) => setError((e instanceof Error ? e.message : String(e)) || t(locale, 'ui.offline')))
          .finally(() => setBusy(false))
      }}
    />
  )
}
