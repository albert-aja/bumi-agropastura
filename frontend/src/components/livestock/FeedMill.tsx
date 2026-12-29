import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { farmLocalDate } from '../../lib/dates'
import { fmtDate, fmtNum } from '../../lib/locale'
import { makeIdempotencyKey } from '../../lib/wizard'
import type { Farm, FeedMillRun, FeedNutrientSpec, InvBin, InvItem, InvLot } from '../../types/api'
import { Button, Card, EmptyState, Notice, SectionHeader, TableCard } from '../ui'
import { KG_PER_UOM, mixPreview, type MixPreview } from './feedMix'

const msgOf = (e: unknown) => (e instanceof Error ? e.message : String(e))
type Line = { itemId: string; lotId: string; kg: string }
const blank = (): Line => ({ itemId: '', lotId: '', kg: '' })
const figure = (v: number | null, locale: Locale) => (v == null ? '—' : fmtNum(v, locale, 2))

/** Pure views exported for SSR tests. */
export function MixPreviewLine({ locale, preview }: { locale: Locale; preview: MixPreview }) {
  return (
    <p className="muted">
      {t(locale, 'feedMill.preview', {
        kg: figure(preview.totalKg, locale),
        dm: figure(preview.dryMatterPct, locale),
        cp: figure(preview.crudeProteinPct, locale),
        me: figure(preview.meMjKg, locale),
        cost: figure(preview.costPerKg, locale),
      })}
    </p>
  )
}

export function FeedMillRunsView({ locale, runs }: { locale: Locale; runs: FeedMillRun[] }) {
  if (runs.length === 0) return <EmptyState>{t(locale, 'feedMill.empty')}</EmptyState>
  return (
    <TableCard>
      <thead>
        <tr>
          {['run', 'mixedOn', 'outputItem', 'total', 'blend', 'cost', 'expiresOn', 'from'].map((k) => (
            <th key={k}>{t(locale, `feedMill.${k}`)}</th>
          ))}
        </tr>
      </thead>
      <tbody>
        {runs.map((r) => (
          <tr key={r.id}>
            <td>{r.runCode}</td>
            <td>{fmtDate(r.mixedOn, locale)}</td>
            <td>{r.outputItemCode}</td>
            <td>{fmtNum(r.totalKg, locale, 2)}</td>
            <td>{figure(r.dryMatterPct, locale)} / {figure(r.crudeProteinPct, locale)} / {figure(r.meMjKg, locale)}</td>
            <td>{figure(r.unitCostIdrPerKg, locale)}</td>
            <td>{fmtDate(r.expiresOn, locale)}</td>
            <td>{r.inputs.map((i) => `${i.itemCode} ${i.lotCode}: ${fmtNum(i.quantityKg, locale, 2)} kg`).join('; ')}</td>
          </tr>
        ))}
      </tbody>
    </TableCard>
  )
}

