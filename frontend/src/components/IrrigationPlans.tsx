import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import type { IrrigationLine, IrrigationPlan } from '../types/api'
import { Button, Modal, Notice, TableCard } from './ui'

export default function IrrigationPlans({ farmId, locale, revision, zoneId, zones, lines, onCancelled }: {
  farmId: string
  locale: Locale
  revision: number
  zoneId: string
  zones: [string, string][]
  lines: IrrigationLine[]
  onCancelled: () => void
}) {
  const [plans, setPlans] = useState<IrrigationPlan[] | null>(null)
  const [error, setError] = useState('')
  const [reload, setReload] = useState(0)
  const [target, setTarget] = useState<IrrigationPlan | null>(null)
  const [reason, setReason] = useState('')
  const [cancelError, setCancelError] = useState('')
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    let current = true
    setError('')
    api.irrigationPlans(farmId, true).then((list) => { if (current) setPlans(list) })
      .catch((e: unknown) => { if (current) setError(e instanceof Error ? e.message : String(e)) })
    return () => { current = false }
  }, [farmId, revision, reload])

  const cancel = async () => {
    if (!target || !reason.trim() || busy) return
    setBusy(true); setCancelError('')
    try {
      await api.cancelIrrigationPlan(farmId, target.id, { reason: reason.trim() })
      setPlans((list) => list?.filter((p) => p.id !== target.id) ?? null)
      setTarget(null)
      setReload((n) => n + 1)
      onCancelled()
    } catch (e) {
      setCancelError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }

  const rows = plans?.filter((p) => !zoneId || p.zoneId === zoneId)
  return <>
    <h3>{t(locale, 'setup.plans.heading')}</h3>
    {error ? <Notice tone="error">{error}</Notice>
      : !rows ? <p role="status">{t(locale, 'ui.loading')}</p>
      : rows.length === 0 ? <p>{t(locale, 'setup.plans.empty')}</p> : (
        <TableCard>
          <thead><tr>
            {['zoneId', 'irrigationLineId', 'planDate', 'startTime', 'plannedDepthMm'].map((field) =>
              <th key={field}>{t(locale, `setup.field.${field}`)}</th>)}
            <th>{t(locale, 'setup.plans.cancel')}</th>
          </tr></thead>
          <tbody>{rows.map((plan) => {
            const line = lines.find((l) => l.lineId === plan.irrigationLineId)
            return <tr key={plan.id}>
              <td>{zones.find(([id]) => id === plan.zoneId)?.[1] ?? plan.zoneId}</td>
              <td>{line ? `${line.code} · ${line.name}` : plan.irrigationLineId ?? '—'}</td>
              <td>{plan.planDate}</td>
              <td>{plan.startTime ?? '—'}</td>
              <td>{plan.plannedDepthMm.toLocaleString(locale)}</td>
              <td><Button onClick={() => { setReason(''); setCancelError(''); setTarget(plan) }}>
                {t(locale, 'setup.plans.cancel')}
              </Button></td>
            </tr>
          })}</tbody>
        </TableCard>
      )}
    {target && <Modal title={t(locale, 'setup.plans.cancel')} closeLabel={t(locale, 'ui.cancel')}
      onClose={() => { if (!busy) setTarget(null) }}>
      <form onSubmit={(e) => { e.preventDefault(); void cancel() }}>
        <label>{t(locale, 'setup.plans.reason')}
          <textarea value={reason} maxLength={500} onChange={(e) => setReason(e.target.value)} required />
        </label>
        {cancelError && <Notice tone="error">{cancelError}</Notice>}
        <Button type="submit" variant="primary" disabled={busy || !reason.trim()}>{t(locale, 'ui.confirm')}</Button>
      </form>
    </Modal>}
  </>
}
