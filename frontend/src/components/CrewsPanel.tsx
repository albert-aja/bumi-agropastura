import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { downloadCsv } from '../lib/csv'
import { atLeast } from '../lib/roles'
import { makeIdempotencyKey, todayInTimeZone } from '../lib/wizard'
import type {
  Crew,
  CrewAttendance,
  CrewPieceEntry,
  CrewWorker,
  EarningsSummary,
  Farm,
  PieceRate,
  ZoneSummary,
} from '../types/api'
import { Badge, Button, Card, EmptyState, Notice, SegmentedTabs, TableCard, useConfirm } from './ui'
import ContractorJobsSection from './ContractorJobsSection'

export type CrewsTab = 'roster' | 'attendance' | 'piece' | 'contractor_jobs' | 'earnings'

const PIECE_UOMS = ['bunch', 'kg', 't', 'crate', 'piece', 'L'] as const
const ATTENDANCE_STATUSES = ['present', 'half_day', 'absent', 'leave'] as const

function fmtMoney(v: number | null, locale: Locale = 'en'): string {
  return v === null ? '—' : v.toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB', { minimumFractionDigits: 0, maximumFractionDigits: 2 })
}

/** Pure presentational view exported for SSR tests. */
export function CrewsView({
  locale,
  canManageRates,
  tab,
  onTab,
  crews,
  workers,
  rates,
  attendance,
  pieceEntries,
  earnings,
  fromDate,
  toDate,
  onFromDate,
  onToDate,
  error,
  busy,
  onExportCsv,
  onAddCrew,
  onAddWorker,
  onUpdateWorker,
  onAddRate,
  onLogAttendance,
  onVoidAttendance,
  onLogPieceEntry,
  onVoidPieceEntry,
  zones,
}: {
  locale: Locale
  canManageRates: boolean
  tab: CrewsTab
  onTab: (next: CrewsTab) => void
  crews: Crew[]
  workers: CrewWorker[]
  rates: PieceRate[]
  attendance: CrewAttendance[]
  pieceEntries: CrewPieceEntry[]
  earnings: EarningsSummary | null
  fromDate: string
  toDate: string
  onFromDate: (v: string) => void
  onToDate: (v: string) => void
  error: string
  busy: boolean
  onExportCsv: () => void
  onAddCrew: (body: { code: string; name: string; foremanName?: string }) => void
  onAddWorker: (body: {
    code: string
    name: string
    workerKind: string
    crewId?: string
    contractorCompany?: string
    payBasis: string
    dailyRateIdr?: number
  }) => void
  onUpdateWorker?: (workerId: string, body: {
    crewId?: string
    contractorCompany?: string
    payBasis?: string
    dailyRateIdr?: number
    active?: boolean
  }) => void
  onAddRate: (body: {
    crewId?: string
    taskCode: string
    uomCode: string
    ratePerUnit: number
    effectiveFrom: string
  }) => void
  onLogAttendance: (body: {
    workerId: string
    crewId?: string
    workDate: string
    status: string
    hoursWorked?: number
    zoneId?: string
  }) => void
  onVoidAttendance: (row: CrewAttendance) => void
  onLogPieceEntry: (body: {
    workerId: string
    crewId?: string
    workDate: string
    taskCode: string
    quantity: number
    uomCode: string
    zoneId?: string
  }) => void
  onVoidPieceEntry: (row: CrewPieceEntry) => void
  zones: ZoneSummary[]
}) {
  const [crewForm, setCrewForm] = useState({ code: '', name: '', foremanName: '' })
  const [workerForm, setWorkerForm] = useState({
    code: '',
    name: '',
    workerKind: 'employee',
    crewId: '',
    contractorCompany: '',
    payBasis: 'daily',
    dailyRateIdr: '',
  })
  const [rateForm, setRateForm] = useState({
    crewId: '',
    taskCode: 'palm_cut',
    uomCode: 'bunch',
    ratePerUnit: '',
    effectiveFrom: fromDate,
  })
  const [attForm, setAttForm] = useState({
    workerId: workers[0]?.id ?? '',
    workDate: toDate,
    status: 'present',
    hoursWorked: '8',
    zoneId: '',
  })
  const [pieceForm, setPieceForm] = useState({
    workerId: workers[0]?.id ?? '',
    workDate: toDate,
    taskCode: 'palm_cut',
    quantity: '',
    uomCode: 'bunch',
    zoneId: '',
  })
  const [editingWorker, setEditingWorker] = useState<CrewWorker | null>(null)
  const [editWorkerForm, setEditWorkerForm] = useState({
    crewId: '',
    contractorCompany: '',
    payBasis: 'daily',
    dailyRateIdr: '',
    active: true,
  })

  const startEditWorker = (w: CrewWorker) => {
    setEditingWorker(w)
    setEditWorkerForm({
      crewId: w.crewId ?? '',
      contractorCompany: w.contractorCompany ?? '',
      payBasis: w.payBasis,
      dailyRateIdr: w.dailyRateIdr == null ? '' : String(w.dailyRateIdr),
      active: w.active,
    })
  }

  const submitEditWorker = (e: FormEvent) => {
    e.preventDefault()
    if (!editingWorker || !onUpdateWorker) return
    const body: {
      crewId?: string
      contractorCompany?: string
      payBasis?: string
      dailyRateIdr?: number
      active?: boolean
    } = {
      contractorCompany: editWorkerForm.contractorCompany.trim(),
      payBasis: editWorkerForm.payBasis,
      active: editWorkerForm.active,
    }
    if (editWorkerForm.crewId) body.crewId = editWorkerForm.crewId
    if (editWorkerForm.dailyRateIdr.trim() !== '') {
      const rate = Number(editWorkerForm.dailyRateIdr)
      if (Number.isFinite(rate) && rate >= 0) body.dailyRateIdr = rate
    }
    onUpdateWorker(editingWorker.id, body)
    setEditingWorker(null)
  }

  const tabs: { id: CrewsTab; label: string }[] = [
    { id: 'roster', label: t(locale, 'crews.tab.roster') },
    { id: 'attendance', label: t(locale, 'crews.tab.attendance') },
    { id: 'piece', label: t(locale, 'crews.tab.piece') },
    { id: 'contractor_jobs', label: t(locale, 'crews.tab.contractor_jobs') },
    ...(canManageRates ? [{ id: 'earnings' as CrewsTab, label: t(locale, 'crews.tab.earnings') }] : []),
  ]

  const submitCrew = (e: FormEvent) => {
    e.preventDefault()
    if (!crewForm.code.trim() || !crewForm.name.trim()) return
    onAddCrew({
      code: crewForm.code.trim(),
      name: crewForm.name.trim(),
      foremanName: crewForm.foremanName.trim() || undefined,
    })
    setCrewForm({ code: '', name: '', foremanName: '' })
  }

  const submitWorker = (e: FormEvent) => {
    e.preventDefault()
    if (!workerForm.code.trim() || !workerForm.name.trim()) return
    const rate = workerForm.dailyRateIdr.trim() ? Number(workerForm.dailyRateIdr) : undefined
    onAddWorker({
      code: workerForm.code.trim(),
      name: workerForm.name.trim(),
      workerKind: workerForm.workerKind,
      crewId: workerForm.crewId || undefined,
      contractorCompany: workerForm.contractorCompany.trim() || undefined,
      payBasis: workerForm.payBasis,
      dailyRateIdr: canManageRates && rate !== undefined && Number.isFinite(rate) ? rate : undefined,
    })
    setWorkerForm({ ...workerForm, code: '', name: '', contractorCompany: '', dailyRateIdr: '' })
  }

  const submitRate = (e: FormEvent) => {
    e.preventDefault()
    const rate = Number(rateForm.ratePerUnit)
    if (!rateForm.taskCode.trim() || !Number.isFinite(rate) || rate < 0 || !rateForm.effectiveFrom) return
    onAddRate({
      crewId: rateForm.crewId || undefined,
      taskCode: rateForm.taskCode.trim(),
      uomCode: rateForm.uomCode,
      ratePerUnit: rate,
      effectiveFrom: rateForm.effectiveFrom,
    })
    setRateForm({ ...rateForm, ratePerUnit: '' })
  }

  const submitAttendance = (e: FormEvent) => {
    e.preventDefault()
    const workerId = attForm.workerId || workers[0]?.id
    if (!workerId || !attForm.workDate) return
    const w = workers.find((x) => x.id === workerId)
    const hours = attForm.hoursWorked.trim() ? Number(attForm.hoursWorked) : undefined
    onLogAttendance({
      workerId,
      crewId: w?.crewId ?? undefined,
      workDate: attForm.workDate,
      status: attForm.status,
      hoursWorked: hours !== undefined && Number.isFinite(hours) ? hours : undefined,
      zoneId: attForm.zoneId || undefined,
    })
  }

  const submitPiece = (e: FormEvent) => {
    e.preventDefault()
    const workerId = pieceForm.workerId || workers[0]?.id
    const qty = Number(pieceForm.quantity)
    if (!workerId || !pieceForm.workDate || !pieceForm.taskCode.trim() || !Number.isFinite(qty) || qty < 0) return
    const w = workers.find((x) => x.id === workerId)
    onLogPieceEntry({
      workerId,
      crewId: w?.crewId ?? undefined,
      workDate: pieceForm.workDate,
      taskCode: pieceForm.taskCode.trim(),
      quantity: qty,
      uomCode: pieceForm.uomCode,
      zoneId: pieceForm.zoneId || undefined,
    })
    setPieceForm({ ...pieceForm, quantity: '' })
  }

  return (
    <div className="space-y-4">
      {error && <Notice tone="error">{error}</Notice>}
      <div className="flex flex-wrap items-end justify-between gap-3">
        <SegmentedTabs label={t(locale, 'work.crews')} value={tab} onChange={onTab} tabs={tabs} />
        <div className="flex flex-wrap items-end gap-2">
          <label className="block space-y-1">
            <span className="text-xs">{t(locale, 'crews.from')}</span>
            <input type="date" value={fromDate} onChange={(e) => onFromDate(e.target.value)} />
          </label>
          <label className="block space-y-1">
            <span className="text-xs">{t(locale, 'crews.to')}</span>
            <input type="date" value={toDate} onChange={(e) => onToDate(e.target.value)} />
          </label>
        </div>
      </div>

      {tab === 'roster' && (
        <div className="space-y-4">
          <Card className="space-y-3">
            <strong className="block text-sm">{t(locale, 'crews.newCrew')}</strong>
            <form className="grid gap-3 md:grid-cols-4 items-end" onSubmit={submitCrew}>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.code')}</span>
                <input value={crewForm.code} maxLength={40} onChange={(e) => setCrewForm({ ...crewForm, code: e.target.value })} />
              </label>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.name')}</span>
                <input value={crewForm.name} maxLength={120} onChange={(e) => setCrewForm({ ...crewForm, name: e.target.value })} />
              </label>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.foreman')}</span>
                <input value={crewForm.foremanName} maxLength={120} onChange={(e) => setCrewForm({ ...crewForm, foremanName: e.target.value })} />
              </label>
              <Button type="submit" variant="primary" disabled={busy || !crewForm.code.trim() || !crewForm.name.trim()}>
                {t(locale, 'crews.addCrew')}
              </Button>
            </form>
          </Card>

          <Card className="space-y-3">
            <strong className="block text-sm">{t(locale, 'crews.newWorker')}</strong>
            <form className="grid gap-3 md:grid-cols-4 items-end" onSubmit={submitWorker}>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.code')}</span>
                <input value={workerForm.code} maxLength={40} onChange={(e) => setWorkerForm({ ...workerForm, code: e.target.value })} />
              </label>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.name')}</span>
                <input value={workerForm.name} maxLength={120} onChange={(e) => setWorkerForm({ ...workerForm, name: e.target.value })} />
              </label>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.kind')}</span>
                <select value={workerForm.workerKind} onChange={(e) => setWorkerForm({ ...workerForm, workerKind: e.target.value })}>
                  <option value="employee">{t(locale, 'crews.kind.employee')}</option>
                  <option value="contractor">{t(locale, 'crews.kind.contractor')}</option>
                </select>
              </label>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.crew')}</span>
                <select value={workerForm.crewId} onChange={(e) => setWorkerForm({ ...workerForm, crewId: e.target.value })}>
                  <option value="">{t(locale, 'common.none')}</option>
                  {crews.map((c) => <option key={c.id} value={c.id}>{c.code} · {c.name}</option>)}
                </select>
              </label>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.company')}</span>
                <input value={workerForm.contractorCompany} maxLength={120} onChange={(e) => setWorkerForm({ ...workerForm, contractorCompany: e.target.value })} />
              </label>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.payBasis')}</span>
                <select value={workerForm.payBasis} onChange={(e) => setWorkerForm({ ...workerForm, payBasis: e.target.value })}>
                  <option value="daily">{t(locale, 'crews.basis.daily')}</option>
                  <option value="piece">{t(locale, 'crews.basis.piece')}</option>
                  <option value="mixed">{t(locale, 'crews.basis.mixed')}</option>
                </select>
              </label>
              {canManageRates && (
                <label className="block space-y-1">
                  <span>{t(locale, 'crews.dailyRate')}</span>
                  <input type="number" min="0" step="any" value={workerForm.dailyRateIdr} onChange={(e) => setWorkerForm({ ...workerForm, dailyRateIdr: e.target.value })} />
                </label>
              )}
              <Button type="submit" variant="primary" disabled={busy || !workerForm.code.trim() || !workerForm.name.trim()}>
                {t(locale, 'crews.addWorker')}
              </Button>
            </form>
          </Card>

          {canManageRates && onUpdateWorker && editingWorker && (
            <Card className="space-y-3">
              <strong className="block text-sm">
                {t(locale, 'crews.editWorkerTitle', { code: editingWorker.code, name: editingWorker.name })}
              </strong>
              <form className="grid gap-3 md:grid-cols-4 items-end" onSubmit={submitEditWorker}>
                <label className="block space-y-1">
                  <span>{t(locale, 'crews.crew')}</span>
                  <select value={editWorkerForm.crewId} onChange={(e) => setEditWorkerForm({ ...editWorkerForm, crewId: e.target.value })}>
                    {!editingWorker.crewId && <option value="">{t(locale, 'crews.noCrewChange')}</option>}
                    {crews.map((c) => <option key={c.id} value={c.id}>{c.code} · {c.name}</option>)}
                  </select>
                </label>
                <label className="block space-y-1">
                  <span>{t(locale, 'crews.company')}</span>
                  <input maxLength={120} value={editWorkerForm.contractorCompany} onChange={(e) => setEditWorkerForm({ ...editWorkerForm, contractorCompany: e.target.value })} />
                </label>
                <label className="block space-y-1">
                  <span>{t(locale, 'crews.payBasis')}</span>
                  <select value={editWorkerForm.payBasis} onChange={(e) => setEditWorkerForm({ ...editWorkerForm, payBasis: e.target.value })}>
                    <option value="daily">{t(locale, 'crews.basis.daily')}</option>
                    <option value="piece">{t(locale, 'crews.basis.piece')}</option>
                    <option value="mixed">{t(locale, 'crews.basis.mixed')}</option>
                  </select>
                </label>
                <label className="block space-y-1">
                  <span>{t(locale, 'crews.dailyRate')}</span>
                  <input type="number" min="0" step="any" value={editWorkerForm.dailyRateIdr} onChange={(e) => setEditWorkerForm({ ...editWorkerForm, dailyRateIdr: e.target.value })} />
                </label>
                <label className="flex items-center gap-2">
                  <input type="checkbox" checked={editWorkerForm.active} onChange={(e) => setEditWorkerForm({ ...editWorkerForm, active: e.target.checked })} />
                  <span>{t(locale, 'crews.active')}</span>
                </label>
                <div className="flex gap-2">
                  <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
                  <Button type="button" variant="secondary" disabled={busy} onClick={() => setEditingWorker(null)}>{t(locale, 'ui.cancel')}</Button>
                </div>
              </form>
            </Card>
          )}

          {workers.length === 0 ? (
            <EmptyState>{t(locale, 'crews.emptyWorkers')}</EmptyState>
          ) : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'crews.code')}</th>
                  <th>{t(locale, 'crews.name')}</th>
                  <th>{t(locale, 'crews.kind')}</th>
                  <th>{t(locale, 'crews.crew')}</th>
                  <th>{t(locale, 'crews.company')}</th>
                  <th>{t(locale, 'crews.payBasis')}</th>
                  <th>{t(locale, 'crews.activeStatus')}</th>
                  {canManageRates && <th>{t(locale, 'crews.dailyRate')}</th>}
                  {canManageRates && onUpdateWorker && <th />}
                </tr>
              </thead>
              <tbody>
                {workers.map((w) => (
                  <tr key={w.id}>
                    <td>{w.code}</td>
                    <td>{w.name}</td>
                    <td>{t(locale, `crews.kind.${w.workerKind}`)}</td>
                    <td>{w.crewCode ?? '—'}</td>
                    <td>{w.contractorCompany ?? '—'}</td>
                    <td>{t(locale, `crews.basis.${w.payBasis}`)}</td>
                    <td><Badge tone={w.active ? 'ok' : 'warn'}>{t(locale, w.active ? 'crews.active' : 'crews.inactive')}</Badge></td>
                    {canManageRates && <td>{fmtMoney(w.dailyRateIdr)}</td>}
                    {canManageRates && onUpdateWorker && (
                      <td>
                        <Button type="button" variant="secondary" disabled={busy} onClick={() => startEditWorker(w)}>
                          {t(locale, 'crews.editWorker')}
                        </Button>
                      </td>
                    )}
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}
        </div>
      )}

      {tab === 'attendance' && (
        <div className="space-y-4">
          <Card className="space-y-3">
            <strong className="block text-sm">{t(locale, 'crews.logAttendance')}</strong>
            <form className="grid gap-3 md:grid-cols-6 items-end" onSubmit={submitAttendance}>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.worker')}</span>
                <select value={attForm.workerId || workers[0]?.id || ''} onChange={(e) => setAttForm({ ...attForm, workerId: e.target.value })}>
                  {workers.map((w) => <option key={w.id} value={w.id}>{w.code} · {w.name}</option>)}
                </select>
              </label>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.date')}</span>
                <input type="date" value={attForm.workDate} onChange={(e) => setAttForm({ ...attForm, workDate: e.target.value })} />
              </label>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.status')}</span>
                <select value={attForm.status} onChange={(e) => setAttForm({ ...attForm, status: e.target.value })}>
                  {ATTENDANCE_STATUSES.map((s) => <option key={s} value={s}>{t(locale, `crews.att.${s}`)}</option>)}
                </select>
              </label>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.hours')}</span>
                <input type="number" min="0" max="24" step="0.5" value={attForm.hoursWorked} onChange={(e) => setAttForm({ ...attForm, hoursWorked: e.target.value })} />
              </label>
              <label className="block space-y-1">
                <span>{t(locale, 'work.zone')}</span>
                <select value={attForm.zoneId} onChange={(e) => setAttForm({ ...attForm, zoneId: e.target.value })}>
                  <option value="">{t(locale, 'common.none')}</option>
                  {zones.map((z) => <option key={z.id} value={z.id}>{z.code} · {z.name}</option>)}
                </select>
              </label>
              <Button type="submit" variant="primary" disabled={busy || workers.length === 0}>
                {t(locale, 'ui.save')}
              </Button>
            </form>
          </Card>

          {attendance.length === 0 ? (
            <EmptyState>{t(locale, 'crews.emptyAttendance')}</EmptyState>
          ) : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'crews.date')}</th>
                  <th>{t(locale, 'crews.worker')}</th>
                  <th>{t(locale, 'crews.crew')}</th>
                  <th>{t(locale, 'crews.status')}</th>
                  <th>{t(locale, 'crews.hours')}</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {attendance.map((a) => (
                  <tr key={a.id}>
                    <td>{a.workDate}</td>
                    <td>{a.workerCode} · {a.workerName}</td>
                    <td>{a.crewCode ?? '—'}</td>
                    <td>{t(locale, `crews.att.${a.status}`)}</td>
                    <td>{a.hoursWorked ?? '—'}</td>
                    <td>
                      <Button type="button" variant="secondary" disabled={busy} onClick={() => onVoidAttendance(a)}>
                        {t(locale, 'crews.void')}
                      </Button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}
        </div>
      )}

      {tab === 'piece' && (
        <div className="space-y-4">
          <Card className="space-y-3">
            <strong className="block text-sm">{t(locale, 'crews.logPiece')}</strong>
            <form className="grid gap-3 md:grid-cols-6 items-end" onSubmit={submitPiece}>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.worker')}</span>
                <select value={pieceForm.workerId || workers[0]?.id || ''} onChange={(e) => setPieceForm({ ...pieceForm, workerId: e.target.value })}>
                  {workers.map((w) => <option key={w.id} value={w.id}>{w.code} · {w.name}</option>)}
                </select>
              </label>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.date')}</span>
                <input type="date" value={pieceForm.workDate} onChange={(e) => setPieceForm({ ...pieceForm, workDate: e.target.value })} />
              </label>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.task')}</span>
                <input value={pieceForm.taskCode} maxLength={60} onChange={(e) => setPieceForm({ ...pieceForm, taskCode: e.target.value })} />
              </label>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.qty')}</span>
                <input type="number" min="0" step="any" value={pieceForm.quantity} onChange={(e) => setPieceForm({ ...pieceForm, quantity: e.target.value })} />
              </label>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.uom')}</span>
                <select value={pieceForm.uomCode} onChange={(e) => setPieceForm({ ...pieceForm, uomCode: e.target.value })}>
                  {PIECE_UOMS.map((u) => <option key={u} value={u}>{u}</option>)}
                </select>
              </label>
              <Button type="submit" variant="primary" disabled={busy || workers.length === 0 || !pieceForm.quantity}>
                {t(locale, 'ui.save')}
              </Button>
            </form>
          </Card>

          {pieceEntries.length === 0 ? (
            <EmptyState>{t(locale, 'crews.emptyPiece')}</EmptyState>
          ) : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'crews.date')}</th>
                  <th>{t(locale, 'crews.worker')}</th>
                  <th>{t(locale, 'crews.task')}</th>
                  <th>{t(locale, 'crews.qty')}</th>
                  <th>{t(locale, 'crews.uom')}</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {pieceEntries.map((p) => (
                  <tr key={p.id}>
                    <td>{p.workDate}</td>
                    <td>{p.workerCode} · {p.workerName}</td>
                    <td>{p.taskCode}</td>
                    <td>{p.quantity}</td>
                    <td>{p.uomCode}</td>
                    <td>
                      <Button type="button" variant="secondary" disabled={busy} onClick={() => onVoidPieceEntry(p)}>
                        {t(locale, 'crews.void')}
                      </Button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}
        </div>
      )}

      {tab === 'earnings' && canManageRates && (
        <div className="space-y-4">
          <Card className="space-y-3">
            <strong className="block text-sm">{t(locale, 'crews.newPieceRate')}</strong>
            <form className="grid gap-3 md:grid-cols-6 items-end" onSubmit={submitRate}>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.crew')}</span>
                <select value={rateForm.crewId} onChange={(e) => setRateForm({ ...rateForm, crewId: e.target.value })}>
                  <option value="">{t(locale, 'crews.allCrews')}</option>
                  {crews.map((c) => <option key={c.id} value={c.id}>{c.code} · {c.name}</option>)}
                </select>
              </label>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.task')}</span>
                <input value={rateForm.taskCode} maxLength={60} onChange={(e) => setRateForm({ ...rateForm, taskCode: e.target.value })} />
              </label>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.uom')}</span>
                <select value={rateForm.uomCode} onChange={(e) => setRateForm({ ...rateForm, uomCode: e.target.value })}>
                  {PIECE_UOMS.map((u) => <option key={u} value={u}>{u}</option>)}
                </select>
              </label>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.ratePerUnit')}</span>
                <input type="number" min="0" step="any" value={rateForm.ratePerUnit} onChange={(e) => setRateForm({ ...rateForm, ratePerUnit: e.target.value })} />
              </label>
              <label className="block space-y-1">
                <span>{t(locale, 'crews.effectiveFrom')}</span>
                <input type="date" value={rateForm.effectiveFrom} onChange={(e) => setRateForm({ ...rateForm, effectiveFrom: e.target.value })} />
              </label>
              <Button type="submit" variant="primary" disabled={busy || !rateForm.ratePerUnit}>
                {t(locale, 'crews.addRate')}
              </Button>
            </form>
            {rates.length > 0 && (
              <p className="muted m-0 text-xs">
                {rates.map((r) => `${r.crewCode ?? t(locale, 'crews.allCrews')}: ${r.taskCode} ${fmtMoney(r.ratePerUnit)}/${r.uomCode} (${r.effectiveFrom})`).join(' · ')}
              </p>
            )}
          </Card>

          <Card className="space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div>
                <strong className="block text-sm">{t(locale, 'crews.earningsTitle')}</strong>
                <span className="muted text-xs">{t(locale, 'crews.earningsHelp')}</span>
              </div>
              <Button type="button" variant="secondary" disabled={!earnings || earnings.workers.length === 0} onClick={onExportCsv}>
                {t(locale, 'crews.exportCsv')}
              </Button>
            </div>
            {earnings && earnings.incompleteCount > 0 && (
              <Notice tone="warn">
                {t(locale, 'crews.incompleteWarning', { count: earnings.incompleteCount })}
              </Notice>
            )}
            {earnings && (
              <p className="m-0 text-sm">
                {t(locale, 'crews.knownTotal', { total: fmtMoney(earnings.knownTotalPayIdr), currency: earnings.currency })}
              </p>
            )}
          </Card>

          {earnings && earnings.workers.length > 0 && (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'crews.worker')}</th>
                  <th>{t(locale, 'crews.crew')}</th>
                  <th>{t(locale, 'crews.days')}</th>
                  <th>{t(locale, 'crews.hours')}</th>
                  <th>{t(locale, 'crews.dailyPay')}</th>
                  <th>{t(locale, 'crews.piecePay')}</th>
                  <th>{t(locale, 'crews.totalPay')}</th>
                </tr>
              </thead>
              <tbody>
                {earnings.workers.map((w) => (
                  <tr key={w.workerId}>
                    <td>{w.workerCode} · {w.workerName}</td>
                    <td>{w.crewCode ?? '—'}</td>
                    <td>{w.daysPresent} / {w.halfDays}</td>
                    <td>{w.totalHours}</td>
                    <td>{fmtMoney(w.dailyPayIdr)}</td>
                    <td>{fmtMoney(w.piecePayIdr)}</td>
                    <td>
                      {w.incomplete
                        ? `${t(locale, 'crews.incomplete')} (${w.missingReasons.join(', ')})`
                        : fmtMoney(w.totalPayIdr)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}
        </div>
      )}
    </div>
  )
}

export default function CrewsPanel({ farm, zones, locale }: { farm: Farm; zones: ZoneSummary[]; locale: Locale }) {
  const today = todayInTimeZone(farm.timezone)
  const monthStart = `${today.slice(0, 7)}-01`
  const canManageRates = atLeast(farm.role, 'manager')

  const [tab, setTab] = useState<CrewsTab>('roster')
  const [fromDate, setFromDate] = useState(monthStart)
  const [toDate, setToDate] = useState(today)
  const [ask, confirmDialog] = useConfirm(locale)
  const [crews, setCrews] = useState<Crew[]>([])
  const [workers, setWorkers] = useState<CrewWorker[]>([])
  const [rates, setRates] = useState<PieceRate[]>([])
  const [attendance, setAttendance] = useState<CrewAttendance[]>([])
  const [pieceEntries, setPieceEntries] = useState<CrewPieceEntry[]>([])
  const [earnings, setEarnings] = useState<EarningsSummary | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [rev, setRev] = useState(0)

  const load = useCallback(async () => {
    try {
      const [c, w, a, p] = await Promise.all([
        api.crews(farm.id),
        api.crewWorkers(farm.id),
        api.crewAttendance(farm.id, fromDate, toDate),
        api.crewPieceEntries(farm.id, fromDate, toDate),
      ])
      setCrews(c)
      setWorkers(w)
      setAttendance(a)
      setPieceEntries(p)
      if (canManageRates) {
        const [r, e] = await Promise.all([
          api.crewPieceRates(farm.id),
          api.crewEarnings(farm.id, fromDate, toDate),
        ])
        setRates(r)
        setEarnings(e)
      }
      setError('')
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err))
    }
  }, [farm.id, fromDate, toDate, canManageRates])

  useEffect(() => { void load() }, [load, rev])

  const act = async (fn: () => Promise<unknown>) => {
    setBusy(true)
    setError('')
    try {
      await fn()
      setRev((n) => n + 1)
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err))
    } finally {
      setBusy(false)
    }
  }

  const exportCsv = () => {
    if (!earnings || earnings.workers.length === 0) return
    downloadCsv(`crew-earnings-${farm.code}-${fromDate}-${toDate}.csv`, earnings.workers.map((w) => ({
      workerCode: w.workerCode,
      workerName: w.workerName,
      workerKind: w.workerKind,
      contractorCompany: w.contractorCompany,
      crewCode: w.crewCode,
      payBasis: w.payBasis,
      daysPresent: w.daysPresent,
      halfDays: w.halfDays,
      daysAbsent: w.daysAbsent,
      daysLeave: w.daysLeave,
      totalHours: w.totalHours,
      dailyPayIdr: w.dailyPayIdr,
      pieceEntryCount: w.pieceEntryCount,
      piecePayIdr: w.piecePayIdr,
      totalPayIdr: w.totalPayIdr,
      incomplete: w.incomplete ? 'yes' : 'no',
      missingReasons: w.missingReasons.join('; '),
    })))
  }

  return (
    <>
    <CrewsView
      locale={locale}
      canManageRates={canManageRates}
      tab={tab}
      onTab={setTab}
      crews={crews}
      workers={workers}
      rates={rates}
      attendance={attendance}
      pieceEntries={pieceEntries}
      earnings={earnings}
      fromDate={fromDate}
      toDate={toDate}
      onFromDate={setFromDate}
      onToDate={setToDate}
      error={error}
      busy={busy}
      onExportCsv={exportCsv}
      onAddCrew={(body) => void act(() => api.createCrew(farm.id, body, makeIdempotencyKey()))}
      onAddWorker={(body) => void act(() => api.createCrewWorker(farm.id, body, makeIdempotencyKey()))}
      onUpdateWorker={canManageRates ? (workerId, body) => void act(() => api.updateCrewWorker(farm.id, workerId, body)) : undefined}
      onAddRate={(body) => void act(() => api.createCrewPieceRate(farm.id, body, makeIdempotencyKey()))}
      onLogAttendance={(body) => void act(() => api.recordCrewAttendance(farm.id, { ...body, id: makeIdempotencyKey() }, makeIdempotencyKey()))}
      onVoidAttendance={async (row) => {
        if (!(await ask(t(locale, 'crews.confirmVoid')))) return
        void act(() => api.recordCrewAttendance(farm.id, {
          id: makeIdempotencyKey(),
          workerId: row.workerId,
          crewId: row.crewId,
          workDate: row.workDate,
          status: row.status,
          correctsId: row.id,
          voided: true,
        }, makeIdempotencyKey()))
      }}
      onLogPieceEntry={(body) => void act(() => api.recordCrewPieceEntry(farm.id, { ...body, id: makeIdempotencyKey() }, makeIdempotencyKey()))}
      onVoidPieceEntry={async (row) => {
        if (!(await ask(t(locale, 'crews.confirmVoid')))) return
        void act(() => api.recordCrewPieceEntry(farm.id, {
          id: makeIdempotencyKey(),
          workerId: row.workerId,
          crewId: row.crewId,
          workDate: row.workDate,
          taskCode: row.taskCode,
          quantity: row.quantity,
          uomCode: row.uomCode,
          correctsId: row.id,
          voided: true,
        }, makeIdempotencyKey()))
      }}
      zones={zones.filter((z) => z.farmId === farm.id)}
    />
    {tab === 'contractor_jobs' && (
      <div className="mt-4">
        <ContractorJobsSection
          farm={farm}
          zones={zones.filter((z) => z.farmId === farm.id)}
          workers={workers}
          canManageMoney={canManageRates}
          locale={locale}
        />
      </div>
    )}
    {confirmDialog}
    </>
  )
}