export default function FeedMill({ farm, locale, revision, onChanged }: {
  farm: Farm; locale: Locale; revision: number; onChanged: () => void
}) {
  const [runs, setRuns] = useState<FeedMillRun[]>([])
  const [items, setItems] = useState<InvItem[]>([])
  const [bins, setBins] = useState<InvBin[]>([])
  const [specs, setSpecs] = useState<FeedNutrientSpec[]>([])
  const [lots, setLots] = useState<Record<string, InvLot[]>>({})
  const [lines, setLines] = useState<Line[]>([blank(), blank()])
  const [form, setForm] = useState<Record<string, string>>({})
  const [recordSpec, setRecordSpec] = useState(true)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const today = farmLocalDate(farm.timezone)
  const set = (key: string, next: string) => setForm((old) => ({ ...old, [key]: next }))
  const setLine = (index: number, patch: Partial<Line>) =>
    setLines((old) => old.map((line, i) => (i === index ? { ...line, ...patch } : line)))

  const load = useCallback(async () => {
    try {
      const [history, all, stores, latest] = await Promise.all([
        api.feedMillRuns(farm.id), api.invItems(farm.id), api.invBins(farm.id), api.feedNutrients(farm.id),
      ])
      setRuns(history)
      setItems(all.filter((i) => i.category === 'feed'))
      setBins(stores)
      setSpecs(latest)
      setLots({})
      setError('')
    } catch (e) {
      setError(msgOf(e))
    }
  }, [farm.id])

  useEffect(() => { void load() }, [load, revision])

  // lots of each picked ingredient item, fetched once
  useEffect(() => {
    for (const { itemId } of lines) {
      if (!itemId || lots[itemId]) continue
      api.invLots(farm.id, itemId)
        .then((found) => setLots((old) => ({ ...old, [itemId]: found })))
        .catch((e: unknown) => setError(msgOf(e)))
    }
  }, [farm.id, lines, lots])

  const usable = (itemId: string) => (lots[itemId] ?? []).filter((l) => !l.blocked && !l.expired && l.onHand > 0)
  const filled = lines.filter((l) => l.lotId && Number(l.kg) > 0)
  const preview = mixPreview(filled.map((line) => {
    const item = items.find((i) => i.id === line.itemId)
    const price = usable(line.itemId).find((l) => l.lotId === line.lotId)?.unitCostIdr ?? null
    const factor = item ? KG_PER_UOM[item.uomCode] : undefined
    return {
      kg: Number(line.kg),
      spec: specs.find((s) => s.itemId === line.itemId && s.effectiveFrom <= (form.mixedOn || today)),
      costPerKg: price == null || !factor ? null : price / factor,
    }
  }))

  async function mix(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError('')
    try {
      await api.mixFeed(farm.id, {
        mixedOn: form.mixedOn || today,
        outputItemId: form.outputItemId,
        outputBinId: form.outputBinId,
        expiresOn: form.expiresOn,
        inputs: filled.map((l) => ({ lotId: l.lotId, quantityKg: Number(l.kg) })),
        recordSpec,
        notes: null,
      }, makeIdempotencyKey())
      setLines([blank(), blank()])
      setForm({})
      onChanged()
    } catch (e) {
      setError(msgOf(e))
    } finally {
      setBusy(false)
    }
  }

  return (
    <Card className="mt-4">
      <SectionHeader title={t(locale, 'feedMill.title')} />
      {error && <Notice tone="error">{error}</Notice>}
      <form className="stack-tight" onSubmit={(e) => void mix(e)}>
        {lines.map((line, index) => (
          <div className="form-grid" key={index}>
            <label>{t(locale, 'feedMill.ingredient', { n: index + 1 })}
              <select required value={line.itemId} onChange={(e) => setLine(index, { itemId: e.target.value, lotId: '' })}>
                <option value="">—</option>
                {items.map((i) => <option key={i.id} value={i.id}>{i.code} · {i.name}</option>)}
              </select>
            </label>
            <label>{t(locale, 'feedMill.lot')}
              <select required value={line.lotId} onChange={(e) => setLine(index, { lotId: e.target.value })}>
                <option value="">—</option>
                {usable(line.itemId).map((l) => (
                  <option key={l.lotId} value={l.lotId}>
                    {l.lotCode} · {fmtNum(l.onHand, locale, 2)} {items.find((i) => i.id === line.itemId)?.uomCode}
                  </option>
                ))}
              </select>
            </label>
            <label>{t(locale, 'feedMill.kg')}
              <input type="number" required min="0.001" step="0.001" value={line.kg} onChange={(e) => setLine(index, { kg: e.target.value })} />
            </label>
            {lines.length > 2 && (
              <Button type="button" variant="secondary" onClick={() => setLines((old) => old.filter((_, i) => i !== index))}>
                {t(locale, 'feedMill.removeLine')}
              </Button>
            )}
          </div>
        ))}
        <Button type="button" variant="secondary" onClick={() => setLines((old) => [...old, blank()])}>
          {t(locale, 'feedMill.addLine')}
        </Button>
        <div className="form-grid">
          <label>{t(locale, 'feedMill.outputItem')}
            <select required value={form.outputItemId ?? ''} onChange={(e) => set('outputItemId', e.target.value)}>
              <option value="">—</option>
              {items.map((i) => <option key={i.id} value={i.id}>{i.code} · {i.name}</option>)}
            </select>
          </label>
          <label>{t(locale, 'feedMill.outputBin')}
            <select required value={form.outputBinId ?? ''} onChange={(e) => set('outputBinId', e.target.value)}>
              <option value="">—</option>
              {bins.map((b) => <option key={b.id} value={b.id}>{b.code}</option>)}
            </select>
          </label>
          <label>{t(locale, 'feedMill.mixedOn')}
            <input type="date" max={today} value={form.mixedOn ?? today} onChange={(e) => set('mixedOn', e.target.value)} />
          </label>
          <label>{t(locale, 'feedMill.expiresOn')}
            <input type="date" required min={form.mixedOn || today} value={form.expiresOn ?? ''} onChange={(e) => set('expiresOn', e.target.value)} />
          </label>
        </div>
        <label>
          <input type="checkbox" checked={recordSpec} onChange={(e) => setRecordSpec(e.target.checked)} /> {t(locale, 'feedMill.recordSpec')}
        </label>
        <MixPreviewLine locale={locale} preview={preview} />
        <Button type="submit" variant="primary" disabled={busy || filled.length < 2}>{t(locale, 'feedMill.submit')}</Button>
      </form>
      <SectionHeader title={t(locale, 'feedMill.history')} />
      <FeedMillRunsView locale={locale} runs={runs} />
    </Card>
  )
}
