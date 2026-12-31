import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { fmtDate, fmtNum } from '../lib/locale'
import { uploadAttachment } from '../lib/uploadAttachment'
import { makeIdempotencyKey, todayInTimeZone } from '../lib/wizard'
import type {
  ContractorJob,
  ContractorJobDetail,
  ContractorJobStatus,
  ContractorSignOffDecision,
  ContractorTargetType,
  ContractorWorkType,
  CrewWorker,
  Farm,
  WaterUnit,
  ZoneSummary,
} from '../types/api'
import { AttachmentPhoto, Badge, Button, Card, EmptyState, Notice, SectionHeader, TableCard } from './ui'

const WORK_TYPES: ContractorWorkType[] = ['clearing', 'pruning', 'weeding', 'dredging', 'other']
const STATUS_FILTERS: ContractorJobStatus[] = ['open', 'in_progress', 'signed_off', 'cancelled']
const JOB_UOMS = ['ha', 'm2', 'm', 'tree', 'bunch', 'piece'] as const

export interface TargetOption {
  id: string
  label: string
}

function fmtMoney(v: number | null, locale: Locale): string {
  return v === null ? '—' : v.toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB', { minimumFractionDigits: 0, maximumFractionDigits: 2 })
}

export interface ContractorJobsViewProps {
  locale: Locale
  farmId: string
  today: string
  canManageMoney: boolean
  jobs: ContractorJob[]
  selectedDetail: ContractorJobDetail | null
  contractors: CrewWorker[]
  zones: ZoneSummary[]
  blocks: TargetOption[]
  waterUnits: TargetOption[]
  statusFilter: string
  workTypeFilter: string
  onStatusFilter: (v: string) => void
  onWorkTypeFilter: (v: string) => void
  onSelectJob: (jobId: string) => void
  onCreateJob: (body: {
    jobCode: string
    contractorWorkerId: string
    workType: ContractorWorkType
    title: string
    description?: string
    targetType: ContractorTargetType
    blockId?: string
    zoneId?: string
    waterUnitId?: string
    plannedQuantity?: number
    uomCode?: string
    agreedAmountIdr?: number
    startDate: string
    dueDate?: string
  }) => void
  onCancelJob: (jobId: string) => void
  onLogProgress: (jobId: string, body: {
    progressDate: string
    progressPct: number
    completedQuantity?: number
    note: string
  }, file: File | null) => void
  onAttachPhoto: (jobId: string, progressId: string, file: File) => void
  onSignOff: (jobId: string, body: {
    decision: ContractorSignOffDecision
    note: string
    noPhotoReason?: string
  }) => void
  onRecordExpense: (job: ContractorJob, body: {
    expenseDate: string
    amountIdr: number
    receiptRef?: string
    note?: string
  }) => void
  error: string
  busy: boolean
}

