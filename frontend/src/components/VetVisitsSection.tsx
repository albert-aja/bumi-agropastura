import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { downloadCsv } from '../lib/csv'
import { fmtDate, fmtNum } from '../lib/locale'
import { atLeast } from '../lib/roles'
import { makeIdempotencyKey } from '../lib/wizard'
import type { AnimalGroup, Farm, VetFollowUp, VetVisit } from '../types/api'
import { canCloseFollowUps, CloseFollowUpDialog, VetFollowUpsView } from './VetFollowUps'
import { Stethoscope } from 'lucide-react'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, TableCard, useConfirm } from './ui'
import { farmTodayIso } from '../lib/farmDate'

const message = (e: unknown) => (e instanceof Error ? e.message : String(e))
const uid = () => crypto.randomUUID()
const defaultRange = (timeZone?: string) => {
  const to = farmTodayIso(timeZone)
  return { from: `${to.slice(0, 7)}-01`, to }
}

export function VetVisitsView({
  locale,
  rows,
  canManage,
  onVoid,
  onExport,
}: {
  locale: Locale
  rows: VetVisit[]
  canManage: boolean
  onVoid?: (v: VetVisit) => void
  onExport?: () => void
}) {
  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <Notice tone="warn">{t(locale, 'health.advisoryDisclaimer')}</Notice>
        {onExport && <Button disabled={rows.length === 0} onClick={onExport}>{t(locale, 'health.exportVetCsv')}</Button>}
      </div>
      {rows.length === 0 ? <EmptyState icon={Stethoscope}>{t(locale, 'health.vetEmpty')}</EmptyState> : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'health.date')}</th>
              <th>{t(locale, 'health.herd')}</th>
              <th>{t(locale, 'health.vetName')}</th>
              <th>{t(locale, 'health.reason')}</th>
              <th>{t(locale, 'health.stockLot')}</th>
              <th>{t(locale, 'health.withdrawalDays')}</th>
              <th>{t(locale, 'health.followUpDate')}</th>
              {canManage && <th>{t(locale, 'health.vetCost')}</th>}
              {canManage && <th />}
            </tr>
          </thead>
          <tbody>
            {rows.map((v) => (
              <tr key={v.id}>
                <td>{fmtDate(v.visitDate, locale)}</td>
                <td>{v.groupCode ?? '—'}</td>
                <td><strong>{v.vetName}</strong>{v.vetLicense && <div className="muted text-xs">{v.vetLicense}</div>}</td>
                <td>{v.reason}{v.advisoryNote && <div className="muted text-xs">{v.advisoryNote}</div>}</td>
                <td>{v.invLotCode ?? '—'}</td>
                <td>{v.withdrawalDays ?? '—'}</td>
                <td>{v.followUpDate ? fmtDate(v.followUpDate, locale) : '—'}</td>
                {canManage && (
                  <td>
                    {v.visitCostIdr === null
                      ? <Badge tone="warn">{t(locale, 'health.incomplete')}</Badge>
                      : `${fmtNum(v.visitCostIdr, locale)} ${v.currency ?? 'IDR'}`}
                  </td>
                )}
                {canManage && <td>{onVoid && <Button onClick={() => onVoid(v)}>{t(locale, 'health.void')}</Button>}</td>}
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}
    </div>
  )
}

