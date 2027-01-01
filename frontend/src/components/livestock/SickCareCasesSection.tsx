import { useEffect, useState, type FormEvent } from 'react'
import { AlertTriangle, ClipboardPlus, Plus, Trash2 } from 'lucide-react'
import { api } from '../../api/client'
import { t, type Locale, type TranslationKey } from '../../i18n'
import { fmtDate } from '../../lib/locale'
import { makeIdempotencyKey } from '../../lib/wizard'
import type {
  AnimalGroup,
  CareCase,
  CareCaseSeverity,
  CareCaseStatus,
  CareChecklistStepInput,
  Farm,
  LivestockAnimal,
} from '../../types/api'
import { PassportButton } from '../AssetPassportDrawer'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, SlideOverDrawer, TableCard } from '../ui'

const severityTone = (s: CareCaseSeverity) =>
  s === 'critical' ? 'CRITICAL' : s === 'moderate' ? 'WARNING' : 'neutral'

const statusTone = (s: CareCaseStatus) =>
  s === 'cleared' ? 'OK' : s === 'deceased' ? 'CRITICAL' : s === 'recovering' ? 'OK' : 'WARNING'

export interface SickCareCasesSectionProps {
  farm: Farm
  locale: Locale
  groups: AnimalGroup[]
  animals: LivestockAnimal[]
  canManage: boolean
  /** Work orders are for supervisors: a vet manages cases without them. */
  canCreateWorkOrder: boolean
  initialCases?: CareCase[]
}

