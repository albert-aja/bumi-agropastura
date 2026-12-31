import { useEffect, useState, type FormEvent } from 'react'
import { Banknote, CheckCircle2, Scale, Truck } from 'lucide-react'
import { api } from '../api/client'
import { fmtDate, fmtNum } from '../lib/locale'
import { formatRupiah, GRADING_REASONS, type GradingReason } from '../lib/delivery'
import { t, type Locale } from '../i18n'
import type { FruitDeliveries, FruitDelivery } from '../types/api'
import { Badge, Button, Card, EmptyState, KpiCard, Notice, SlideOverDrawer, TableCard } from './ui'
import { farmTodayIso } from '../lib/farmDate'

const message = (e: unknown) => (e instanceof Error ? e.message : String(e))

export function DeliveryTable({
  trips,
  locale,
  onSelect,
}: {
  trips: FruitDelivery[]
  locale: Locale
  onSelect: (trip: FruitDelivery) => void
}) {
  if (trips.length === 0) return <EmptyState>{t(locale, 'delivery.empty')}</EmptyState>
  return (
    <TableCard>
      <thead>
        <tr>
          <th>{t(locale, 'delivery.colDate')}</th>
          <th>{t(locale, 'delivery.colTruck')}</th>
          <th>{t(locale, 'delivery.colMill')}</th>
          <th>{t(locale, 'delivery.colTicket')}</th>
          <th>{t(locale, 'delivery.colNet')}</th>
          <th>{t(locale, 'delivery.colCut')}</th>
          <th>{t(locale, 'delivery.colPayable')}</th>
          <th>{t(locale, 'delivery.colPrice')}</th>
          <th>{t(locale, 'delivery.colAmount')}</th>
          <th>{t(locale, 'delivery.colStatus')}</th>
        </tr>
      </thead>
      <tbody>
        {trips.map((tr) => (
          <tr key={tr.loadRootId} className="cursor-pointer" onClick={() => onSelect(tr)}>
            <td>
              <button
                type="button"
                className="map-link-btn"
                onClick={(e) => { e.stopPropagation(); onSelect(tr) }}
              >
                {fmtDate(tr.loadedAt.slice(0, 10), locale)}
              </button>
            </td>
            <td>
              <strong>{tr.plate}</strong>
              <br />
              <span className="muted">{tr.driverName}</span>
            </td>
            <td>{tr.ticket?.millName ?? '–'}</td>
            <td>{tr.ticket?.ticketNo ?? '–'}</td>
            <td>{tr.ticket ? fmtNum(tr.ticket.netKg, locale, 1) : '–'}</td>
            <td>{tr.ticket?.deductionKg != null ? fmtNum(tr.ticket.deductionKg, locale, 1) : '–'}</td>
            <td>{tr.payableKg != null ? fmtNum(tr.payableKg, locale, 1) : '–'}</td>
            <td>{tr.price ? formatRupiah(tr.price.pricePerKg, locale) : '–'}</td>
            <td>{formatRupiah(tr.amount, locale)}</td>
            <td>
              <Badge tone={tr.status === 'priced' ? 'ok' : tr.status === 'no_deduction' ? 'warn' : 'info'}>
                {t(locale, `delivery.status.${tr.status}`)}
              </Badge>
              {tr.changedSincePriced && (
                <>
                  <br />
                  <Badge tone="warn">{t(locale, 'delivery.changedAfterPrice')}</Badge>
                </>
              )}
            </td>
          </tr>
        ))}
      </tbody>
    </TableCard>
  )
}

function TicketPhoto({ farmId, attachmentId }: { farmId: string; attachmentId: string }) {
  const [url, setUrl] = useState<string | null>(null)
  useEffect(() => {
    let active = true
    let created: string | null = null
    api.attachmentContent(farmId, attachmentId)
      .then((blob) => {
        if (!active) return
        created = URL.createObjectURL(blob)
        setUrl(created)
      })
      .catch(() => {})
    return () => {
      active = false
      if (created) URL.revokeObjectURL(created)
    }
  }, [farmId, attachmentId])
  if (!url) return null
  return <img src={url} alt="" className="max-h-72 w-full rounded object-contain border" />
}

