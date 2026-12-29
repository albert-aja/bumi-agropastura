import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import type { IrrigationLine, IrrigationPlan } from '../types/api'
import { Badge, Button, Modal, Notice, Pagination, SegmentedTabs, TableCard } from './ui'

type PlanTab = 'suggested' | 'pending_approval' | 'planned' | 'history'

const HISTORY_STATUSES = new Set(['rejected', 'cancelled', 'superseded'])

function statusTone(status: string): 'ok' | 'warn' | 'bad' | 'info' | 'neutral' {
  if (status === 'planned') return 'ok'
  if (status === 'suggested') return 'info'
  if (status === 'pending_approval') return 'warn'
  if (status === 'rejected' || status === 'cancelled') return 'bad'
  return 'neutral'
}

export default function IrrigationPlans({ farmId, locale, revision, zoneId, zones, lines, onCancelled }: {
  farmId: string
  locale: Locale
  revision: number
  zoneId: string
  zones: [string, string][]
  lines: IrrigationLine[]
  onCancelled: () => void
}) {
  const [tab, setTab] = useState<PlanTab>('suggested')
  const [plans, setPlans] = useState<IrrigationPlan[] | null>(null)
  const [page, setPage] = useState(1)
  const [pageSize, setPageSize] = useState(25)
  const [error, setError] = useState('')
  const [reload, setReload] = useState(0)
  const [busy, setBusy] = useState(false)
  const [actionError, setActionError] = useState('')

  const [cancelTarget, setCancelTarget] = useState<IrrigationPlan | null>(null)
  const [rejectTarget, setRejectTarget] = useState<IrrigationPlan | null>(null)
  const [replaceTarget, setReplaceTarget] = useState<IrrigationPlan | null>(null)
  const [reason, setReason] = useState('')

  const [repLineId, setRepLineId] = useState('')
  const [repDate, setRepDate] = useState('')
  const [repDepth, setRepDepth] = useState('')
  const [repStart, setRepStart] = useState('')
  const [repDuration, setRepDuration] = useState('')
  const [repNote, setRepNote] = useState('')

  useEffect(() => {
    let current = true
    setError('')
    api.irrigationPlans(farmId, false).then((list) => { if (current) setPlans(list) })
      .catch((e: unknown) => { if (current) setError(e instanceof Error ? e.message : String(e)) })
    return () => { current = false }
  }, [farmId, revision, reload])

  const openReplace = (plan: IrrigationPlan) => {
    setReplaceTarget(plan)
    setRepLineId(plan.irrigationLineId ?? plan.candidateLines?.[0]?.lineId ?? '')
    setRepDate(plan.planDate)
    setRepDepth(String(plan.plannedDepthMm))
    setRepStart(plan.startTime ?? '')
    const matched = plan.candidateLines?.find((c) => c.lineId === (plan.irrigationLineId ?? plan.candidateLines?.[0]?.lineId))
    setRepDuration(plan.durationMin != null ? String(plan.durationMin) : matched?.estimatedDurationMin != null ? String(matched.estimatedDurationMin) : '')
    setRepNote(plan.note ?? '')
    setReason('')
    setActionError('')
  }

  const refresh = () => {
    setReload((n) => n + 1)
    onCancelled()
  }

  const approve = async (plan: IrrigationPlan) => {
    if (busy) return
    setBusy(true); setActionError('')
    try {
      await api.approveIrrigationPlan(farmId, plan.id)
      refresh()
    } catch (e) {
      setActionError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }

  const cancel = async () => {
    if (!cancelTarget || !reason.trim() || busy) return
    setBusy(true); setActionError('')
    try {
      await api.cancelIrrigationPlan(farmId, cancelTarget.id, { reason: reason.trim() })
      setCancelTarget(null)
      refresh()
    } catch (e) {
      setActionError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }

  const reject = async () => {
    if (!rejectTarget || !reason.trim() || busy) return
    setBusy(true); setActionError('')
    try {
      await api.rejectIrrigationPlan(farmId, rejectTarget.id, { reason: reason.trim() })
      setRejectTarget(null)
      refresh()
    } catch (e) {
      setActionError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }

  const replace = async () => {
    if (!replaceTarget || !reason.trim() || !repDate || !repDepth || busy) return
    setBusy(true); setActionError('')
    try {
      await api.replaceIrrigationPlan(farmId, replaceTarget.id, {
        irrigationLineId: repLineId || null,
        planDate: repDate,
        plannedDepthMm: Number(repDepth),
        startTime: repStart ? repStart : null,
        durationMin: repStart && repDuration ? Number(repDuration) : null,
        note: repNote.trim() || null,
        reason: reason.trim(),
      })
      setReplaceTarget(null)
      refresh()
    } catch (e) {
      setActionError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }

  const zonePlans = plans?.filter((p) => !zoneId || p.zoneId === zoneId)
  const rows = zonePlans?.filter((p) =>
    tab === 'history' ? HISTORY_STATUSES.has(p.status) : p.status === tab)
  const pages = rows ? Math.max(1, Math.ceil(rows.length / pageSize)) : 1
  const safePage = Math.min(page, pages)
  const visibleRows = rows?.slice((safePage - 1) * pageSize, safePage * pageSize)

  useEffect(() => { setPage(1) }, [tab, zoneId, farmId])

  const eligibleLinesForTarget = replaceTarget
    ? lines.filter((l) => l.zoneId === replaceTarget.zoneId)
    : []

  return <>
    <h3>{t(locale, 'setup.plans.heading')}</h3>
    <div className="mb-3">
      <SegmentedTabs
        label={t(locale, 'setup.plans.heading')}
        value={tab}
        onChange={setTab}
        tabs={(['suggested', 'pending_approval', 'planned', 'history'] as PlanTab[]).map((id) => {
          const count = zonePlans?.filter((p) =>
            id === 'history' ? HISTORY_STATUSES.has(p.status) : p.status === id).length ?? 0
          return { id, label: `${t(locale, `setup.plans.tab.${id}`)} (${count})` }
        })}
      />
    </div>
    {actionError && !cancelTarget && !rejectTarget && !replaceTarget && <Notice tone="error">{actionError}</Notice>}
    {error ? <Notice tone="error">{error}</Notice>
      : !rows ? <p role="status">{t(locale, 'ui.loading')}</p>
      : rows.length === 0 ? <p>{t(locale, 'setup.plans.empty')}</p> : (
        <TableCard>
          <thead><tr>
            <th>{t(locale, 'setup.field.zoneId')}</th>
            <th>{t(locale, 'setup.field.irrigationLineId')}</th>
            <th>{t(locale, 'setup.field.planDate')}</th>
            <th>{t(locale, 'setup.field.startTime')}</th>
            <th>{t(locale, 'setup.field.plannedDepthMm')}</th>
            <th>{t(locale, 'setup.plans.status')}</th>
            <th>{t(locale, 'setup.plans.source')}</th>
            <th>{t(locale, 'setup.plans.actions')}</th>
          </tr></thead>
          <tbody>{visibleRows!.map((plan) => {
            const line = lines.find((l) => l.lineId === plan.irrigationLineId)
            const detailReason = plan.rejectReason ?? plan.replaceReason ?? plan.cancelReason
            return <tr key={plan.id}>
              <td>{zones.find(([id]) => id === plan.zoneId)?.[1] ?? plan.zoneId}</td>
              <td>
                <div>{line ? `${line.code} · ${line.name}` : plan.irrigationLineId ?? '—'}</div>
                {plan.candidateLines && plan.candidateLines.length > 0 && (
                  <div className="muted" style={{ fontSize: '0.78rem' }}>
                    {plan.candidateLines.map((c) => c.estimatedDurationMin != null
                      ? `${c.code}: ${t(locale, 'setup.plans.estMin', { min: c.estimatedDurationMin.toLocaleString(locale) })}`
                      : c.code).join(' · ')}
                  </div>
                )}
              </td>
              <td>{plan.planDate}</td>
              <td>{plan.startTime ?? '—'}</td>
              <td>{plan.plannedDepthMm.toLocaleString(locale)}</td>
              <td>
                <Badge tone={statusTone(plan.status)}>
                  {t(locale, `setup.plans.status.${plan.status}`)}
                </Badge>
                {detailReason && <div className="muted" style={{ fontSize: '0.78rem' }}>{detailReason}</div>}
              </td>
              <td>{t(locale, `setup.plans.source.${plan.source || 'manual'}`)}</td>
              <td>
                <div className="flex flex-wrap gap-1">
                  {(plan.status === 'suggested' || plan.status === 'pending_approval') && (
                    <>
                      <Button variant="primary" disabled={busy} onClick={() => { void approve(plan) }}>
                        {t(locale, 'setup.plans.approve')}
                      </Button>
                      <Button disabled={busy} onClick={() => { setReason(''); setActionError(''); setRejectTarget(plan) }}>
                        {t(locale, 'setup.plans.reject')}
                      </Button>
                    </>
                  )}
                  {(plan.status === 'suggested' || plan.status === 'pending_approval' || plan.status === 'planned') && (
                    <Button disabled={busy} onClick={() => openReplace(plan)}>
                      {t(locale, 'setup.plans.replace')}
                    </Button>
                  )}
                  {(plan.status === 'planned' || plan.status === 'pending_approval') && (
                    <Button disabled={busy} onClick={() => { setReason(''); setActionError(''); setCancelTarget(plan) }}>
                      {t(locale, 'setup.plans.cancel')}
                    </Button>
                  )}
                </div>
              </td>
            </tr>
          })}</tbody>
        </TableCard>
      )}
    {rows && (
      <Pagination
        page={safePage}
        pages={pages}
        totalCount={rows.length}
        pageSize={pageSize}
        onPageSizeChange={(size) => { setPageSize(size); setPage(1) }}
        onChange={setPage}
        locale={locale}
      />
    )}

    {cancelTarget && <Modal title={t(locale, 'setup.plans.cancel')} closeLabel={t(locale, 'ui.cancel')}
      onClose={() => { if (!busy) setCancelTarget(null) }}>
      <form onSubmit={(e) => { e.preventDefault(); void cancel() }}>
        <label>{t(locale, 'setup.plans.reason')}
          <textarea value={reason} maxLength={500} onChange={(e) => setReason(e.target.value)} required />
        </label>
        {actionError && <Notice tone="error">{actionError}</Notice>}
        <Button type="submit" variant="primary" disabled={busy || !reason.trim()}>{t(locale, 'ui.confirm')}</Button>
      </form>
    </Modal>}

    {rejectTarget && <Modal title={t(locale, 'setup.plans.reject')} closeLabel={t(locale, 'ui.cancel')}
      onClose={() => { if (!busy) setRejectTarget(null) }}>
      <form onSubmit={(e) => { e.preventDefault(); void reject() }}>
        <label>{t(locale, 'setup.plans.rejectReason')}
          <textarea value={reason} maxLength={500} onChange={(e) => setReason(e.target.value)} required />
        </label>
        {actionError && <Notice tone="error">{actionError}</Notice>}
        <Button type="submit" variant="primary" disabled={busy || !reason.trim()}>{t(locale, 'ui.confirm')}</Button>
      </form>
    </Modal>}

    {replaceTarget && <Modal title={t(locale, 'setup.plans.replace')} closeLabel={t(locale, 'ui.cancel')}
      onClose={() => { if (!busy) setReplaceTarget(null) }}>
      <form onSubmit={(e) => { e.preventDefault(); void replace() }}>
        <label>{t(locale, 'setup.field.irrigationLineId')}
          <select value={repLineId} onChange={(e) => {
            const nextLine = e.target.value
            setRepLineId(nextLine)
            const matched = replaceTarget.candidateLines?.find((c) => c.lineId === nextLine)
            if (matched?.estimatedDurationMin != null) setRepDuration(String(matched.estimatedDurationMin))
          }}>
            <option value="">{t(locale, 'setup.plans.noLine')}</option>
            {eligibleLinesForTarget.map((l) => (
              <option key={l.lineId} value={l.lineId}>{`${l.code} · ${l.name}`}</option>
            ))}
          </select>
        </label>
        <label>{t(locale, 'setup.field.planDate')}
          <input type="date" value={repDate} onChange={(e) => setRepDate(e.target.value)} required />
        </label>
        <label>{t(locale, 'setup.field.plannedDepthMm')}
          <input type="number" step="0.01" min="0" value={repDepth} onChange={(e) => setRepDepth(e.target.value)} required />
        </label>
        <label>{t(locale, 'setup.field.startTime')}
          <input type="time" value={repStart} onChange={(e) => setRepStart(e.target.value)} />
        </label>
        {repStart && (
          <label>{t(locale, 'setup.plans.durationMin')}
            <input type="number" step="0.1" min="0.1" max="1440" value={repDuration}
              onChange={(e) => setRepDuration(e.target.value)} required />
          </label>
        )}
        <label>{t(locale, 'setup.plans.note')}
          <input type="text" maxLength={500} value={repNote} onChange={(e) => setRepNote(e.target.value)} />
        </label>
        <label>{t(locale, 'setup.plans.replaceReason')}
          <textarea value={reason} maxLength={500} onChange={(e) => setReason(e.target.value)} required />
        </label>
        {actionError && <Notice tone="error">{actionError}</Notice>}
        <Button type="submit" variant="primary" disabled={busy || !reason.trim() || (Boolean(repStart) && (!repLineId || !repDuration))}>
          {t(locale, 'ui.confirm')}
        </Button>
      </form>
    </Modal>}
  </>
}