/** Pure presentational view exported for SSR tests. */
export function ContractorJobsView({
  locale,
  farmId,
  today,
  canManageMoney,
  jobs,
  selectedDetail,
  contractors,
  zones,
  blocks,
  waterUnits,
  statusFilter,
  workTypeFilter,
  onStatusFilter,
  onWorkTypeFilter,
  onSelectJob,
  onCreateJob,
  onCancelJob,
  onLogProgress,
  onAttachPhoto,
  onSignOff,
  onRecordExpense,
  error,
  busy,
}: ContractorJobsViewProps) {
  const [form, setForm] = useState({
    jobCode: '',
    contractorWorkerId: contractors[0]?.id ?? '',
    workType: 'clearing' as ContractorWorkType,
    title: '',
    description: '',
    targetType: 'farm' as ContractorTargetType,
    blockId: '',
    zoneId: '',
    waterUnitId: '',
    plannedQuantity: '',
    uomCode: 'ha',
    agreedAmountIdr: '',
    startDate: today,
    dueDate: '',
  })
  const [progForm, setProgForm] = useState({
    progressDate: today,
    progressPct: '',
    completedQuantity: '',
    note: '',
  })
  const [progFile, setProgFile] = useState<File | null>(null)
  const [signForm, setSignForm] = useState({
    decision: 'approved' as ContractorSignOffDecision,
    note: '',
    noPhotoReason: '',
  })
  const [expForm, setExpForm] = useState({
    expenseDate: today,
    amountIdr: selectedDetail?.job.agreedAmountIdr != null ? String(selectedDetail.job.agreedAmountIdr) : '',
    receiptRef: '',
    note: '',
  })

  useEffect(() => {
    setExpForm((cur) => ({
      ...cur,
      amountIdr: selectedDetail?.job.agreedAmountIdr != null ? String(selectedDetail.job.agreedAmountIdr) : '',
    }))
  }, [selectedDetail?.job.id, selectedDetail?.job.agreedAmountIdr])

  const activeJob = selectedDetail?.job ?? null
  const jobIsOpen = activeJob !== null && (activeJob.status === 'open' || activeJob.status === 'in_progress')

  const submitJob = (e: FormEvent) => {
    e.preventDefault()
    const workerId = form.contractorWorkerId || contractors[0]?.id
    if (!workerId || !form.jobCode.trim() || !form.title.trim() || !form.startDate) return
    const qty = form.plannedQuantity.trim() ? Number(form.plannedQuantity) : undefined
    const agreed = form.agreedAmountIdr.trim() ? Number(form.agreedAmountIdr) : undefined
    onCreateJob({
      jobCode: form.jobCode.trim(),
      contractorWorkerId: workerId,
      workType: form.workType,
      title: form.title.trim(),
      description: form.description.trim() || undefined,
      targetType: form.targetType,
      blockId: form.targetType === 'block' ? form.blockId || undefined : undefined,
      zoneId: form.targetType === 'zone' ? form.zoneId || undefined : undefined,
      waterUnitId: form.targetType === 'water_unit' ? form.waterUnitId || undefined : undefined,
      plannedQuantity: qty !== undefined && Number.isFinite(qty) ? qty : undefined,
      uomCode: qty !== undefined && Number.isFinite(qty) ? form.uomCode : undefined,
      agreedAmountIdr: canManageMoney && agreed !== undefined && Number.isFinite(agreed) ? agreed : undefined,
      startDate: form.startDate,
      dueDate: form.dueDate || undefined,
    })
    setForm((cur) => ({ ...cur, jobCode: '', title: '', description: '', plannedQuantity: '', agreedAmountIdr: '', dueDate: '' }))
  }

  const submitProgress = (e: FormEvent) => {
    e.preventDefault()
    if (!activeJob) return
    const pct = Number(progForm.progressPct)
    if (!Number.isFinite(pct) || pct < 0 || pct > 100 || !progForm.note.trim()) return
    const completed = progForm.completedQuantity.trim() ? Number(progForm.completedQuantity) : undefined
    onLogProgress(activeJob.id, {
      progressDate: progForm.progressDate,
      progressPct: pct,
      completedQuantity: completed !== undefined && Number.isFinite(completed) ? completed : undefined,
      note: progForm.note.trim(),
    }, progFile)
    setProgForm((cur) => ({ ...cur, progressPct: '', completedQuantity: '', note: '' }))
    setProgFile(null)
  }

  const submitSignOff = (e: FormEvent) => {
    e.preventDefault()
    if (!activeJob || !signForm.note.trim()) return
    if (signForm.decision === 'approved' && activeJob.photoCount === 0 && !signForm.noPhotoReason.trim()) return
    onSignOff(activeJob.id, {
      decision: signForm.decision,
      note: signForm.note.trim(),
      noPhotoReason: signForm.decision === 'approved' && signForm.noPhotoReason.trim() ? signForm.noPhotoReason.trim() : undefined,
    })
    setSignForm((cur) => ({ ...cur, note: '', noPhotoReason: '' }))
  }

  const submitExpense = (e: FormEvent) => {
    e.preventDefault()
    if (!activeJob) return
    const amount = Number(expForm.amountIdr)
    if (!Number.isFinite(amount) || amount < 0) return
    onRecordExpense(activeJob, {
      expenseDate: expForm.expenseDate,
      amountIdr: amount,
      receiptRef: expForm.receiptRef.trim() || undefined,
      note: expForm.note.trim() || undefined,
    })
    setExpForm((cur) => ({ ...cur, receiptRef: '', note: '' }))
  }

  return (
    <div className="space-y-4">
      <Notice tone="warn">{t(locale, 'crews.jobs.disclaimer')}</Notice>
      {error && <Notice tone="error">{error}</Notice>}

      <Card>
        <SectionHeader title={t(locale, 'crews.jobs.newJob')} />
        {contractors.length === 0 ? (
          <EmptyState>{t(locale, 'crews.jobs.noContractors')}</EmptyState>
        ) : (
          <form className="form-grid" onSubmit={submitJob}>
            <label>
              {t(locale, 'crews.jobs.code')}
              <input required maxLength={40} value={form.jobCode} onChange={(e) => setForm((v) => ({ ...v, jobCode: e.target.value }))} />
            </label>
            <label>
              {t(locale, 'crews.jobs.contractor')}
              <select value={form.contractorWorkerId || contractors[0]?.id || ''} onChange={(e) => setForm((v) => ({ ...v, contractorWorkerId: e.target.value }))}>
                {contractors.map((w) => (
                  <option key={w.id} value={w.id}>
                    {w.code} · {w.name}{w.contractorCompany ? ` (${w.contractorCompany})` : ''}
                  </option>
                ))}
              </select>
            </label>
            <label>
              {t(locale, 'crews.jobs.workType')}
              <select value={form.workType} onChange={(e) => setForm((v) => ({ ...v, workType: e.target.value as ContractorWorkType }))}>
                {WORK_TYPES.map((wt) => (
                  <option key={wt} value={wt}>{t(locale, `crews.jobs.workTypeValue.${wt}`)}</option>
                ))}
              </select>
            </label>
            <label>
              {t(locale, 'crews.jobs.title')}
              <input required maxLength={160} value={form.title} onChange={(e) => setForm((v) => ({ ...v, title: e.target.value }))} />
            </label>
            <label>
              {t(locale, 'crews.jobs.targetType')}
              <select value={form.targetType} onChange={(e) => setForm((v) => ({ ...v, targetType: e.target.value as ContractorTargetType }))}>
                <option value="farm">{t(locale, 'crews.jobs.target.farm')}</option>
                {blocks.length > 0 && <option value="block">{t(locale, 'crews.jobs.target.block')}</option>}
                {zones.length > 0 && <option value="zone">{t(locale, 'crews.jobs.target.zone')}</option>}
                {waterUnits.length > 0 && <option value="water_unit">{t(locale, 'crews.jobs.target.water_unit')}</option>}
              </select>
            </label>
            {form.targetType === 'block' && (
              <label>
                {t(locale, 'crews.jobs.target')}
                <select required value={form.blockId} onChange={(e) => setForm((v) => ({ ...v, blockId: e.target.value }))}>
                  <option value="">—</option>
                  {blocks.map((b) => <option key={b.id} value={b.id}>{b.label}</option>)}
                </select>
              </label>
            )}
            {form.targetType === 'zone' && (
              <label>
                {t(locale, 'crews.jobs.target')}
                <select required value={form.zoneId} onChange={(e) => setForm((v) => ({ ...v, zoneId: e.target.value }))}>
                  <option value="">—</option>
                  {zones.map((z) => <option key={z.id} value={z.id}>{z.code} · {z.name}</option>)}
                </select>
              </label>
            )}
            {form.targetType === 'water_unit' && (
              <label>
                {t(locale, 'crews.jobs.target')}
                <select required value={form.waterUnitId} onChange={(e) => setForm((v) => ({ ...v, waterUnitId: e.target.value }))}>
                  <option value="">—</option>
                  {waterUnits.map((u) => <option key={u.id} value={u.id}>{u.label}</option>)}
                </select>
              </label>
            )}
            <label>
              {t(locale, 'crews.jobs.plannedQty')}
              <input type="number" min="0.001" step="any" value={form.plannedQuantity} onChange={(e) => setForm((v) => ({ ...v, plannedQuantity: e.target.value }))} />
            </label>
            <label>
              {t(locale, 'crews.jobs.uom')}
              <select value={form.uomCode} onChange={(e) => setForm((v) => ({ ...v, uomCode: e.target.value }))}>
                {JOB_UOMS.map((u) => <option key={u} value={u}>{u}</option>)}
              </select>
            </label>
            {canManageMoney && (
              <label>
                {t(locale, 'crews.jobs.agreedAmount')}
                <input type="number" min="0" step="any" value={form.agreedAmountIdr} onChange={(e) => setForm((v) => ({ ...v, agreedAmountIdr: e.target.value }))} />
              </label>
            )}
            <label>
              {t(locale, 'crews.jobs.startDate')}
              <input type="date" required value={form.startDate} onChange={(e) => setForm((v) => ({ ...v, startDate: e.target.value }))} />
            </label>
            <label>
              {t(locale, 'crews.jobs.dueDate')}
              <input type="date" value={form.dueDate} onChange={(e) => setForm((v) => ({ ...v, dueDate: e.target.value }))} />
            </label>
            <label className="form-span">
              {t(locale, 'crews.jobs.description')}
              <textarea maxLength={2000} value={form.description} onChange={(e) => setForm((v) => ({ ...v, description: e.target.value }))} />
            </label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'crews.jobs.addJob')}</Button>
          </form>
        )}
      </Card>

      <div className="filter-row">
        <label>
          {t(locale, 'crews.jobs.filterStatus')}
          <select value={statusFilter} onChange={(e) => onStatusFilter(e.target.value)}>
            <option value="">{t(locale, 'alerts.allStatuses')}</option>
            {STATUS_FILTERS.map((s) => <option key={s} value={s}>{t(locale, `crews.jobs.status.${s}`)}</option>)}
          </select>
        </label>
        <label>
          {t(locale, 'crews.jobs.workType')}
          <select value={workTypeFilter} onChange={(e) => onWorkTypeFilter(e.target.value)}>
            <option value="">{t(locale, 'alerts.allStatuses')}</option>
            {WORK_TYPES.map((wt) => <option key={wt} value={wt}>{t(locale, `crews.jobs.workTypeValue.${wt}`)}</option>)}
          </select>
        </label>
      </div>

      {jobs.length === 0 ? (
        <EmptyState>{t(locale, 'crews.jobs.empty')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'crews.jobs.code')}</th>
              <th>{t(locale, 'crews.jobs.contractor')}</th>
              <th>{t(locale, 'crews.jobs.workType')}</th>
              <th>{t(locale, 'crews.jobs.target')}</th>
              <th>{t(locale, 'crews.jobs.progress')}</th>
              <th>{t(locale, 'crews.jobs.photos')}</th>
              <th>{t(locale, 'crews.jobs.filterStatus')}</th>
              {canManageMoney && <th>{t(locale, 'crews.jobs.agreedAmount')}</th>}
              {canManageMoney && <th>{t(locale, 'crews.jobs.expense')}</th>}
              <th />
            </tr>
          </thead>
          <tbody>
            {jobs.map((job) => (
              <tr key={job.id}>
                <td>
                  <strong>{job.jobCode}</strong>
                  <div className="muted">{job.title}</div>
                </td>
                <td>
                  {job.contractorName}
                  {job.contractorCompany && <div className="muted">{job.contractorCompany}</div>}
                </td>
                <td><Badge tone="flag">{t(locale, `crews.jobs.workTypeValue.${job.workType}`)}</Badge></td>
                <td>{job.targetLabel}</td>
                <td>{job.latestProgressPct !== null ? `${fmtNum(job.latestProgressPct, locale)}%` : '—'}</td>
                <td>{job.photoCount}</td>
                <td><Badge tone={job.status === 'signed_off' ? 'OK' : job.status === 'cancelled' ? 'STRESS' : 'flag'}>{t(locale, `crews.jobs.status.${job.status}`)}</Badge></td>
                {canManageMoney && <td>{fmtMoney(job.agreedAmountIdr, locale)}</td>}
                {canManageMoney && (
                  <td>
                    {job.expenseId
                      ? <Badge tone="OK">{t(locale, 'crews.jobs.expenseBooked')}</Badge>
                      : job.status === 'signed_off'
                        ? <Badge tone="flag">{t(locale, 'crews.jobs.expensePending')}</Badge>
                        : '—'}
                  </td>
                )}
                <td className="table-actions">
                  <Button onClick={() => onSelectJob(job.id)}>{t(locale, 'crews.jobs.view')}</Button>
                </td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}

      {selectedDetail && activeJob && (
        <Card className="space-y-4">
          <SectionHeader
            title={`${activeJob.jobCode} · ${activeJob.title}`}
            description={`${activeJob.contractorName}${activeJob.contractorCompany ? ` (${activeJob.contractorCompany})` : ''} · ${activeJob.targetLabel} · ${fmtDate(activeJob.startDate, locale)}`}
            actions={
              <div className="flex flex-wrap items-center gap-2">
                <Badge tone={activeJob.status === 'signed_off' ? 'OK' : activeJob.status === 'cancelled' ? 'STRESS' : 'flag'}>
                  {t(locale, `crews.jobs.status.${activeJob.status}`)}
                </Badge>
                {jobIsOpen && (
                  <Button disabled={busy} onClick={() => onCancelJob(activeJob.id)}>{t(locale, 'crews.jobs.cancelJob')}</Button>
                )}
              </div>
            }
          />

          {activeJob.description && <p className="muted">{activeJob.description}</p>}

          {jobIsOpen && (
            <form className="form-grid" onSubmit={submitProgress}>
              <label>
                {t(locale, 'crews.jobs.progressDate')}
                <input type="date" required value={progForm.progressDate} onChange={(e) => setProgForm((v) => ({ ...v, progressDate: e.target.value }))} />
              </label>
              <label>
                {t(locale, 'crews.jobs.progressPct')}
                <input type="number" min="0" max="100" step="any" required value={progForm.progressPct} onChange={(e) => setProgForm((v) => ({ ...v, progressPct: e.target.value }))} />
              </label>
              <label>
                {t(locale, 'crews.jobs.completedQty')}
                <input type="number" min="0" step="any" value={progForm.completedQuantity} onChange={(e) => setProgForm((v) => ({ ...v, completedQuantity: e.target.value }))} />
              </label>
              <label>
                {t(locale, 'crews.jobs.photoInput')}
                <input type="file" accept="image/jpeg,image/png" onChange={(e) => setProgFile(e.target.files?.[0] ?? null)} />
              </label>
              <label className="form-span">
                {t(locale, 'crews.jobs.note')}
                <textarea required maxLength={1000} value={progForm.note} onChange={(e) => setProgForm((v) => ({ ...v, note: e.target.value }))} />
              </label>
              <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'crews.jobs.logProgress')}</Button>
            </form>
          )}

          <div className="space-y-2">
            <h4>{t(locale, 'crews.jobs.progressHistory')}</h4>
            {selectedDetail.progress.length === 0 ? (
              <EmptyState>{t(locale, 'crews.jobs.noProgress')}</EmptyState>
            ) : (
              selectedDetail.progress.map((entry) => (
                <div key={entry.id} className="rounded-[10px] border border-line p-3 space-y-2">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <strong>{fmtDate(entry.progressDate, locale)} · {fmtNum(entry.progressPct, locale)}%</strong>
                    <span className="muted">
                      {entry.completedQuantity !== null ? `${fmtNum(entry.completedQuantity, locale)} ${activeJob.uomCode ?? ''}` : '—'}
                    </span>
                  </div>
                  <p>{entry.note}</p>
                  {entry.attachments.length > 0 && (
                    <div className="report-photos">
                      {entry.attachments.map((file) => (
                        <AttachmentPhoto key={file.id} farmId={farmId} file={file} locale={locale} />
                      ))}
                    </div>
                  )}
                  {jobIsOpen && entry.attachments.length < 5 && (
                    <label className="inline-flex items-center gap-2 text-xs">
                      <span>{t(locale, 'crews.jobs.addPhoto')}</span>
                      <input
                        type="file"
                        accept="image/jpeg,image/png"
                        disabled={busy}
                        onChange={(e) => {
                          const file = e.target.files?.[0]
                          if (file) onAttachPhoto(activeJob.id, entry.id, file)
                          e.target.value = ''
                        }}
                      />
                    </label>
                  )}
                </div>
              ))
            )}
          </div>

          {jobIsOpen && (
            <form className="form-grid" onSubmit={submitSignOff}>
              <label>
                {t(locale, 'crews.jobs.decision')}
                <select value={signForm.decision} onChange={(e) => setSignForm((v) => ({ ...v, decision: e.target.value as ContractorSignOffDecision }))}>
                  <option value="approved">{t(locale, 'crews.jobs.decisionValue.approved')}</option>
                  <option value="rejected">{t(locale, 'crews.jobs.decisionValue.rejected')}</option>
                </select>
              </label>
              {signForm.decision === 'approved' && activeJob.photoCount === 0 && (
                <label>
                  {t(locale, 'crews.jobs.noPhotoReason')}
                  <input required maxLength={500} value={signForm.noPhotoReason} onChange={(e) => setSignForm((v) => ({ ...v, noPhotoReason: e.target.value }))} />
                </label>
              )}
              <label className="form-span">
                {t(locale, 'crews.jobs.signOffNote')}
                <textarea required maxLength={1000} value={signForm.note} onChange={(e) => setSignForm((v) => ({ ...v, note: e.target.value }))} />
              </label>
              <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'crews.jobs.submitSignOff')}</Button>
            </form>
          )}

          {selectedDetail.signOffs.length > 0 && (
            <div className="space-y-2">
              <h4>{t(locale, 'crews.jobs.signOffHistory')}</h4>
              {selectedDetail.signOffs.map((s) => (
                <div key={s.id} className="rounded-[10px] border border-line p-3 space-y-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <Badge tone={s.decision === 'approved' ? 'OK' : 'STRESS'}>
                      {t(locale, `crews.jobs.decisionValue.${s.decision}`)}
                    </Badge>
                    <span className="muted">{fmtDate(s.decidedAt, locale)}</span>
                    <span className="muted">{t(locale, 'crews.jobs.photoCountLabel', { count: s.photoCount })}</span>
                  </div>
                  <p>{s.note}</p>
                  {s.noPhotoReason && <p className="muted">{t(locale, 'crews.jobs.noPhotoReasonLabel', { reason: s.noPhotoReason })}</p>}
                  {s.selfSigned && <Notice tone="warn">{t(locale, 'crews.jobs.selfSigned')}</Notice>}
                </div>
              ))}
            </div>
          )}

          {canManageMoney && activeJob.status === 'signed_off' && (
            activeJob.expenseId ? (
              <Notice tone="warn">
                {t(locale, 'crews.jobs.expenseRecordedDetail', {
                  amount: fmtMoney(activeJob.expenseAmountIdr, locale),
                  ref: activeJob.expenseReceiptRef ?? '—',
                })}
              </Notice>
            ) : (
              <form className="form-grid" onSubmit={submitExpense}>
                <label>
                  {t(locale, 'fin.date')}
                  <input type="date" required value={expForm.expenseDate} onChange={(e) => setExpForm((v) => ({ ...v, expenseDate: e.target.value }))} />
                </label>
                <label>
                  {t(locale, 'fin.amountIdr')}
                  <input type="number" min="0" step="any" required value={expForm.amountIdr} onChange={(e) => setExpForm((v) => ({ ...v, amountIdr: e.target.value }))} />
                </label>
                <label>
                  {t(locale, 'fin.receiptRef')}
                  <input maxLength={80} value={expForm.receiptRef} onChange={(e) => setExpForm((v) => ({ ...v, receiptRef: e.target.value }))} />
                </label>
                <label className="form-span">
                  {t(locale, 'crews.jobs.note')}
                  <input maxLength={1000} value={expForm.note} onChange={(e) => setExpForm((v) => ({ ...v, note: e.target.value }))} />
                </label>
                <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'crews.jobs.recordExpense')}</Button>
              </form>
            )
          )}
        </Card>
      )}
    </div>
  )
}

