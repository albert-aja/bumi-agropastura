import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { fmtDate, fmtNum } from '../lib/locale'
import { uploadAttachment } from '../lib/uploadAttachment'
import { makeIdempotencyKey } from '../lib/wizard'
import type { ColdChainLot, ColdLotMovement, LossStatus } from '../types/api'
import { AddPhotoButton, LossStatusBadge } from './LossPhoto'
import { Button, Card, Notice, SectionHeader, TableCard } from './ui'

/** Cold-room lots with their movements and the "Record spoilage" form; hidden from people who see no cold lots. */
export default function ColdSpoilageCard({ farmId, locale }: { farmId: string; locale: Locale }) {
  const [lots, setLots] = useState<ColdChainLot[]>([])
  const [lotId, setLotId] = useState('')
  const [movements, setMovements] = useState<ColdLotMovement[]>([])
  const [statuses, setStatuses] = useState<Record<string, LossStatus>>({})
  const [kg, setKg] = useState('')
  const [reason, setReason] = useState('')
  const [photo, setPhoto] = useState<File | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [saved, setSaved] = useState(false)

  useEffect(() => {
    let current = true
    api.coldLots(farmId).then((rows) => { if (current) setLots(rows) }, () => undefined)
    return () => { current = false }
  }, [farmId])

  const load = useCallback(async (id: string) => {
    const [rows, reviews] = await Promise.all([
      api.coldLotMovements(farmId, id),
      api.lossReviews(farmId).catch(() => []),
    ])
    setMovements(rows)
    setStatuses(Object.fromEntries(reviews.map((r) => [r.recordId, r.status])))
  }, [farmId])

  const fail = (e: unknown) => setError(e instanceof Error ? e.message : String(e))

  const choose = (id: string) => {
    setLotId(id)
    setMovements([])
    setSaved(false)
    setError('')
    if (id) load(id).catch(fail)
  }

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const form = event.currentTarget
    setBusy(true)
    setError('')
    setSaved(false)
    const id = crypto.randomUUID()
    try {
      await api.addColdLotMovement(farmId, lotId, {
        id,
        coldRoomId: movements.find((m) => m.coldRoomId)?.coldRoomId ?? null,
        movementType: 'SPOILAGE_OUT',
        movedAt: new Date().toISOString(),
        quantityKg: -Number(kg),
        reason: reason.trim(),
      }, makeIdempotencyKey())
      setKg('')
      setReason('')
      setSaved(true)
      form.reset()
      // the spoilage is saved even when its photo fails; "Add photo" on the row tries again
      if (photo) await uploadAttachment(farmId, 'cold_movement', id, photo)
      setPhoto(null)
    } catch (e) {
      fail(e)
    } finally {
      await load(lotId).catch(fail)
      api.coldLots(farmId).then(setLots, () => undefined)
      setBusy(false)
    }
  }

  if (lots.length === 0) return null
  const lot = lots.find((l) => l.id === lotId)

  return (
    <section className="page">
      <Card>
        <SectionHeader title={t(locale, 'loss.cold.heading')} />
        <label className="max-w-md">{t(locale, 'loss.cold.lot')}
          <select value={lotId} onChange={(e) => choose(e.target.value)}>
            <option value="">{t(locale, 'loss.cold.choose')}</option>
            {lots.map((l) => (
              <option key={l.id} value={l.id}>{l.lotCode} · {l.productName} · {fmtNum(l.currentBalanceKg, locale)} kg</option>
            ))}
          </select>
        </label>
        {error && <Notice tone="error">{error}</Notice>}
        {saved && <p role="status" className="text-sm">{t(locale, 'form.saved')}</p>}
        {lot && <>
          <h4>{t(locale, 'loss.cold.record')}</h4>
          <form className="form-grid" onSubmit={(e) => void submit(e)}>
            <label>{t(locale, 'loss.cold.kg')}
              <input type="number" required min="0.001" step="0.001" max={lot.currentBalanceKg} value={kg}
                onChange={(e) => setKg(e.target.value)} />
            </label>
            <label>{t(locale, 'loss.cold.reason')}
              <input required maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} />
            </label>
            <label>{t(locale, 'loss.cold.photo')}
              <input type="file" accept="image/jpeg,image/png" onChange={(e) => setPhoto(e.target.files?.[0] ?? null)} />
            </label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>
          <TableCard>
            <thead><tr><th>{t(locale, 'ui.date')}</th><th>{t(locale, 'loss.cold.type')}</th><th>kg</th><th>{t(locale, 'loss.cold.reason')}</th><th /></tr></thead>
            <tbody>
              {movements.map((m) => (
                <tr key={m.id}>
                  <td>{fmtDate(m.movedAt, locale)}</td>
                  <td>{t(locale, `loss.movement.${m.movementType}`)}</td>
                  <td>{fmtNum(m.quantityKg, locale)}</td>
                  <td>{m.reason ?? '—'}</td>
                  <td>
                    {m.movementType === 'SPOILAGE_OUT' && (
                      <span className="inline-flex flex-wrap items-center gap-2">
                        <LossStatusBadge status={statuses[m.id]} locale={locale} />
                        <AddPhotoButton farmId={farmId} subjectType="cold_movement" recordId={m.id} locale={locale} />
                      </span>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </TableCard>
        </>}
      </Card>
    </section>
  )
}
