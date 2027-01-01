import { useEffect, useMemo, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { atLeast } from '../lib/roles'
import { loadLocale, t, type Locale } from '../i18n'
import type {
  AnimalGroup, Equipment, EquipmentLog, Farm, FieldReport, InvItem, Member, Pen, QuarantineHold, ReportTemplate,
  RotationCheck, WorkOrder, ZoneSummary,
} from '../types/api'
import { fmtDate, fmtNum } from '../lib/locale'
import { formatEnumLabel } from '../lib/format'
import CrewsPanel from './CrewsPanel'
import DrillReadinessPanel from './DrillReadiness'
import FlockPlacementForm from './livestock/FlockPlacementForm'
import { Badge, Button, Card, EmptyState, Notice, PageHeader, Pagination, SectionHeader, TableCard, useConfirm } from './ui'
import { AddPhotoButton, LossStatusBadge } from './LossPhoto'
import { useToast } from './ui/Toast'
import { newKey } from '../lib/idempotency'
import EquipmentCostSection from './EquipmentCostSection'
import BackupPowerPanel from './BackupPowerPanel'

const failure = (e: unknown) => e instanceof Error ? e.message : String(e)
const now = () => new Date().toISOString()

type WorkTab = 'orders' | 'crews' | 'readiness' | 'equipment' | 'backupPower' | 'livestock'

export function WorkPage({ farm, zones, locale }: { farm: Farm; zones: ZoneSummary[]; locale: Locale }) {
  const [ask, dialog] = useConfirm(locale)
  const toast = useToast()
  const [tab, setTab] = useState<WorkTab>('orders')
  const [orders, setOrders] = useState<WorkOrder[]>([])
  const [members, setMembers] = useState<Member[]>([])
  const [equipment, setEquipment] = useState<Equipment[]>([])
  const [pens, setPens] = useState<Pen[]>([])
  const [groups, setGroups] = useState<AnimalGroup[]>([])
  const [vetItems, setVetItems] = useState<InvItem[]>([])
  const [herdRotationCheck, setHerdRotationCheck] = useState<RotationCheck | null>(null)
  const [events, setEvents] = useState<Record<string, import('../types/api').LivestockEvent[]>>({})
  const [holds, setHolds] = useState<Record<string, QuarantineHold[]>>({})
  const [selectedEquipment, setSelectedEquipment] = useState('')
  const [logs, setLogs] = useState<EquipmentLog[]>([])
  const [selectedGroup, setSelectedGroup] = useState('')
  const [query, setQuery] = useState('')
  const [status, setStatus] = useState('')
  const [page, setPage] = useState(1)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [revision, setRevision] = useState(0)
  const [values, setValues] = useState<Record<string, string>>({})
  const canManage = atLeast(farm.role, 'supervisor')

  useEffect(() => {
    let current = true
    setError('')
    Promise.all([
      api.workOrders(farm.id), api.members(farm.id), api.equipment(farm.id), api.pens(farm.id), api.animalGroups(farm.id),
    ]).then(([work, crew, machines, animalPens, herds]) => {
      if (!current) return
      setOrders(work); setMembers(crew); setEquipment(machines); setPens(animalPens); setGroups(herds)
      setSelectedEquipment((id) => id || machines[0]?.id || '')
      setSelectedGroup((id) => id || herds[0]?.id || '')
    }).catch((e: unknown) => { if (current) setError(failure(e)) })
    api.invItems(farm.id)
      .then((rows) => { if (current) setVetItems(rows.filter((i) => i.category === 'veterinary')) })
      .catch(() => { if (current) setVetItems([]) })
    return () => { current = false }
  }, [farm.id, revision])

  useEffect(() => {
    let current = true
    const chosen = vetItems.find((i) => i.id === values.eventItemId)
    if (!selectedGroup || (values.eventType ?? '') !== 'treatment' || !chosen?.modeOfActionGroup) {
      setHerdRotationCheck(null)
      return
    }
    api.checkHerdRotation(farm.id, selectedGroup, chosen.modeOfActionGroup)
      .then((res) => { if (current) setHerdRotationCheck(res) })
      .catch(() => { if (current) setHerdRotationCheck(null) })
    return () => { current = false }
  }, [farm.id, selectedGroup, values.eventType, values.eventItemId, vetItems])

  useEffect(() => {
    if (!selectedEquipment) { setLogs([]); return }
    let current = true
    api.equipmentLogs(farm.id, selectedEquipment).then((rows) => { if (current) setLogs(rows) })
      .catch((e: unknown) => { if (current) setError(failure(e)) })
    return () => { current = false }
  }, [farm.id, selectedEquipment, revision])

  useEffect(() => {
    if (!selectedGroup) return
    let current = true
    Promise.all([api.groupEvents(farm.id, selectedGroup), api.groupHolds(farm.id, selectedGroup)])
      .then(([groupEvents, groupHolds]) => {
        if (current) { setEvents((old) => ({ ...old, [selectedGroup]: groupEvents })); setHolds((old) => ({ ...old, [selectedGroup]: groupHolds })) }
      }).catch((e: unknown) => { if (current) setError(failure(e)) })
    return () => { current = false }
  }, [farm.id, selectedGroup, revision])

  const action = async (run: () => Promise<unknown>, showSaved = false) => {
    if (busy) return
    setBusy(true); setError('')
    try {
      await run()
      setRevision((n) => n + 1)
      if (showSaved) toast.success(t(locale, 'form.saved'))
    } catch (e) { setError(failure(e)) } finally { setBusy(false) }
  }

  const createOrder = async (e: FormEvent) => {
    e.preventDefault()
    await action(async () => {
      await api.createWorkOrder(farm.id, {
        zoneId: values.zoneId || null, title: values.title.trim(), description: values.description.trim() || null,
        priority: values.priority || 'normal', assignedTo: values.assignedTo || null,
        dueDate: values.dueDate || null, checklist: [],
      })
      setValues({})
    })
  }

  const filteredOrders = useMemo(() => orders.filter((order) =>
    (!status || order.status === status) &&
    (!query.trim() || `${order.title} ${order.description ?? ''} ${order.targetName ?? ''}`.toLowerCase().includes(query.trim().toLowerCase())),
  ), [orders, status, query])
  const pages = Math.max(1, Math.ceil(filteredOrders.length / 20))
  useEffect(() => setPage(1), [status, query])
  const visibleOrders = filteredOrders.slice((page - 1) * 20, page * 20)
  const memberName = (id: string | null) => members.find((member) => member.userId === id)?.displayName ?? id ?? t(locale, 'work.unassigned')
  const selectedHerd = groups.find((group) => group.id === selectedGroup)

  return (
    <section className="page">
      <PageHeader title={t(locale, 'work.heading')} />
      {error && <Notice tone="error">{error}</Notice>}
      <div className="segmented mb-4" role="group" aria-label={t(locale, 'work.heading')}>
        {(['orders', ...(canManage ? ['crews' as const, 'readiness' as const] : []), 'equipment', 'backupPower', 'livestock'] as const).map((value) => (
          <button key={value} type="button" className={tab === value ? 'on' : ''} aria-pressed={tab === value}
            onClick={() => setTab(value)}>
            {t(locale, value === 'orders' ? 'work.orders' : value === 'crews' ? 'work.crews' : value === 'readiness' ? 'work.readiness' : value === 'equipment' ? 'work.equipment' : value === 'backupPower' ? 'work.backupPower' : 'nav.livestock')}
          </button>
        ))}
      </div>

      {tab === 'crews' && canManage && <CrewsPanel farm={farm} zones={zones} locale={locale} />}
      {tab === 'readiness' && canManage && <DrillReadinessPanel farmId={farm.id} locale={locale} />}

      {tab === 'orders' && <>
        {canManage && <Card>
          <SectionHeader title={t(locale, 'work.newOrder')} />
          <form className="form-grid" onSubmit={(e) => void createOrder(e)}>
            <label>{t(locale, 'work.title')}<input required maxLength={200} value={values.title ?? ''} onChange={(e) => setValues((v) => ({ ...v, title: e.target.value }))} /></label>
            <label>{t(locale, 'work.zone')}<select value={values.zoneId ?? ''} onChange={(e) => setValues((v) => ({ ...v, zoneId: e.target.value }))}>
              <option value="">{t(locale, 'common.none')}</option>
              {zones.filter((zone) => zone.farmId === farm.id).map((zone) => <option key={zone.id} value={zone.id}>{zone.code} · {zone.name}</option>)}
            </select></label>
            <label>{t(locale, 'work.priority')}<select value={values.priority ?? 'normal'} onChange={(e) => setValues((v) => ({ ...v, priority: e.target.value }))}>
              {['low', 'normal', 'high'].map((level) => <option key={level} value={level}>{t(locale, `work.priorityValue.${level}`)}</option>)}
            </select></label>
            <label>{t(locale, 'work.assignee')}<select value={values.assignedTo ?? ''} onChange={(e) => setValues((v) => ({ ...v, assignedTo: e.target.value }))}>
              <option value="">{t(locale, 'work.unassigned')}</option>
              {members.map((member) => <option key={member.userId} value={member.userId}>{member.displayName ?? member.userId}</option>)}
            </select></label>
            <label>{t(locale, 'work.dueDate')}<input type="date" value={values.dueDate ?? ''} onChange={(e) => setValues((v) => ({ ...v, dueDate: e.target.value }))} /></label>
            <label className="form-span">{t(locale, 'work.description')}<textarea maxLength={2000} value={values.description ?? ''} onChange={(e) => setValues((v) => ({ ...v, description: e.target.value }))} /></label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>
        </Card>}
        <div className="filter-row my-3">
          <input type="search" aria-label={t(locale, 'ui.search')} value={query} onChange={(e) => setQuery(e.target.value)} />
          <label>{t(locale, 'alerts.filterStatus')}<select value={status} onChange={(e) => setStatus(e.target.value)}>
            <option value="">{t(locale, 'alerts.allStatuses')}</option>
            {['assigned', 'in_progress', 'completed', 'cancelled'].map((value) => <option key={value} value={value}>{t(locale, `work.status.${value}`)}</option>)}
          </select></label>
        </div>
        {visibleOrders.length === 0 ? <EmptyState>{t(locale, 'work.noOrders')}</EmptyState> : (
          <TableCard><thead><tr><th>{t(locale, 'work.title')}</th><th>{t(locale, 'work.zone')}</th><th>{t(locale, 'work.priority')}</th><th>{t(locale, 'work.assignee')}</th><th>{t(locale, 'work.dueDate')}</th><th>{t(locale, 'alerts.filterStatus')}</th><th /></tr></thead>
            <tbody>{visibleOrders.map((order) => <tr key={order.id} id={`record-${order.id}`}>
              <td><strong>{order.title}</strong>{order.description && <div className="muted">{order.description}</div>}</td>
              <td>{order.targetName ?? order.zoneId ?? '—'}</td><td>{t(locale, `work.priorityValue.${order.priority}`)}</td><td>{memberName(order.assignedTo)}</td>
              <td>{order.dueDate ? fmtDate(order.dueDate, locale) : '—'}</td><td>
                <Badge tone={order.status}>{t(locale, `work.status.${order.status}`)}</Badge>
                {order.delayReason === 'rain_delayed' && (
                  <div className="mt-1">
                    <Badge tone="warn">
                      {t(locale, 'work.rainDelayedTag', {
                        rain: order.delayRainfallMm != null ? `${fmtNum(order.delayRainfallMm, locale, 1)} mm` : '—',
                      })}
                    </Badge>
                  </div>
                )}
              </td>
              <td className="table-actions">
                {order.status === 'assigned' && <Button disabled={busy} onClick={() => void action(() => api.beginWorkOrder(farm.id, order.id, now()))}>{t(locale, 'work.begin')}</Button>}
                {order.status === 'in_progress' && <Button disabled={busy} onClick={() => void action(() => api.completeWorkOrder(farm.id, order.id, now(), values.completionNote))}>{t(locale, 'work.complete')}</Button>}
                {['assigned', 'in_progress'].includes(order.status) && order.delayReason !== 'rain_delayed' &&
                  <Button disabled={busy} onClick={() => void action(() => api.markWorkOrderRainDelayed(farm.id, order.id, now()), true)}>{t(locale, 'work.rainDelay')}</Button>}
                {canManage && ['assigned', 'in_progress'].includes(order.status) &&
                  <Button disabled={busy} onClick={async () => {
                    if (await ask(t(locale, 'work.confirmCancel'))) {
                      void action(() => api.cancelWorkOrder(farm.id, order.id), true)
                    }
                  }}>{t(locale, 'work.cancel')}</Button>}
              </td>
            </tr>)}</tbody>
          </TableCard>
        )}
        <label className="mt-3 max-w-xl">{t(locale, 'work.completionNote')}<input maxLength={2000} value={values.completionNote ?? ''} onChange={(e) => setValues((v) => ({ ...v, completionNote: e.target.value }))} /></label>
        <Pagination page={page} pages={pages} totalCount={filteredOrders.length} onChange={setPage} locale={locale} />
      </>}

      {tab === 'equipment' && <>
        {canManage && <Card>
          <SectionHeader title={t(locale, 'work.newEquipment')} />
          <form className="form-grid" onSubmit={(e) => {
            e.preventDefault()
            const category = values.category || 'other'
            const isFacility = category === 'facility'
            void action(async () => {
              await api.createEquipment(farm.id, {
                code: values.equipmentCode.trim(),
                name: values.equipmentName.trim(),
                category,
                initialHours: isFacility ? null : Number(values.initialHours || '0'),
              })
              setValues({})
            }, true)
          }}>
            <label>{t(locale, 'work.equipmentCode')}<input required maxLength={40} value={values.equipmentCode ?? ''} onChange={(e) => setValues((v) => ({ ...v, equipmentCode: e.target.value }))} /></label>
            <label>{t(locale, 'work.equipmentName')}<input required maxLength={100} value={values.equipmentName ?? ''} onChange={(e) => setValues((v) => ({ ...v, equipmentName: e.target.value }))} /></label>
            <label>{t(locale, 'work.category')}<select value={values.category ?? 'other'} onChange={(e) => setValues((v) => ({ ...v, category: e.target.value }))}>
              {['tractor', 'vehicle', 'pump', 'generator', 'implement', 'facility', 'other'].map((category) => <option key={category} value={category}>{formatEnumLabel(category, locale)}</option>)}
            </select></label>
            {(values.category ?? 'other') !== 'facility' && (
              <label>{t(locale, 'work.initialHours')}<input type="number" required min="0" step="any" value={values.initialHours ?? '0'} onChange={(e) => setValues((v) => ({ ...v, initialHours: e.target.value }))} /></label>
            )}
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>
        </Card>}
        {equipment.length === 0 ? <EmptyState>{t(locale, 'work.noEquipment')}</EmptyState> : <>
          <label className="mb-3">{t(locale, 'work.equipment')}<select value={selectedEquipment} onChange={(e) => setSelectedEquipment(e.target.value)}>
            {equipment.map((item) => <option key={item.id} value={item.id}>{item.code} · {item.name}</option>)}
          </select></label>
          {canManage && selectedEquipment && (() => {
            const currentEq = equipment.find((x) => x.id === selectedEquipment)
            return currentEq && currentEq.status !== 'retired' ? (
              <div className="mb-3">
                <Button variant="secondary" disabled={busy} onClick={async () => {
                  if (await ask(t(locale, 'work.confirmRetireEquipment', { name: currentEq.name }))) {
                    await action(() => api.retireEquipment(farm.id, currentEq.id), true)
                  }
                }}>
                  {t(locale, 'work.retireEquipment')}
                </Button>
              </div>
            ) : null
          })()}
          <Card>
            <SectionHeader title={t(locale, 'work.log')} />
            <form className="filter-row" onSubmit={(e) => {
              e.preventDefault()
              if (!selectedEquipment) return
              void action(async () => {
                await api.addEquipmentLog(farm.id, selectedEquipment, {
                  id: newKey(),
                  type: values.logType || 'maintenance', engineHours: values.engineHours ? Number(values.engineHours) : null,
                  fuelLitres: values.fuelLitres ? Number(values.fuelLitres) : null,
                  description: values.logDescription?.trim() || null, observedAt: now(), backInService: false,
                  ...(canManage ? {
                    costIdr: values.costIdr ? Number(values.costIdr) : null,
                    unitFuelPriceIdr: (values.logType || 'maintenance') === 'fuel' && values.unitFuelPriceIdr ? Number(values.unitFuelPriceIdr) : null,
                    vendorName: values.vendorName?.trim() || null,
                  } : {}),
                })
                setValues({})
              }, true)
            }}>
              <label>{t(locale, 'work.logType')}<select value={values.logType ?? 'maintenance'} onChange={(e) => setValues((v) => ({ ...v, logType: e.target.value }))}>
                {['hours', 'fuel', 'maintenance', 'breakdown', 'repair'].map((type) => <option key={type} value={type}>{formatEnumLabel(type, locale)}</option>)}
              </select></label>
              <label>{t(locale, 'work.engineHours')}<input type="number" min="0" step="any" value={values.engineHours ?? ''} onChange={(e) => setValues((v) => ({ ...v, engineHours: e.target.value }))} /></label>
              <label>{t(locale, 'work.fuelLitres')}<input type="number" min="0" step="any" value={values.fuelLitres ?? ''} onChange={(e) => setValues((v) => ({ ...v, fuelLitres: e.target.value }))} /></label>
              <label>{t(locale, 'work.description')}<input value={values.logDescription ?? ''} onChange={(e) => setValues((v) => ({ ...v, logDescription: e.target.value }))} /></label>
              {canManage && <>
                {(values.logType || 'maintenance') === 'fuel' && (
                  <label>{t(locale, 'work.unitFuelPriceIdr')}<input type="number" min="0" step="any" value={values.unitFuelPriceIdr ?? ''} onChange={(e) => setValues((v) => ({ ...v, unitFuelPriceIdr: e.target.value }))} /></label>
                )}
                <label>{t(locale, 'work.costIdr')}<input type="number" min="0" step="any" value={values.costIdr ?? ''} onChange={(e) => setValues((v) => ({ ...v, costIdr: e.target.value }))} /></label>
                <label>{t(locale, 'work.vendorName')}<input maxLength={120} value={values.vendorName ?? ''} onChange={(e) => setValues((v) => ({ ...v, vendorName: e.target.value }))} /></label>
              </>}
              <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
            </form>
          </Card>
          <TableCard><thead><tr><th>{t(locale, 'ui.date')}</th><th>{t(locale, 'work.logType')}</th><th>{t(locale, 'work.engineHours')}</th><th>{t(locale, 'work.fuelLitres')}</th><th>{t(locale, 'work.costIdr')}</th><th>{t(locale, 'work.vendorName')}</th><th>{t(locale, 'work.description')}</th></tr></thead>
            <tbody>{logs.map((log) => <tr key={log.id}><td>{new Date(log.observedAt).toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB')}</td>
              <td>{formatEnumLabel(log.type, locale)}</td><td>{log.engineHours ?? '—'}</td><td>{log.fuelLitres ?? '—'}</td>
              <td>{log.costIdr ?? '—'}</td><td>{log.vendorName ?? '—'}</td><td>{log.description ?? '—'}</td></tr>)}</tbody>
          </TableCard>
        </>}
        {atLeast(farm.role, 'manager') && (
          <EquipmentCostSection farmId={farm.id} timeZone={farm.timezone} locale={locale} revision={revision} />
        )}
      </>}

      {tab === 'backupPower' && <BackupPowerPanel farm={farm} locale={locale} revision={revision} />}

      {tab === 'livestock' && <>
        <div className="split-cards">
          <Card><SectionHeader title={t(locale, 'livestock.pens')} />
            {canManage && <form className="form-grid" onSubmit={(e) => {
              e.preventDefault()
              void action(async () => {
                await api.createPen(farm.id, { code: values.penCode.trim(), name: values.penName.trim(), quarantine: values.quarantine === 'yes', capacity: values.capacity ? Number(values.capacity) : null })
                setValues({})
              })
            }}>
              <label>{t(locale, 'livestock.penCode')}<input required value={values.penCode ?? ''} onChange={(e) => setValues((v) => ({ ...v, penCode: e.target.value }))} /></label>
              <label>{t(locale, 'livestock.penName')}<input required value={values.penName ?? ''} onChange={(e) => setValues((v) => ({ ...v, penName: e.target.value }))} /></label>
              <label>{t(locale, 'livestock.quarantine')}<select value={values.quarantine ?? 'no'} onChange={(e) => setValues((v) => ({ ...v, quarantine: e.target.value }))}>
                <option value="no">{t(locale, 'common.no')}</option><option value="yes">{t(locale, 'common.yes')}</option>
              </select></label>
              <label>{t(locale, 'livestock.capacity')}<input type="number" min="1" value={values.capacity ?? ''} onChange={(e) => setValues((v) => ({ ...v, capacity: e.target.value }))} /></label>
              <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
            </form>}
            <TableCard><thead><tr><th>{t(locale, 'livestock.penCode')}</th><th>{t(locale, 'livestock.penName')}</th><th>{t(locale, 'livestock.capacity')}</th><th>{t(locale, 'livestock.quarantine')}</th></tr></thead>
              <tbody>{pens.map((pen) => <tr key={pen.id}><td>{pen.code}</td><td>{pen.name}</td><td>{pen.capacity ?? '—'}</td><td>{pen.quarantine ? t(locale, 'common.yes') : t(locale, 'common.no')}</td></tr>)}</tbody>
            </TableCard>
          </Card>
          <Card><SectionHeader title={t(locale, 'livestock.groups')} />
            {canManage && pens.length > 0 && <form className="form-grid" onSubmit={(e) => {
              e.preventDefault()
              void action(async () => {
                await api.createGroup(farm.id, {
                  code: values.groupCode.trim(), name: values.groupName.trim(), species: values.species || 'cattle',
                  penId: values.penId || pens[0].id, initialHead: Number(values.initialHead),
                })
                setValues({})
              })
            }}>
              <label>{t(locale, 'livestock.groupCode')}<input required value={values.groupCode ?? ''} onChange={(e) => setValues((v) => ({ ...v, groupCode: e.target.value }))} /></label>
              <label>{t(locale, 'livestock.groupName')}<input required value={values.groupName ?? ''} onChange={(e) => setValues((v) => ({ ...v, groupName: e.target.value }))} /></label>
              <label>{t(locale, 'livestock.species')}<select value={values.species ?? 'cattle'} onChange={(e) => setValues((v) => ({ ...v, species: e.target.value }))}>
                {['cattle', 'buffalo', 'goat', 'sheep', 'pig', 'poultry', 'bee', 'other'].map((species) => <option key={species} value={species}>{formatEnumLabel(species, locale)}</option>)}
              </select></label>
              <label>{t(locale, 'livestock.pen')}<select value={values.penId ?? pens[0].id} onChange={(e) => setValues((v) => ({ ...v, penId: e.target.value }))}>
                {pens.map((pen) => <option key={pen.id} value={pen.id}>{pen.code} · {pen.name}</option>)}
              </select></label>
              <label>{t(locale, 'livestock.headCount')}<input type="number" min="0" required value={values.initialHead ?? ''} onChange={(e) => setValues((v) => ({ ...v, initialHead: e.target.value }))} /></label>
              <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
            </form>}
            <label className="my-3">{t(locale, 'livestock.groups')}<select value={selectedGroup} onChange={(e) => setSelectedGroup(e.target.value)}>
              {groups.filter((g) => !g.closedOn).map((group) => <option key={group.id} value={group.id}>{group.code} · {group.name} ({group.headCount})</option>)}
            </select></label>
            <TableCard><thead><tr><th>{t(locale, 'livestock.groupCode')}</th><th>{t(locale, 'livestock.species')}</th><th>{t(locale, 'livestock.headCount')}</th><th>{t(locale, 'livestock.quarantine')}</th></tr></thead>
              <tbody>{groups.filter((g) => !g.closedOn).map((group) => <tr key={group.id}><td>{group.code} · {group.name}</td><td>{formatEnumLabel(group.species, locale)}</td><td>{group.headCount}</td><td>{group.quarantined ? t(locale, 'common.yes') : t(locale, 'common.no')}</td></tr>)}</tbody>
            </TableCard>
          </Card>
        </div>
        {selectedHerd && <Card className="mt-4">
          <SectionHeader title={`${selectedHerd.code} · ${t(locale, 'livestock.events')}`} actions={
            canManage && !selectedHerd.quarantined
              ? <Button onClick={() => {
                  const reason = window.prompt(t(locale, 'livestock.quarantineReason'))
                  if (reason?.trim()) void action(async () => {
                    await api.quarantine(farm.id, selectedHerd.id, { reason: reason.trim(), at: now() })
                  })
                }}>{t(locale, 'livestock.quarantine')}</Button>
              : selectedHerd.quarantined ? <Button onClick={async () => {
                if (await ask(t(locale, 'ui.confirmReleaseQuarantine', { name: selectedHerd.code }))) await action(() => api.releaseQuarantine(farm.id, selectedHerd.id, { at: now() }))
              }}>{t(locale, 'livestock.release')}</Button>
                : undefined
          } />
          <p className="muted mb-3">{t(locale, 'vaccine.herdFormHint')}{' '}
            <a href={`#/livestock?farm=${encodeURIComponent(farm.id)}`}>{t(locale, 'vaccine.openTab')}</a></p>
          <p className="muted mb-3">{t(locale, 'feed.movedHint')}{' '}
            <a href={`#/livestock?farm=${encodeURIComponent(farm.id)}`}>{t(locale, 'vaccine.openTab')}</a></p>
          {canManage && selectedHerd.species === 'poultry' && <FlockPlacementForm key={selectedHerd.id} farm={farm} herd={selectedHerd}
            locale={locale} busy={busy} onSave={(body) => void action(async () => { await api.setGroupPlacement(farm.id, selectedHerd.id, body) })} />}
          {canManage && <form className="filter-row mb-3" onSubmit={(e) => {
            e.preventDefault()
            void action(async () => {
              await api.recordGroupEvent(farm.id, selectedHerd.id, {
                id: crypto.randomUUID(), type: values.eventType || 'weighing', quantity: values.eventQuantity ? Number(values.eventQuantity) : null,
                uom: values.eventUom || null, item: values.eventItem?.trim() || null, itemId: values.eventItemId || null,
                head: values.eventHead ? Number(values.eventHead) : null,
                note: values.eventNote?.trim() || null, observedAt: now(),
              })
              setValues({})
              setHerdRotationCheck(null)
            })
          }}>
            <label>{t(locale, 'livestock.eventType')}<select value={values.eventType ?? 'weighing'} onChange={(e) => setValues((v) => ({ ...v, eventType: e.target.value }))}>
              {['weighing', 'health', 'treatment', 'vaccination', 'birth', 'mortality', 'movement', 'output'].map((type) => <option key={type} value={type}>{formatEnumLabel(type, locale)}</option>)}
            </select></label>
            {values.eventType === 'treatment' && vetItems.length > 0 && (
              <label>{t(locale, 'livestock.vetStockItem')}<select value={values.eventItemId ?? ''} onChange={(e) => {
                const hit = vetItems.find((i) => i.id === e.target.value)
                setValues((v) => ({ ...v, eventItemId: e.target.value, eventItem: hit ? hit.name : (v.eventItem ?? '') }))
              }}>
                <option value="">{t(locale, 'livestock.vetStockItemNone')}</option>
                {vetItems.map((i) => (
                  <option key={i.id} value={i.id}>
                    {i.code} · {i.name}{i.modeOfActionGroup ? ` [${i.modeOfActionGroup}]` : ''}
                  </option>
                ))}
              </select></label>
            )}
            <label>{t(locale, 'livestock.quantity')}<input type="number" min="0" step="any" value={values.eventQuantity ?? ''} onChange={(e) => setValues((v) => ({ ...v, eventQuantity: e.target.value }))} /></label>
            <label>{t(locale, 'livestock.unit')}<input value={values.eventUom ?? ''} onChange={(e) => setValues((v) => ({ ...v, eventUom: e.target.value }))} /></label>
            <label>{t(locale, 'livestock.item')}<input value={values.eventItem ?? ''} onChange={(e) => setValues((v) => ({ ...v, eventItem: e.target.value }))} /></label>
            <label>{t(locale, 'livestock.headCount')}<input type="number" min="1" value={values.eventHead ?? ''} onChange={(e) => setValues((v) => ({ ...v, eventHead: e.target.value }))} /></label>
            <label>{t(locale, 'crop.note')}<input value={values.eventNote ?? ''} onChange={(e) => setValues((v) => ({ ...v, eventNote: e.target.value }))} /></label>
            <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
          </form>}
          {herdRotationCheck?.warned && herdRotationCheck.modeOfActionGroup && (
            <Notice tone="warn">
              {t(locale, 'rotation.warningBanner', {
                group: herdRotationCheck.modeOfActionGroup,
                count: String(herdRotationCheck.consecutiveCount),
                scope: herdRotationCheck.scopeLabel,
              })}
            </Notice>
          )}
          <TableCard><thead><tr><th>{t(locale, 'ui.date')}</th><th>{t(locale, 'livestock.eventType')}</th><th>{t(locale, 'livestock.quantity')}</th><th>{t(locale, 'crop.note')}</th></tr></thead>
            <tbody>{(events[selectedGroup] ?? []).map((event) => <tr key={event.id}><td>{new Date(event.observedAt).toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB')}</td>
              <td>{formatEnumLabel(event.type, locale)} <LossStatusBadge status={event.lossStatus} locale={locale} />
                {event.type === 'mortality' && <> <AddPhotoButton farmId={farm.id} subjectType="livestock_event" recordId={event.id} locale={locale} /></>}</td><td>{event.quantity == null ? '—' : `${event.quantity} ${event.uom ?? ''}`}</td><td>{event.note ?? '—'}</td></tr>)}</tbody>
          </TableCard>
          <h4>{t(locale, 'livestock.quarantineHistory')}</h4>
          <TableCard><thead><tr><th>{t(locale, 'livestock.reason')}</th><th>{t(locale, 'ui.date')}</th><th>{t(locale, 'livestock.release')}</th></tr></thead>
            <tbody>{(holds[selectedGroup] ?? []).map((hold) => <tr key={hold.id}><td>{hold.reason}</td><td>{fmtDate(hold.startsAt, locale)}</td><td>{hold.releasedAt ? fmtDate(hold.releasedAt, locale) : '—'}</td></tr>)}</tbody>
          </TableCard>
        </Card>}
      </>}
      {dialog}
    </section>
  )
}

function ReportPhoto({ farmId, file, locale }: { farmId: string; file: FieldReport['attachments'][number]; locale: Locale }) {
  const [url, setUrl] = useState('')
  const [error, setError] = useState('')
  useEffect(() => {
    let current = true
    let objectUrl = ''
    api.attachmentContent(farmId, file.id).then((blob) => {
      if (current) { objectUrl = URL.createObjectURL(blob); setUrl(objectUrl) }
    }).catch((e: unknown) => { if (current) setError(failure(e)) })
    return () => { current = false; if (objectUrl) URL.revokeObjectURL(objectUrl) }
  }, [farmId, file.id])
  return error ? <span className="muted">{error}</span> : url
    ? <a href={url} target="_blank" rel="noreferrer"><img className="report-photo" src={url} alt={file.fileName} /></a>
    : <span role="status" className="muted">{t(locale, 'common.loading')}</span>
}

export function ReportsPage({ farm, zones, locale }: { farm: Farm; zones: ZoneSummary[]; locale: Locale }) {
  const [reports, setReports] = useState<FieldReport[]>([])
  const [templates, setTemplates] = useState<ReportTemplate[]>([])
  const [page, setPage] = useState(1)
  const [pageSize, setPageSize] = useState(25)
  const [totalCount, setTotalCount] = useState<number | null>(null)
  const [error, setError] = useState('')
  const [nameEn, setNameEn] = useState('')
  const [nameId, setNameId] = useState('')
  const [code, setCode] = useState('')
  const [busy, setBusy] = useState(false)
  const [revision, setRevision] = useState(0)
  const canPublish = atLeast(farm.role, 'manager')
  useEffect(() => {
    let current = true
    Promise.all([api.fieldReportsPage(farm.id, pageSize, (page - 1) * pageSize), api.reportTemplates(farm.id, true)])
      .then(([res, allTemplates]) => {
        if (current) {
          setReports(res.items)
          setTotalCount(res.totalCount)
          setTemplates(allTemplates)
        }
      })
      .catch((e: unknown) => { if (current) { setTotalCount(null); setError(failure(e)) } })
    return () => { current = false }
  }, [farm.id, revision, page, pageSize])
  const pages = totalCount == null ? 1 : Math.max(1, Math.ceil(totalCount / pageSize))
  const zoneName = (id: string | null) => id ? zones.find((zone) => zone.id === id)?.code ?? id : '—'
  const publish = async (e: FormEvent) => {
    e.preventDefault(); setBusy(true); setError('')
    try {
      // the template keeps both labels, so both languages are needed here
      await Promise.all([loadLocale('en'), loadLocale('id')])
      await api.publishTemplate(farm.id, {
        code: code.trim().toUpperCase(), kind: 'report', nameEn: nameEn.trim(), nameId: nameId.trim(),
        fields: [{ key: 'note', type: 'text', required: false, labelEn: t('en', 'reports.noteField'), labelId: t('id', 'reports.noteField'), options: [] }],
      })
      setNameEn(''); setNameId(''); setCode(''); setRevision((n) => n + 1)
    } catch (e2) { setError(failure(e2)) } finally { setBusy(false) }
  }
  const templateName = (id: string) => {
    const template = templates.find((item) => item.id === id)
    return template ? (locale === 'id' ? template.nameId : template.nameEn) : id
  }
  return (
    <section className="page">
      <PageHeader title={t(locale, 'reports.heading')} />
      {error && <Notice tone="error">{error}</Notice>}
      <Card>
        <SectionHeader title={t(locale, 'reports.templates')} />
        {canPublish && <form className="filter-row mb-3" onSubmit={(e) => void publish(e)}>
          <label>{t(locale, 'reports.templateCode')}<input required maxLength={40} pattern="[A-Za-z0-9_]+" value={code} onChange={(e) => setCode(e.target.value)} /></label>
          <label>{t(locale, 'reports.templateNameEn')}<input required value={nameEn} onChange={(e) => setNameEn(e.target.value)} /></label>
          <label>{t(locale, 'reports.templateNameId')}<input required value={nameId} onChange={(e) => setNameId(e.target.value)} /></label>
          <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'reports.newTemplate')}</Button>
        </form>}
        {templates.length === 0 ? <p className="muted">{t(locale, 'reports.noTemplates')}</p> : (
          <div className="template-grid">{templates.map((template) => <article className="template-card" key={template.id}>
            <strong>{locale === 'id' ? template.nameId : template.nameEn}</strong>
            <div className="muted">{template.code} · v{template.version} · {formatEnumLabel(template.kind, locale)}</div>
          </article>)}</div>
        )}
      </Card>
      <SectionHeader title={t(locale, 'reports.heading')} />
      {reports.length === 0 ? <EmptyState>{t(locale, 'reports.noReports')}</EmptyState> : (
        <div className="report-list">{reports.map((report) => <Card key={report.id} id={`record-${report.id}`}>
          <div className="flex flex-wrap justify-between gap-2">
            <strong>{templateName(report.templateId)}</strong>
            <span className="muted">{new Date(report.observedAt).toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB')}</span>
          </div>
          <div className="muted">{zoneName(report.zoneId)}{report.workOrderId ? ` · ${report.workOrderId}` : ''}</div>
          <dl className="report-answers">{Object.entries(report.answers).map(([key, value]) => <div key={key}><dt>{key}</dt><dd>{String(value)}</dd></div>)}</dl>
          {report.attachments.length > 0 && <>
            <h4>{t(locale, 'reports.photos')}</h4>
            <div className="report-photos">{report.attachments.map((file) => <ReportPhoto key={file.id} farmId={farm.id} file={file} locale={locale} />)}</div>
          </>}
        </Card>)}</div>
      )}
      <Pagination
        page={page}
        pages={pages}
        totalCount={totalCount}
        pageSize={pageSize}
        onPageSizeChange={(size) => { setPageSize(size); setPage(1) }}
        onChange={setPage}
        locale={locale}
      />
    </section>
  )
}