export default function ContractorJobsSection({
  farm,
  zones,
  workers,
  canManageMoney,
  locale,
}: {
  farm: Farm
  zones: ZoneSummary[]
  workers: CrewWorker[]
  canManageMoney: boolean
  locale: Locale
}) {
  const today = todayInTimeZone(farm.timezone)
  const contractors = workers.filter((w) => w.workerKind === 'contractor' && w.active)
  const [jobs, setJobs] = useState<ContractorJob[]>([])
  const [selectedId, setSelectedId] = useState<string | null>(null)
  const [selectedDetail, setSelectedDetail] = useState<ContractorJobDetail | null>(null)
  const [blocks, setBlocks] = useState<TargetOption[]>([])
  const [waterUnits, setWaterUnits] = useState<TargetOption[]>([])
  const [statusFilter, setStatusFilter] = useState('')
  const [workTypeFilter, setWorkTypeFilter] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  const loadJobs = useCallback(async () => {
    try {
      const list = await api.contractorJobs(farm.id, {
        status: statusFilter || undefined,
        workType: workTypeFilter || undefined,
      })
      setJobs(list)
      setError('')
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err))
    }
  }, [farm.id, statusFilter, workTypeFilter])

  const loadDetail = useCallback(async (jobId: string) => {
    try {
      setSelectedDetail(await api.contractorJob(farm.id, jobId))
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err))
    }
  }, [farm.id])

  useEffect(() => {
    void loadJobs()
  }, [loadJobs])

  useEffect(() => {
    if (selectedId) void loadDetail(selectedId)
  }, [selectedId, loadDetail])

  useEffect(() => {
    let active = true
    api.palmBlocks(farm.id)
      .then((rows) => {
        if (active) setBlocks(rows.map((b) => ({ id: b.id, label: `${b.code} · ${b.name}` })))
      })
      .catch(() => { /* optional target list when module disabled */ })
    api.waterUnits(farm.id)
      .then((rows: WaterUnit[]) => {
        if (active) setWaterUnits(rows.map((u) => ({ id: u.id, label: `${u.code} · ${u.name}` })))
      })
      .catch(() => { /* optional target list when module disabled */ })
    return () => { active = false }
  }, [farm.id])

  const run = async (fn: () => Promise<void>) => {
    setBusy(true)
    setError('')
    try {
      await fn()
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <ContractorJobsView
      locale={locale}
      farmId={farm.id}
      today={today}
      canManageMoney={canManageMoney}
      jobs={jobs}
      selectedDetail={selectedDetail}
      contractors={contractors}
      zones={zones}
      blocks={blocks}
      waterUnits={waterUnits}
      statusFilter={statusFilter}
      workTypeFilter={workTypeFilter}
      onStatusFilter={setStatusFilter}
      onWorkTypeFilter={setWorkTypeFilter}
      onSelectJob={(jobId) => setSelectedId(jobId)}
      onCreateJob={(body) => void run(async () => {
        const res = await api.createContractorJob(farm.id, body, makeIdempotencyKey())
        await loadJobs()
        setSelectedId(res.id)
      })}
      onCancelJob={(jobId) => void run(async () => {
        await api.updateContractorJob(farm.id, jobId, { status: 'cancelled' })
        await loadJobs()
        await loadDetail(jobId)
      })}
      onLogProgress={(jobId, body, file) => void run(async () => {
        const progressId = makeIdempotencyKey()
        await api.recordContractorProgress(farm.id, jobId, { ...body, id: progressId }, makeIdempotencyKey())
        if (file) {
          await uploadAttachment(farm.id, 'contractor_progress', progressId, file)
        }
        await loadJobs()
        await loadDetail(jobId)
      })}
      onAttachPhoto={(jobId, progressId, file) => void run(async () => {
        await uploadAttachment(farm.id, 'contractor_progress', progressId, file)
        await loadJobs()
        await loadDetail(jobId)
      })}
      onSignOff={(jobId, body) => void run(async () => {
        await api.signOffContractorJob(farm.id, jobId, body, makeIdempotencyKey())
        await loadJobs()
        await loadDetail(jobId)
      })}
      onRecordExpense={(job, body) => void run(async () => {
        await api.createExpense(farm.id, {
          expenseDate: body.expenseDate,
          category: 'labour',
          targetType: job.targetType === 'block' ? 'block' : job.targetType === 'zone' ? 'zone' : 'farm',
          blockId: job.targetType === 'block' ? job.blockId : null,
          zoneId: job.targetType === 'zone' ? job.zoneId : null,
          description: `${job.jobCode}: ${job.title}`,
          vendorName: job.contractorCompany ?? job.contractorName,
          amountIdr: body.amountIdr,
          receiptRef: body.receiptRef ?? null,
          note: body.note ?? null,
          contractorJobId: job.id,
        }, makeIdempotencyKey())
        await loadJobs()
        await loadDetail(job.id)
      })}
      error={error}
      busy={busy}
    />
  )
}