export default function VetVisitsSection({ farm, locale }: { farm: Farm; locale: Locale }) {
  const init = defaultRange(farm.timezone)
  const [from, setFrom] = useState(init.from)
  const [to, setTo] = useState(init.to)
  const [groups, setGroups] = useState<AnimalGroup[]>([])
  const [rows, setRows] = useState<VetVisit[]>([])
  // kept with its farm, so another farm's rows are never shown while loading
  const [followUps, setFollowUps] = useState<{ farmId: string; rows: VetFollowUp[] | null } | null>(null)
  const due = followUps?.farmId === farm.id ? followUps : null
  const [closing, setClosing] = useState<VetFollowUp | null>(null)
  const [groupId, setGroupId] = useState('')
  const [vetName, setVetName] = useState('')
  const [vetLicense, setVetLicense] = useState('')
  const [reason, setReason] = useState('')
  const [observedSigns, setObservedSigns] = useState('')
  const [advisoryNote, setAdvisoryNote] = useState('')
  const [followUpDate, setFollowUpDate] = useState('')
  const [withdrawalDays, setWithdrawalDays] = useState('')
  const [visitCostIdr, setVisitCostIdr] = useState('')
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState('')

  const canManage = atLeast(farm.role, 'supervisor')

  const load = useCallback(async () => {
    // loaded on its own: a failure here must not blank the visits, and the reverse
    void api.vetFollowUps(farm.id).then(
      (rows) => setFollowUps({ farmId: farm.id, rows }),
      () => setFollowUps({ farmId: farm.id, rows: null }),
    )
    const [g, v] = await Promise.all([api.animalGroups(farm.id), api.vetVisits(farm.id, { from, to })])
    setGroups(g)
    setRows(v)
  }, [farm.id, from, to])

  useEffect(() => {
    setErr('')
    load().catch((e) => setErr(message(e)))
  }, [load])

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!vetName.trim() || !reason.trim()) return
    setBusy(true); setErr('')
    try {
      await api.recordVetVisit(farm.id, {
        id: uid(),
        groupId: groupId || null,
        observedAt: new Date().toISOString(),
        vetName: vetName.trim(),
        vetLicense: vetLicense.trim() || null,
        reason: reason.trim(),
        observedSigns: observedSigns.trim() || null,
        advisoryNote: advisoryNote.trim() || null,
        followUpDate: followUpDate || null,
        withdrawalDays: withdrawalDays.trim() ? Number(withdrawalDays) : null,
        visitCostIdr: visitCostIdr.trim() ? Number(visitCostIdr) : null,
      }, makeIdempotencyKey())
      setVetName(''); setVetLicense(''); setReason(''); setObservedSigns(''); setAdvisoryNote(''); setFollowUpDate(''); setWithdrawalDays(''); setVisitCostIdr('')
      await load()
    } catch (ex) {
      setErr(message(ex))
    } finally {
      setBusy(false)
    }
  }

  const [ask, confirmDialog] = useConfirm(locale)
  const voidVisit = async (v: VetVisit) => {
    if (!(await ask(t(locale, 'health.confirmVoid')))) return
    setBusy(true); setErr('')
    try {
      await api.recordVetVisit(farm.id, {
        id: uid(),
        groupId: v.groupId,
        observedAt: v.observedAt,
        vetName: v.vetName,
        reason: v.reason,
        correctsId: v.id,
        voided: true,
      }, makeIdempotencyKey())
      await load()
    } catch (ex) {
      setErr(message(ex))
    } finally {
      setBusy(false)
    }
  }

  const closeFollowUp = async (note: string) => {
    if (!closing) return
    setBusy(true); setErr('')
    try {
      await api.closeVetFollowUp(farm.id, closing.visitId, { id: uid(), note }, makeIdempotencyKey())
      setClosing(null)
      await load()
    } catch (ex) {
      setClosing(null)
      setErr(message(ex))
    } finally {
      setBusy(false)
    }
  }

  const exportCsv = () => {
    downloadCsv(`vet-visits-${from}-${to}.csv`, rows.map((v) => ({
      date: v.visitDate,
      herd: v.groupCode,
      vetName: v.vetName,
      vetLicense: v.vetLicense,
      reason: v.reason,
      advisoryNote: v.advisoryNote,
      stockLot: v.invLotCode,
      withdrawalDays: v.withdrawalDays,
      followUpDate: v.followUpDate,
      visitCostIdr: v.visitCostIdr,
      incomplete: v.visitCostIdr === null ? 'yes' : 'no',
    })))
  }

  return (
    <div className="space-y-4">
      <VetFollowUpsView locale={locale} rows={due?.rows ?? null} failed={due !== null && due.rows === null} canManage={canCloseFollowUps(farm.role)} onClose={setClosing} />
      {closing && (
        <CloseFollowUpDialog locale={locale} busy={busy} onSave={(note) => void closeFollowUp(note)} onCancel={() => setClosing(null)} />
      )}
      {canManage && (
        <Card>
          <SectionHeader title={t(locale, 'health.newVetVisit')} />
          <form className="form-grid" onSubmit={(e) => void submit(e)}>
            <label>{t(locale, 'health.herd')}
              <select value={groupId} onChange={(e) => setGroupId(e.target.value)}>
                <option value="">{t(locale, 'common.none')}</option>
                {groups.filter((g) => !g.closedOn).map((g) => <option key={g.id} value={g.id}>{g.code} · {g.name}</option>)}
              </select>
            </label>
            <label>{t(locale, 'health.vetName')}
              <input required maxLength={160} value={vetName} onChange={(e) => setVetName(e.target.value)} />
            </label>
            <label>{t(locale, 'health.vetLicense')}
              <input maxLength={80} value={vetLicense} onChange={(e) => setVetLicense(e.target.value)} />
            </label>
            <label>{t(locale, 'health.reason')}
              <input required maxLength={200} value={reason} onChange={(e) => setReason(e.target.value)} />
            </label>
            <label>{t(locale, 'health.observedSigns')}
              <input maxLength={2000} value={observedSigns} onChange={(e) => setObservedSigns(e.target.value)} />
            </label>
            <label>{t(locale, 'health.advisoryNote')}
              <input maxLength={2000} value={advisoryNote} onChange={(e) => setAdvisoryNote(e.target.value)} />
            </label>
            <label>{t(locale, 'health.followUpDate')}
              <input type="date" value={followUpDate} onChange={(e) => setFollowUpDate(e.target.value)} />
            </label>
            <label>{t(locale, 'health.withdrawalDays')}
              <input type="number" min="0" max="3650" step="1" value={withdrawalDays} onChange={(e) => setWithdrawalDays(e.target.value)} />
            </label>
            <label>{t(locale, 'health.vetCost')}
              <input type="number" min="0" step="any" value={visitCostIdr} onChange={(e) => setVisitCostIdr(e.target.value)} />
            </label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>
        </Card>
      )}
      <div className="filter-row">
        <label>{t(locale, 'alerts.fromDate')}<input type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></label>
        <label>{t(locale, 'alerts.toDate')}<input type="date" value={to} onChange={(e) => setTo(e.target.value)} /></label>
      </div>
      {err && <Notice tone="error">{err}</Notice>}
      <VetVisitsView locale={locale} rows={rows} canManage={canManage} onVoid={voidVisit} onExport={exportCsv} />
      {confirmDialog}
    </div>
  )
}