export default function SickCareCasesSection({
  farm,
  locale,
  groups,
  animals,
  canManage,
  canCreateWorkOrder,
  initialCases,
}: SickCareCasesSectionProps) {
  const [cases, setCases] = useState<CareCase[]>(initialCases ?? [])
  const [showAll, setShowAll] = useState(false)
  const [loading, setLoading] = useState(initialCases == null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [revision, setRevision] = useState(0)

  // New Care Case drawer state
  const [newOpen, setNewOpen] = useState(false)
  const [targetType, setTargetType] = useState<'animal' | 'group'>('animal')
  const [animalId, setAnimalId] = useState('')
  const [groupId, setGroupId] = useState('')
  const [conditionName, setConditionName] = useState('')
  const [severity, setSeverity] = useState<CareCaseSeverity>('moderate')
  const [careInstructions, setCareInstructions] = useState('')
  const [isolationRequired, setIsolationRequired] = useState(false)
  const [vetVisitId, setVetVisitId] = useState('')
  const [quarantineHoldId, setQuarantineHoldId] = useState('')
  const [createWo, setCreateWo] = useState(true)
  const [steps, setSteps] = useState<CareChecklistStepInput[]>([{ label: '', required: true, watchOut: '' }])

  // Status update drawer state
  const [editing, setEditing] = useState<CareCase | null>(null)
  const [nextStatus, setNextStatus] = useState<CareCaseStatus>('recovering')
  const [eventNote, setEventNote] = useState('')
  const [updatedInstructions, setUpdatedInstructions] = useState('')

  useEffect(() => {
    if (initialCases != null && revision === 0) return
    let active = true
    setLoading(true)
    setError('')
    api
      .careCases(farm.id, showAll ? {} : { status: 'active,recovering' })
      .then((rows) => {
        if (active) setCases(rows)
      })
      .catch((e: unknown) => {
        if (active) setError(e instanceof Error ? e.message : String(e))
      })
      .finally(() => {
        if (active) setLoading(false)
      })
    return () => {
      active = false
    }
  }, [farm.id, showAll, revision, initialCases])

  const openNew = () => {
    setTargetType(animals.length > 0 ? 'animal' : 'group')
    setAnimalId(animals[0]?.id ?? '')
    setGroupId(groups[0]?.id ?? '')
    setConditionName('')
    setSeverity('moderate')
    setCareInstructions('')
    setIsolationRequired(false)
    setVetVisitId('')
    setQuarantineHoldId('')
    setCreateWo(canCreateWorkOrder)
    setSteps([{ label: '', required: true, watchOut: '' }])
    setError('')
    setNewOpen(true)
  }

  const handleCreate = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true)
    setError('')
    try {
      const checklistItems = createWo
        ? steps
            .filter((s) => s.label.trim().length > 0)
            .map((s) => ({
              label: s.label.trim(),
              required: s.required ?? true,
              watchOut: s.watchOut?.trim() || undefined,
            }))
        : undefined
      await api.createCareCase(
        farm.id,
        {
          animalId: targetType === 'animal' ? animalId || undefined : undefined,
          groupId: targetType === 'group' ? groupId || undefined : undefined,
          conditionName: conditionName.trim(),
          severity,
          careInstructions: careInstructions.trim(),
          isolationRequired,
          vetVisitId: vetVisitId.trim() || undefined,
          quarantineHoldId: quarantineHoldId.trim() || undefined,
          createWorkOrder: createWo,
          checklistItems: checklistItems && checklistItems.length > 0 ? checklistItems : undefined,
        },
        makeIdempotencyKey(),
      )
      setNewOpen(false)
      setRevision((n) => n + 1)
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : String(err))
    } finally {
      setBusy(false)
    }
  }

  const openUpdate = (c: CareCase) => {
    setEditing(c)
    setNextStatus(c.status === 'active' ? 'recovering' : c.status)
    setEventNote('')
    setUpdatedInstructions('')
    setError('')
  }

  const handleEventSubmit = async (e: FormEvent) => {
    e.preventDefault()
    if (!editing) return
    setBusy(true)
    setError('')
    try {
      await api.appendCareCaseEvent(
        farm.id,
        editing.id,
        {
          status: nextStatus,
          note: eventNote.trim() || undefined,
          updatedInstructions: updatedInstructions.trim() || undefined,
        },
        makeIdempotencyKey(),
      )
      setEditing(null)
      setRevision((n) => n + 1)
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : String(err))
    } finally {
      setBusy(false)
    }
  }

  const handleQuickWorkOrder = async (c: CareCase) => {
    setBusy(true)
    setError('')
    try {
      await api.appendCareCaseEvent(
        farm.id,
        c.id,
        { status: c.status, createWorkOrder: true },
        makeIdempotencyKey(),
      )
      setRevision((n) => n + 1)
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : String(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <Card className="mt-4">
      <SectionHeader
        title={t(locale, 'careCases.title')}
        actions={
          <div className="flex flex-wrap items-center gap-2">
            <Button onClick={() => setShowAll((v) => !v)}>
              {showAll ? t(locale, 'careCases.filterActive') : t(locale, 'careCases.filterAll')}
            </Button>
            {canManage && (
              <Button variant="primary" icon={Plus} onClick={openNew}>
                {t(locale, 'careCases.newCase')}
              </Button>
            )}
          </div>
        }
      />
      <p className="muted text-xs mt-0 mb-3">{t(locale, 'careCases.disclaimer')}</p>
      {error && <Notice tone="error">{error}</Notice>}

      {!loading && cases.length === 0 ? (
        <EmptyState>{t(locale, 'careCases.empty')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'careCases.colTarget')}</th>
              <th>{t(locale, 'careCases.colPen')}</th>
              <th>{t(locale, 'careCases.colCondition')}</th>
              <th>{t(locale, 'careCases.colSeverity')}</th>
              <th>{t(locale, 'careCases.colStatus')}</th>
              <th>{t(locale, 'careCases.colSafety')}</th>
              <th>{t(locale, 'careCases.colOpened')}</th>
              <th>{t(locale, 'careCases.colActions')}</th>
            </tr>
          </thead>
          <tbody>
            {cases.map((c) => {
              const targetLabel = c.animalTag ?? c.groupCode ?? c.groupName ?? '—'
              const passportType = c.animalId ? 'animal' : 'herd'
              const passportId = c.animalId ?? c.groupId
              return (
                <tr key={c.id}>
                  <td>
                    <strong className="tabular-nums">{targetLabel}</strong>
                    {c.animalTag && c.groupCode && (
                      <div className="text-xs muted">{c.groupCode}</div>
                    )}
                  </td>
                  <td>{c.penName ?? '—'}</td>
                  <td>
                    <div>{c.conditionName}</div>
                    <div className="text-xs muted max-w-[260px] truncate" title={c.careInstructions}>
                      {c.careInstructions}
                    </div>
                  </td>
                  <td>
                    <Badge tone={severityTone(c.severity)}>
                      {t(locale, `careCases.severity.${c.severity}` as TranslationKey)}
                    </Badge>
                  </td>
                  <td>
                    <Badge tone={statusTone(c.status)}>
                      {t(locale, `careCases.status.${c.status}` as TranslationKey)}
                    </Badge>
                  </td>
                  <td>
                    <div className="flex flex-wrap gap-1">
                      {c.isolationRequired && (
                        <Badge tone="CRITICAL">
                          <AlertTriangle size={11} aria-hidden /> {t(locale, 'careCases.isolation')}
                        </Badge>
                      )}
                      {c.quarantineActive && (
                        <Badge tone="WARNING">{t(locale, 'careCases.quarantine')}</Badge>
                      )}
                      {c.withdrawalUntilDate ? (
                        <Badge tone="WARNING">
                          {t(locale, 'careCases.withdrawalUntil', { date: fmtDate(c.withdrawalUntilDate, locale) })}
                        </Badge>
                      ) : (
                        !c.isolationRequired && !c.quarantineActive && <span className="muted">—</span>
                      )}
                    </div>
                  </td>
                  <td className="tabular-nums">{fmtDate(c.openedOn, locale)}</td>
                  <td>
                    <div className="flex flex-wrap items-center gap-1.5">
                      {passportId && (
                        <PassportButton
                          farmId={farm.id}
                          assetType={passportType}
                          assetId={passportId}
                          locale={locale}
                          className="btn btn-sm"
                        />
                      )}
                      {canManage && (
                        <Button className="btn-sm" disabled={busy} onClick={() => openUpdate(c)}>
                          {t(locale, 'careCases.updateStatus')}
                        </Button>
                      )}
                      {canCreateWorkOrder && !c.workOrderId && (c.status === 'active' || c.status === 'recovering') && (
                        <Button
                          className="btn-sm"
                          icon={ClipboardPlus}
                          disabled={busy}
                          onClick={() => void handleQuickWorkOrder(c)}
                        >
                          {t(locale, 'careCases.createWorkOrder')}
                        </Button>
                      )}
                      {c.workOrderId && c.workOrderStatus && (
                        <Badge tone="neutral">
                          {t(locale, 'careCases.workOrderLinked', { status: c.workOrderStatus })}
                        </Badge>
                      )}
                    </div>
                  </td>
                </tr>
              )
            })}
          </tbody>
        </TableCard>
      )}

      {newOpen && (
      <SlideOverDrawer
        title={t(locale, 'careCases.newCase')}
        onClose={() => setNewOpen(false)}
        closeLabel={t(locale, 'careCases.cancel')}
      >
        <form className="flex flex-col gap-3" onSubmit={(e) => void handleCreate(e)}>
          <p className="muted text-xs m-0">{t(locale, 'careCases.disclaimer')}</p>
          <label className="field">
            <span>{t(locale, 'careCases.targetType')}</span>
            <select value={targetType} onChange={(e) => setTargetType(e.target.value as 'animal' | 'group')}>
              <option value="animal">{t(locale, 'careCases.targetAnimal')}</option>
              <option value="group">{t(locale, 'careCases.targetGroup')}</option>
            </select>
          </label>
          {targetType === 'animal' ? (
            <label className="field">
              <span>{t(locale, 'careCases.animal')}</span>
              <select value={animalId} onChange={(e) => setAnimalId(e.target.value)} required>
                {animals.map((a) => (
                  <option key={a.id} value={a.id}>{a.tag}</option>
                ))}
              </select>
            </label>
          ) : (
            <label className="field">
              <span>{t(locale, 'careCases.group')}</span>
              <select value={groupId} onChange={(e) => setGroupId(e.target.value)} required>
                {groups.map((g) => (
                  <option key={g.id} value={g.id}>{g.code} · {g.name}</option>
                ))}
              </select>
            </label>
          )}
          <label className="field">
            <span>{t(locale, 'careCases.condition')}</span>
            <input
              type="text"
              value={conditionName}
              onChange={(e) => setConditionName(e.target.value)}
              maxLength={200}
              required
            />
          </label>
          <label className="field">
            <span>{t(locale, 'careCases.severity')}</span>
            <select value={severity} onChange={(e) => setSeverity(e.target.value as CareCaseSeverity)}>
              <option value="mild">{t(locale, 'careCases.severity.mild')}</option>
              <option value="moderate">{t(locale, 'careCases.severity.moderate')}</option>
              <option value="critical">{t(locale, 'careCases.severity.critical')}</option>
            </select>
          </label>
          <label className="field">
            <span>{t(locale, 'careCases.instructions')}</span>
            <textarea
              rows={4}
              value={careInstructions}
              onChange={(e) => setCareInstructions(e.target.value)}
              maxLength={4000}
              required
            />
          </label>
          <label className="flex items-center gap-2 text-sm">
            <input
              type="checkbox"
              checked={isolationRequired}
              onChange={(e) => setIsolationRequired(e.target.checked)}
            />
            <span>{t(locale, 'careCases.isolationToggle')}</span>
          </label>
          <label className="field">
            <span>{t(locale, 'careCases.vetVisitId')}</span>
            <input type="text" value={vetVisitId} onChange={(e) => setVetVisitId(e.target.value)} />
          </label>
          <label className="field">
            <span>{t(locale, 'careCases.quarantineHoldId')}</span>
            <input type="text" value={quarantineHoldId} onChange={(e) => setQuarantineHoldId(e.target.value)} />
          </label>
          {canCreateWorkOrder && <label className="flex items-center gap-2 text-sm">
            <input
              type="checkbox"
              checked={createWo}
              onChange={(e) => setCreateWo(e.target.checked)}
            />
            <span>{t(locale, 'careCases.createWoToggle')}</span>
          </label>}
          {createWo && (
            <div className="flex flex-col gap-2 rounded-[10px] border border-line p-3">
              {steps.map((step, idx) => (
                <div key={idx} className="flex flex-col gap-1.5">
                  <div className="flex gap-2">
                    <input
                      type="text"
                      className="flex-1"
                      placeholder={t(locale, 'careCases.checklistStep')}
                      value={step.label}
                      maxLength={200}
                      onChange={(e) => {
                        const next = [...steps]
                        next[idx] = { ...next[idx], label: e.target.value }
                        setSteps(next)
                      }}
                    />
                    {steps.length > 1 && (
                      <Button
                        icon={Trash2}
                        aria-label={t(locale, 'careCases.removeStep')}
                        onClick={() => setSteps(steps.filter((_, i) => i !== idx))}
                      />
                    )}
                  </div>
                  <input
                    type="text"
                    placeholder={t(locale, 'careCases.watchOut')}
                    value={step.watchOut ?? ''}
                    maxLength={200}
                    onChange={(e) => {
                      const next = [...steps]
                      next[idx] = { ...next[idx], watchOut: e.target.value }
                      setSteps(next)
                    }}
                  />
                </div>
              ))}
              <Button
                icon={Plus}
                onClick={() => setSteps([...steps, { label: '', required: true, watchOut: '' }])}
              >
                {t(locale, 'careCases.addStep')}
              </Button>
            </div>
          )}
          <div className="flex justify-end gap-2 mt-2">
            <Button onClick={() => setNewOpen(false)}>{t(locale, 'careCases.cancel')}</Button>
            <Button type="submit" variant="primary" disabled={busy}>
              {busy ? t(locale, 'careCases.saving') : t(locale, 'careCases.save')}
            </Button>
          </div>
        </form>
      </SlideOverDrawer>
      )}

      {editing != null && (
      <SlideOverDrawer
        title={t(locale, 'careCases.updateStatus')}
        onClose={() => setEditing(null)}
        closeLabel={t(locale, 'careCases.cancel')}
      >
        <form className="flex flex-col gap-3" onSubmit={(e) => void handleEventSubmit(e)}>
            <div className="text-sm">
              <strong>{editing.animalTag ?? editing.groupCode ?? '—'}</strong> · {editing.conditionName}
            </div>
            <label className="field">
              <span>{t(locale, 'careCases.colStatus')}</span>
              <select value={nextStatus} onChange={(e) => setNextStatus(e.target.value as CareCaseStatus)}>
                <option value="active">{t(locale, 'careCases.status.active')}</option>
                <option value="recovering">{t(locale, 'careCases.status.recovering')}</option>
                <option value="cleared">{t(locale, 'careCases.status.cleared')}</option>
                <option value="deceased">{t(locale, 'careCases.status.deceased')}</option>
              </select>
            </label>
            <label className="field">
              <span>{t(locale, 'careCases.note')}</span>
              <textarea
                rows={3}
                value={eventNote}
                onChange={(e) => setEventNote(e.target.value)}
                maxLength={2000}
              />
            </label>
            <label className="field">
              <span>{t(locale, 'careCases.updatedInstructions')}</span>
              <textarea
                rows={4}
                value={updatedInstructions}
                onChange={(e) => setUpdatedInstructions(e.target.value)}
                maxLength={4000}
              />
            </label>
            <div className="flex justify-end gap-2 mt-2">
              <Button onClick={() => setEditing(null)}>{t(locale, 'careCases.cancel')}</Button>
              <Button type="submit" variant="primary" disabled={busy}>
                {busy ? t(locale, 'careCases.saving') : t(locale, 'careCases.saveEvent')}
              </Button>
            </div>
          </form>
      </SlideOverDrawer>
      )}
    </Card>
  )
}