export default function DeliveryPanel({
  farmId,
  from,
  to,
  locale,
  timeZone,
}: {
  farmId: string
  from: string
  to: string
  locale: Locale
  timeZone?: string
}) {
  const [data, setData] = useState<FruitDeliveries | null>(null)
  const [loading, setLoading] = useState(true)
  const [err, setErr] = useState('')
  const [reload, setReload] = useState(0)
  const [selected, setSelected] = useState<FruitDelivery | null>(null)
  const [priceInput, setPriceInput] = useState('')
  const [pricedOn, setPricedOn] = useState(() => farmTodayIso(timeZone))
  const [note, setNote] = useState('')
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    let active = true
    setLoading(true)
    setErr('')
    api.fruitDeliveries(farmId, from, to)
      .then((d) => {
        if (!active) return
        setData(d)
        setSelected((cur) => (cur ? d.trips.find((x) => x.loadRootId === cur.loadRootId) ?? null : null))
      })
      .catch((e) => { if (active) setErr(message(e)) })
      .finally(() => { if (active) setLoading(false) })
    return () => { active = false }
  }, [farmId, from, to, reload])

  const openTrip = (tr: FruitDelivery) => {
    setSelected(tr)
    setPriceInput(tr.price ? String(tr.price.pricePerKg) : '')
    setPricedOn(tr.price ? tr.price.pricedOn : farmTodayIso(timeZone))
    setNote(tr.price?.note ?? '')
  }

  const savePrice = async (e: FormEvent) => {
    e.preventDefault()
    if (!selected?.ticket) return
    const val = Number(priceInput)
    if (!Number.isFinite(val) || val <= 0) return
    setSaving(true)
    setErr('')
    try {
      await api.addTicketPrice(farmId, {
        id: crypto.randomUUID(),
        ticketId: selected.ticket.id,
        pricePerKg: val,
        pricedOn,
        note: note.trim() || null,
        correctsId: selected.price?.id ?? null,
        voided: false,
      })
      setReload((n) => n + 1)
    } catch (e2) {
      setErr(message(e2))
    } finally {
      setSaving(false)
    }
  }

  if (loading && !data) return <p role="status">{t(locale, 'ui.loading')}</p>

  const totals = data?.totals
  const reasonMap = new Map<GradingReason, number>(
    (totals?.grading ?? []).map((g) => [g.reason, g.kg]),
  )

  return (
    <div>
      {err && <Notice tone="error">{err}</Notice>}
      {totals && (
        <>
          <div className="kpi-grid mb-4">
            <KpiCard
              icon={CheckCircle2}
              label={t(locale, 'delivery.kpiPriced')}
              value={t(locale, 'delivery.pricedOf', { priced: totals.pricedTrips, total: totals.trips })}
            />
            <KpiCard
              icon={Truck}
              label={t(locale, 'delivery.kpiNet')}
              value={totals.netKg != null ? `${fmtNum(totals.netKg, locale, 1)} kg` : '–'}
            />
            <KpiCard
              icon={Scale}
              label={t(locale, 'delivery.kpiCutPct')}
              value={totals.deductionPct != null ? `${fmtNum(totals.deductionPct, locale, 2)}%` : '–'}
            />
            <KpiCard
              icon={Banknote}
              tone="ok"
              label={t(locale, 'delivery.kpiAmount')}
              value={formatRupiah(totals.amount, locale)}
            />
            <KpiCard
              icon={Banknote}
              label={t(locale, 'delivery.kpiAvgPrice')}
              value={formatRupiah(totals.avgPricePerKg, locale)}
            />
          </div>

          {totals.grading.length > 0 && (
            <Card className="mb-4">
              <h3>{t(locale, 'delivery.gradingTotalsTitle')}</h3>
              <div className="flex flex-wrap gap-3">
                {GRADING_REASONS.filter((r) => reasonMap.has(r)).map((r) => (
                  <div key={r} className="metric">
                    {t(locale, `delivery.grading.${r}`)}
                    <strong>{fmtNum(reasonMap.get(r) ?? null, locale, 1)} kg</strong>
                  </div>
                ))}
              </div>
            </Card>
          )}
        </>
      )}

      <DeliveryTable trips={data?.trips ?? []} locale={locale} onSelect={openTrip} />

      {selected && (
        <SlideOverDrawer
          title={`${selected.plate} · ${selected.ticket?.ticketNo ?? t(locale, 'delivery.status.no_ticket')}`}
          closeLabel={t(locale, 'ui.cancel')}
          onClose={() => setSelected(null)}
        >
          <div className="grid gap-4">
            {selected.ticket?.photos.map((p) => (
              <TicketPhoto key={p.id} farmId={farmId} attachmentId={p.id} />
            ))}
            {selected.ticket && (
              <Card>
                <div className="grid grid-cols-2 gap-2 text-sm">
                  <span className="muted">{t(locale, 'delivery.colMill')}</span>
                  <strong>{selected.ticket.millName}</strong>
                  <span className="muted">{t(locale, 'delivery.colNet')}</span>
                  <strong>{fmtNum(selected.ticket.netKg, locale, 1)} kg</strong>
                  <span className="muted">{t(locale, 'delivery.colCut')}</span>
                  <strong>
                    {selected.ticket.deductionKg != null
                      ? `${fmtNum(selected.ticket.deductionKg, locale, 1)} kg`
                      : t(locale, 'delivery.status.no_deduction')}
                  </strong>
                  <span className="muted">{t(locale, 'delivery.colPayable')}</span>
                  <strong>{selected.payableKg != null ? `${fmtNum(selected.payableKg, locale, 1)} kg` : '–'}</strong>
                  <span className="muted">{t(locale, 'delivery.colAmount')}</span>
                  <strong>{formatRupiah(selected.amount, locale)}</strong>
                </div>
                {selected.ticket.grading.length > 0 && (
                  <div className="mt-3">
                    <div className="muted mb-1">{t(locale, 'delivery.gradingTotalsTitle')}</div>
                    {selected.ticket.grading.map((g) => (
                      <div key={g.reason} className="flex justify-between text-sm">
                        <span>{t(locale, `delivery.grading.${g.reason}`)}</span>
                        <span>
                          {fmtNum(g.kg, locale, 1)} kg
                          {g.percent != null ? ` (${fmtNum(g.percent, locale, 2)}%)` : ''}
                        </span>
                      </div>
                    ))}
                  </div>
                )}
              </Card>
            )}
            {selected.changedSincePriced && (
              <Notice tone="warn">{t(locale, 'delivery.changedAfterPrice')}</Notice>
            )}
            {selected.ticket && (
              <Card>
                <h3>{t(locale, selected.price ? 'delivery.correctPrice' : 'delivery.addPrice')}</h3>
                <form className="grid gap-3" onSubmit={savePrice}>
                  <label>
                    {t(locale, 'delivery.pricePerKg')}
                    <input
                      type="number"
                      min="0.0001"
                      step="0.0001"
                      required
                      value={priceInput}
                      onChange={(e) => setPriceInput(e.target.value)}
                    />
                  </label>
                  <label>
                    {t(locale, 'delivery.pricedOn')}
                    <input type="date" required value={pricedOn} onChange={(e) => setPricedOn(e.target.value)} />
                  </label>
                  <label>
                    {t(locale, 'ui.note')}
                    <input type="text" maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} />
                  </label>
                  <Button variant="primary" type="submit" disabled={saving}>
                    {t(locale, selected.price ? 'delivery.correctPrice' : 'delivery.addPrice')}
                  </Button>
                </form>
              </Card>
            )}
          </div>
        </SlideOverDrawer>
      )}
    </div>
  )
}
