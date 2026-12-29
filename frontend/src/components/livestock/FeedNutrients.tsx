import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { farmLocalDate } from '../../lib/dates'
import { fmtDate, fmtNum } from '../../lib/locale'
import { makeIdempotencyKey } from '../../lib/wizard'
import type { Farm, FeedNutrientSource, FeedNutrientSpec, InvItem } from '../../types/api'
import { Button, Card, EmptyState, Notice, SectionHeader, TableCard } from '../ui'

const msgOf = (e: unknown) => (e instanceof Error ? e.message : String(e))
const FIGURES = [
  ['dryMatterPct', 'dm', 0.1, 100],
  ['moisturePct', 'moisture', 0, 99.9],
  ['crudeProteinPct', 'cp', 0, 100],
  ['meMjKg', 'me', 0, 9999],
  ['tdnPct', 'tdn', 0, 100],
] as const
const SOURCES: FeedNutrientSource[] = ['manual', 'lab_assay', 'supplier_coa', 'reference']

/** Empty input means "not measured", which is stored as null and never as 0. */
export const figureOf = (text: string | undefined): number | null =>
  text == null || text.trim() === '' ? null : Number(text)

/** Pure view exported for SSR tests. */
export function FeedNutrientsView({ locale, specs }: { locale: Locale; specs: FeedNutrientSpec[] }) {
  if (specs.length === 0) return <EmptyState>{t(locale, 'feedNutrient.empty')}</EmptyState>
  return (
    <TableCard>
      <thead>
        <tr>
          {['item', 'effectiveFrom', ...FIGURES.map((f) => f[1]), 'source'].map((k) => (
            <th key={k}>{t(locale, `feedNutrient.${k}`)}</th>
          ))}
        </tr>
      </thead>
      <tbody>
        {specs.map((s) => (
          <tr key={s.id}>
            <td><strong>{s.itemCode}</strong> · {s.itemName}</td>
            <td>{fmtDate(s.effectiveFrom, locale)}</td>
            {FIGURES.map(([field]) => <td key={field}>{s[field] == null ? '—' : fmtNum(s[field], locale, 2)}</td>)}
            <td>{t(locale, `feedNutrient.source.${s.source}`)}</td>
          </tr>
        ))}
      </tbody>
    </TableCard>
  )
}

export default function FeedNutrients({ farm, locale, revision }: { farm: Farm; locale: Locale; revision: number }) {
  const [specs, setSpecs] = useState<FeedNutrientSpec[]>([])
  const [items, setItems] = useState<InvItem[]>([])
  const [form, setForm] = useState<Record<string, string>>({})
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const set = (key: string, next: string) => setForm((old) => ({ ...old, [key]: next }))

  const load = useCallback(async () => {
    try {
      const [latest, all] = await Promise.all([api.feedNutrients(farm.id), api.invItems(farm.id)])
      setSpecs(latest)
      setItems(all.filter((i) => i.category === 'feed'))
      setError('')
    } catch (e) {
      setError(msgOf(e))
    }
  }, [farm.id])

  useEffect(() => { void load() }, [load, revision])

  async function add(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError('')
    try {
      await api.addFeedNutrient(farm.id, {
        itemId: form.itemId,
        effectiveFrom: form.effectiveFrom || farmLocalDate(farm.timezone),
        dryMatterPct: figureOf(form.dryMatterPct),
        moisturePct: figureOf(form.moisturePct),
        crudeProteinPct: figureOf(form.crudeProteinPct),
        meMjKg: figureOf(form.meMjKg),
        tdnPct: figureOf(form.tdnPct),
        source: (form.source || 'manual') as FeedNutrientSource,
        notes: form.notes || null,
      }, makeIdempotencyKey())
      setForm({})
      await load()
    } catch (e) {
      setError(msgOf(e))
    } finally {
      setBusy(false)
    }
  }

  return (
    <Card className="mt-4">
      <SectionHeader title={t(locale, 'feedNutrient.title')} />
      <p className="muted">{t(locale, 'feedNutrient.hint')}</p>
      {error && <Notice tone="error">{error}</Notice>}
      <FeedNutrientsView locale={locale} specs={specs} />
      <form className="form-grid" onSubmit={(e) => void add(e)}>
        <label>{t(locale, 'feedNutrient.item')}
          <select required value={form.itemId ?? ''} onChange={(e) => set('itemId', e.target.value)}>
            <option value="">—</option>
            {items.map((i) => <option key={i.id} value={i.id}>{i.code} · {i.name}</option>)}
          </select>
        </label>
        <label>{t(locale, 'feedNutrient.effectiveFrom')}
          <input type="date" value={form.effectiveFrom ?? farmLocalDate(farm.timezone)} onChange={(e) => set('effectiveFrom', e.target.value)} />
        </label>
        {FIGURES.map(([field, label, min, max]) => (
          <label key={field}>{t(locale, `feedNutrient.${label}`)}
            <input type="number" step="0.01" min={min} max={max} value={form[field] ?? ''} onChange={(e) => set(field, e.target.value)} />
          </label>
        ))}
        <label>{t(locale, 'feedNutrient.source')}
          <select value={form.source ?? 'manual'} onChange={(e) => set('source', e.target.value)}>
            {SOURCES.map((s) => <option key={s} value={s}>{t(locale, `feedNutrient.source.${s}`)}</option>)}
          </select>
        </label>
        <label>{t(locale, 'feedNutrient.notes')}
          <input maxLength={1000} value={form.notes ?? ''} onChange={(e) => set('notes', e.target.value)} />
        </label>
        <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'feedNutrient.add')}</Button>
      </form>
    </Card>
  )
}
