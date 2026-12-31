import { useEffect, useMemo, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { atLeast } from '../lib/roles'
import { newKey } from '../lib/idempotency'
import { fmtDate } from '../lib/locale'
import { t, type Locale } from '../i18n'
import type {
  BackupAssetType,
  BackupPowerOverview,
  BackupRole,
  CriticalAssetOption,
  DrillOutcome,
  Farm,
  GeneratorReadiness,
  GeneratorSpec,
  TestedAssetRef,
} from '../types/api'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, TableCard, useConfirm } from './ui'
import { useToast } from './ui/Toast'

const num = (v: number | null | undefined, locale: Locale, digits = 1): string => {
  if (v === null || v === undefined || Number.isNaN(v)) return '—'
  return v.toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB', {
    maximumFractionDigits: digits,
  })
}

const optNum = (raw: string): number | null => {
  const s = raw.trim()
  if (!s) return null
  const n = Number(s)
  return Number.isFinite(n) ? n : null
}

const optInt = (raw: string): number | null => {
  const n = optNum(raw)
  return n === null ? null : Math.trunc(n)
}

const readinessTone = (status: string): string => {
  if (status === 'ready' || status === 'ok' || status === 'pass' || status === 'operational') return 'OK'
  if (status === 'critical' || status === 'empty' || status === 'failed_last' || status === 'fail' || status === 'under_repair') return 'CRITICAL'
  if (status === 'retired') return 'flag'
  return 'STRESS'
}

const nowLocalInput = (): string => {
  const d = new Date()
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`
}

const todayIso = (): string => {
  const d = new Date()
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}

type ActiveForm =
  | { kind: 'spec'; generatorId: string }
  | { kind: 'link'; generatorId: string; preset?: CriticalAssetOption }
  | { kind: 'drill'; generatorId: string }
  | { kind: 'history'; generatorId: string }
  | null

export function BackupPowerView({
  overview,
  locale,
  canManage,
  busy = false,
  onOpenForm,
  onUnlink,
  drillFilter = '',
  onDrillFilterChange,
}: {
  overview: BackupPowerOverview
  locale: Locale
  canManage: boolean
  busy?: boolean
  onOpenForm?: (form: NonNullable<ActiveForm>) => void
  onUnlink?: (gen: GeneratorReadiness, linkId: string, assetLabel: string) => void
  drillFilter?: string
  onDrillFilterChange?: (genId: string) => void
}) {
  const unlinkedAssets = useMemo(
    () => overview.linkableAssets.filter((a) => !a.linked),
    [overview.linkableAssets],
  )
  const visibleDrills = useMemo(
    () => (drillFilter ? overview.recentDrills.filter((d) => d.generatorEquipmentId === drillFilter) : overview.recentDrills),
    [overview.recentDrills, drillFilter],
  )

  return (
    <div className="space-y-4">
      <Notice tone="warn">{t(locale, 'backupPower.advisoryNotice')}</Notice>

      <div className="grid grid-cols-2 gap-3 md:grid-cols-5">
        <Card className="p-3">
          <div className="muted text-xs">{t(locale, 'backupPower.summary.generators')}</div>
          <div className="text-xl font-semibold">{overview.generatorCount}</div>
        </Card>
        <Card className="p-3">
          <div className="muted text-xs">{t(locale, 'backupPower.summary.ready')}</div>
          <div className="text-xl font-semibold">{overview.readyCount}</div>
        </Card>
        <Card className="p-3">
          <div className="muted text-xs">{t(locale, 'backupPower.summary.warning')}</div>
          <div className="text-xl font-semibold">{overview.warningCount}</div>
        </Card>
        <Card className="p-3">
          <div className="muted text-xs">{t(locale, 'backupPower.summary.critical')}</div>
          <div className="text-xl font-semibold">{overview.criticalCount}</div>
        </Card>
        <Card className="p-3">
          <div className="muted text-xs">{t(locale, 'backupPower.summary.unlinkedCritical')}</div>
          <div className="text-xl font-semibold">{overview.unlinkedCriticalAssetCount}</div>
        </Card>
      </div>

      {overview.generators.length === 0 ? (
        <EmptyState>{t(locale, 'backupPower.empty')}</EmptyState>
      ) : (
        <div className="space-y-4">
          {overview.generators.map((gen) => {
            const retired = gen.equipmentStatus === 'retired'
            const spec = gen.currentSpec
            const fuelSourceLabel = t(locale, `backupPower.fuelSource.${gen.fuelSource}`)
            const hasSharedPool = gen.sharedFuelGeneratorCount > 1

            return (
              <Card key={gen.equipmentId} className="space-y-4 p-4">
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div>
                    <h3 className="m-0 text-base font-semibold">
                      {gen.code} · {gen.name}
                    </h3>
                    <div className="muted text-xs">
                      {[gen.location, spec?.ratedKva != null ? t(locale, 'backupPower.unit.kva', { value: num(spec.ratedKva, locale) }) : null,
                        spec?.ratedKw != null ? t(locale, 'backupPower.unit.kw', { value: num(spec.ratedKw, locale) }) : null]
                        .filter(Boolean)
                        .join(' · ') || '—'}
                    </div>
                  </div>
                  <div className="flex flex-wrap items-center gap-2">
                    <Badge tone={readinessTone(gen.equipmentStatus)}>
                      {t(locale, `backupPower.eqStatus.${gen.equipmentStatus}`)}
                    </Badge>
                    <Badge tone={readinessTone(gen.readinessStatus)}>
                      {t(locale, `backupPower.status.${gen.readinessStatus}`)}
                    </Badge>
                  </div>
                </div>

                {/* Fuel & Runtime */}
                <div className="space-y-2 border-t border-line pt-3">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <strong className="text-sm">{t(locale, 'backupPower.section.fuel')}</strong>
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="muted text-xs">{fuelSourceLabel}</span>
                      <Badge tone={readinessTone(gen.fuelStatus)}>
                        {t(locale, `backupPower.fuelStatus.${gen.fuelStatus}`)}
                      </Badge>
                    </div>
                  </div>
                  {gen.fuelSourceIssue && (
                    <Notice tone="warn">{t(locale, `backupPower.fuelIssue.${gen.fuelSourceIssue}`)}</Notice>
                  )}
                  {gen.sharedPoolIncomplete && (
                    <Notice tone="warn">{t(locale, 'backupPower.sharedPoolIncomplete')}</Notice>
                  )}
                  <div className="grid grid-cols-2 gap-3 text-sm md:grid-cols-5">
                    <div>
                      <div className="muted text-xs">{t(locale, 'backupPower.field.effectiveFuel')}</div>
                      <div>{gen.effectiveFuelL != null ? t(locale, 'backupPower.unit.litres', { value: num(gen.effectiveFuelL, locale) }) : '—'}</div>
                    </div>
                    <div>
                      <div className="muted text-xs">{t(locale, 'backupPower.field.burnRate')}</div>
                      <div>{spec?.fuelConsumptionLPerHr != null ? t(locale, 'backupPower.unit.lPerHr', { value: num(spec.fuelConsumptionLPerHr, locale, 2) }) : '—'}</div>
                    </div>
                    <div>
                      <div className="muted text-xs">{t(locale, 'backupPower.field.standaloneRuntime')}</div>
                      <div>{gen.standaloneRuntimeHours != null ? t(locale, 'backupPower.unit.hours', { value: num(gen.standaloneRuntimeHours, locale) }) : '—'}</div>
                    </div>
                    <div>
                      <div className="muted text-xs">{t(locale, 'backupPower.field.sharedPoolRuntime')}</div>
                      <div>
                        {hasSharedPool && gen.sharedPoolRuntimeHours != null
                          ? t(locale, 'backupPower.unit.hours', { value: num(gen.sharedPoolRuntimeHours, locale) })
                          : '—'}
                      </div>
                      {hasSharedPool && (
                        <div className="muted text-xs">{t(locale, 'backupPower.sharedPoolCount', { count: gen.sharedFuelGeneratorCount })}</div>
                      )}
                    </div>
                    <div>
                      <div className="muted text-xs">{t(locale, 'backupPower.field.targetRuntime')}</div>
                      <div>{spec?.targetRuntimeHours != null ? t(locale, 'backupPower.unit.hours', { value: num(spec.targetRuntimeHours, locale) }) : '—'}</div>
                    </div>
                  </div>
                  {gen.tankReadingAt && (
                    <div className="muted text-xs">
                      {t(locale, 'backupPower.field.lastReading')}: {new Date(gen.tankReadingAt).toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB')}
                    </div>
                  )}
                </div>

                {/* Linked Critical Assets */}
                <div className="space-y-2 border-t border-line pt-3">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <strong className="text-sm">{t(locale, 'backupPower.section.assets')}</strong>
                    <div className="flex flex-wrap items-center gap-3 text-xs">
                      <span>
                        {t(locale, gen.loadSumIncomplete ? 'backupPower.field.knownLoad' : 'backupPower.field.connectedLoad')}:{' '}
                        <strong>
                          {gen.loadSumIncomplete
                            ? t(locale, 'backupPower.unit.kw', { value: num(gen.knownConnectedLoadKw, locale, 2) })
                            : gen.totalConnectedLoadKw != null
                              ? t(locale, 'backupPower.unit.kw', { value: num(gen.totalConnectedLoadKw, locale, 2) })
                              : '—'}
                        </strong>
                      </span>
                      <span>
                        {t(locale, 'backupPower.field.utilization')}:{' '}
                        <strong>{gen.loadUtilizationPct != null ? t(locale, 'backupPower.unit.pct', { value: num(gen.loadUtilizationPct, locale) }) : '—'}</strong>
                      </span>
                    </div>
                  </div>
                  {gen.overloadWarning && <Notice tone="error">{t(locale, 'backupPower.overloadWarning')}</Notice>}
                  {gen.loadSumIncomplete && <Notice tone="warn">{t(locale, 'backupPower.loadIncomplete')}</Notice>}
                  {gen.linkedAssets.length === 0 ? (
                    <div className="muted text-sm">{t(locale, 'backupPower.noLinkedAssets')}</div>
                  ) : (
                    <TableCard>
                      <thead>
                        <tr>
                          <th>{t(locale, 'backupPower.col.priority')}</th>
                          <th>{t(locale, 'backupPower.col.asset')}</th>
                          <th>{t(locale, 'backupPower.col.type')}</th>
                          <th>{t(locale, 'backupPower.col.role')}</th>
                          <th>{t(locale, 'backupPower.col.loadKw')}</th>
                          {canManage && !retired && <th />}
                        </tr>
                      </thead>
                      <tbody>
                        {gen.linkedAssets.map((link) => {
                          const label = `${link.assetCode ?? link.assetId} · ${link.assetName ?? ''}`.trim()
                          const src = link.estimatedLoadKw != null ? 'manual' : link.referenceLoadKw != null ? 'reference' : null
                          return (
                            <tr key={link.id}>
                              <td>{link.transferPriority ?? '—'}</td>
                              <td>{label}</td>
                              <td>{t(locale, `backupPower.assetType.${link.assetType}`)}</td>
                              <td>
                                <Badge tone={link.backupRole === 'primary' ? 'OK' : 'flag'}>
                                  {t(locale, `backupPower.role.${link.backupRole}`)}
                                </Badge>
                              </td>
                              <td>
                                {link.effectiveLoadKw != null
                                  ? `${num(link.effectiveLoadKw, locale, 2)}${src ? ` (${t(locale, `backupPower.loadSource.${src}`)})` : ''}`
                                  : '—'}
                              </td>
                              {canManage && !retired && (
                                <td className="table-actions">
                                  <Button
                                    disabled={busy}
                                    onClick={() => onUnlink?.(gen, link.id, label)}
                                  >
                                    {t(locale, 'backupPower.action.unlink')}
                                  </Button>
                                </td>
                              )}
                            </tr>
                          )
                        })}
                      </tbody>
                    </TableCard>
                  )}
                </div>

                {/* Latest Load-Transfer Drill */}
                <div className="space-y-2 border-t border-line pt-3">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <strong className="text-sm">{t(locale, 'backupPower.section.drill')}</strong>
                    <Badge tone={readinessTone(gen.drillStatus)}>
                      {t(locale, `backupPower.drillStatus.${gen.drillStatus}`)}
                    </Badge>
                  </div>
                  {gen.lastDrill ? (
                    <div className="grid grid-cols-2 gap-3 text-sm md:grid-cols-4">
                      <div>
                        <div className="muted text-xs">{t(locale, 'backupPower.col.date')}</div>
                        <div>
                          {fmtDate(gen.lastDrill.drillAt, locale)}
                          {gen.daysSinceLastDrill != null && (
                            <span className="muted ml-1 text-xs">
                              ({t(locale, 'backupPower.field.daysSince', { days: gen.daysSinceLastDrill })})
                            </span>
                          )}
                        </div>
                      </div>
                      <div>
                        <div className="muted text-xs">{t(locale, 'backupPower.col.outcome')}</div>
                        <div>{t(locale, `backupPower.outcome.${gen.lastDrill.outcome}`)}</div>
                      </div>
                      <div>
                        <div className="muted text-xs">{t(locale, 'backupPower.field.transferTime')}</div>
                        <div>{gen.lastDrill.transferTimeSec != null ? t(locale, 'backupPower.unit.sec', { value: gen.lastDrill.transferTimeSec }) : '—'}</div>
                      </div>
                      <div>
                        <div className="muted text-xs">{t(locale, 'backupPower.field.drillInterval')}</div>
                        <div>
                          {spec?.drillIntervalDays != null ? `${spec.drillIntervalDays}d` : '—'}
                          {gen.daysUntilDrillDue != null && (
                            <span className="muted ml-1 text-xs">
                              ({gen.daysUntilDrillDue < 0
                                ? t(locale, 'backupPower.field.daysOverdue', { days: Math.abs(gen.daysUntilDrillDue) })
                                : t(locale, 'backupPower.field.daysUntilDue', { days: gen.daysUntilDrillDue })})
                            </span>
                          )}
                        </div>
                      </div>
                    </div>
                  ) : (
                    <div className="muted text-sm">{t(locale, 'backupPower.noDrillYet')}</div>
                  )}
                </div>

                {/* Actions */}
                <div className="flex flex-wrap gap-2 border-t border-line pt-3">
                  {!retired && (
                    <Button variant="primary" disabled={busy} onClick={() => onOpenForm?.({ kind: 'drill', generatorId: gen.equipmentId })}>
                      {t(locale, 'backupPower.action.logDrill')}
                    </Button>
                  )}
                  {canManage && !retired && (
                    <>
                      <Button disabled={busy} onClick={() => onOpenForm?.({ kind: 'link', generatorId: gen.equipmentId })}>
                        {t(locale, 'backupPower.action.linkAsset')}
                      </Button>
                      <Button disabled={busy} onClick={() => onOpenForm?.({ kind: 'spec', generatorId: gen.equipmentId })}>
                        {t(locale, 'backupPower.action.configureSpecs')}
                      </Button>
                    </>
                  )}
                  <Button disabled={busy} onClick={() => onOpenForm?.({ kind: 'history', generatorId: gen.equipmentId })}>
                    {t(locale, 'backupPower.action.viewHistory')}
                  </Button>
                </div>
              </Card>
            )
          })}
        </div>
      )}

      {/* Unlinked Assets */}
      <Card className="space-y-3 p-4">
        <SectionHeader title={t(locale, 'backupPower.unlinked.heading')} />
        {unlinkedAssets.length === 0 ? (
          <EmptyState>{t(locale, 'backupPower.unlinked.empty')}</EmptyState>
        ) : (
          <TableCard>
            <thead>
              <tr>
                <th>{t(locale, 'backupPower.col.asset')}</th>
                <th>{t(locale, 'backupPower.col.type')}</th>
                <th>{t(locale, 'backupPower.col.criticality')}</th>
                <th>{t(locale, 'backupPower.col.loadKw')}</th>
                {canManage && overview.generators.some((g) => g.equipmentStatus !== 'retired') && <th />}
              </tr>
            </thead>
            <tbody>
              {unlinkedAssets.map((asset) => {
                const firstActiveGen = overview.generators.find((g) => g.equipmentStatus !== 'retired')
                return (
                  <tr key={`${asset.assetType}:${asset.assetId}`}>
                    <td>{asset.code} · {asset.name}</td>
                    <td>{t(locale, `backupPower.assetType.${asset.assetType}`)}</td>
                    <td>
                      <Badge tone={asset.criticalPriority ? 'CRITICAL' : 'flag'}>
                        {t(locale, asset.criticalPriority ? 'backupPower.criticality.critical' : 'backupPower.criticality.standard')}
                      </Badge>
                    </td>
                    <td>{asset.referenceLoadKw != null ? num(asset.referenceLoadKw, locale, 2) : '—'}</td>
                    {canManage && firstActiveGen && (
                      <td className="table-actions">
                        <Button
                          disabled={busy}
                          onClick={() => onOpenForm?.({ kind: 'link', generatorId: firstActiveGen.equipmentId, preset: asset })}
                        >
                          {t(locale, 'backupPower.action.linkAsset')}
                        </Button>
                      </td>
                    )}
                  </tr>
                )
              })}
            </tbody>
          </TableCard>
        )}
      </Card>

      {/* Recent Drills */}
      <Card className="space-y-3 p-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <SectionHeader title={t(locale, 'backupPower.drills.heading')} />
          {overview.generators.length > 0 && (
            <label className="text-sm">
              <select
                aria-label={t(locale, 'backupPower.col.generator')}
                value={drillFilter}
                onChange={(e) => onDrillFilterChange?.(e.target.value)}
              >
                <option value="">{t(locale, 'backupPower.drills.allGenerators')}</option>
                {overview.generators.map((g) => (
                  <option key={g.equipmentId} value={g.equipmentId}>{g.code} · {g.name}</option>
                ))}
              </select>
            </label>
          )}
        </div>
        {visibleDrills.length === 0 ? (
          <EmptyState>{t(locale, 'backupPower.drills.empty')}</EmptyState>
        ) : (
          <TableCard>
            <thead>
              <tr>
                <th>{t(locale, 'backupPower.col.date')}</th>
                <th>{t(locale, 'backupPower.col.generator')}</th>
                <th>{t(locale, 'backupPower.col.outcome')}</th>
                <th>{t(locale, 'backupPower.col.transferSec')}</th>
                <th>{t(locale, 'backupPower.col.durationMin')}</th>
                <th>{t(locale, 'backupPower.col.testedAssets')}</th>
                <th>{t(locale, 'backupPower.col.issues')}</th>
              </tr>
            </thead>
            <tbody>
              {visibleDrills.map((d) => (
                <tr key={d.id}>
                  <td>{fmtDate(d.drillAt, locale)}</td>
                  <td>{d.generatorCode} · {d.generatorName}</td>
                  <td>
                    <Badge tone={readinessTone(d.outcome)}>{t(locale, `backupPower.outcome.${d.outcome}`)}</Badge>
                  </td>
                  <td>{d.transferTimeSec ?? '—'}</td>
                  <td>{d.durationMin ?? '—'}</td>
                  <td>
                    {d.testedAssets.length > 0
                      ? d.testedAssets.map((a) => a.code ?? a.assetId).join(', ')
                      : '—'}
                  </td>
                  <td>{d.issuesFound ?? '—'}</td>
                </tr>
              ))}
            </tbody>
          </TableCard>
        )}
      </Card>
    </div>
  )
}

export default function BackupPowerPanel({
  farm,
  locale,
  revision = 0,
}: {
  farm: Farm
  locale: Locale
  revision?: number
}) {
  const [ask, dialog] = useConfirm(locale)
  const toast = useToast()
  const canManage = atLeast(farm.role, 'supervisor')

  const [overview, setOverview] = useState<BackupPowerOverview | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [localRev, setLocalRev] = useState(0)
  const [drillFilter, setDrillFilter] = useState('')
  const [activeForm, setActiveForm] = useState<ActiveForm>(null)
  const [specHistory, setSpecHistory] = useState<GeneratorSpec[]>([])

  // Spec form state
  const [specForm, setSpecForm] = useState({
    effectiveFrom: todayIso(),
    ratedKva: '',
    ratedKw: '',
    burnRate: '',
    dayTankL: '',
    fuelItemId: '',
    fuelTankId: '',
    targetRuntime: '',
    drillIntervalDays: '',
    notes: '',
  })

  // Link form state
  const [linkForm, setLinkForm] = useState<{
    generatorId: string
    assetType: BackupAssetType
    assetId: string
    backupRole: BackupRole
    estimatedLoadKw: string
    transferPriority: string
    notes: string
  }>({
    generatorId: '',
    assetType: 'cold_room',
    assetId: '',
    backupRole: 'primary',
    estimatedLoadKw: '',
    transferPriority: '1',
    notes: '',
  })

  // Drill form state
  const [drillForm, setDrillForm] = useState<{
    drillAt: string
    outcome: DrillOutcome
    transferTimeSec: string
    durationMin: string
    loadTestedKw: string
    fuelBeforeL: string
    fuelAfterL: string
    testedKeys: string[]
    issuesFound: string
    notes: string
  }>({
    drillAt: nowLocalInput(),
    outcome: 'pass',
    transferTimeSec: '',
    durationMin: '',
    loadTestedKw: '',
    fuelBeforeL: '',
    fuelAfterL: '',
    testedKeys: [],
    issuesFound: '',
    notes: '',
  })

  useEffect(() => {
    let alive = true
    setLoading(true)
    setError('')
    api.backupPowerOverview(farm.id)
      .then((data) => {
        if (alive) setOverview(data)
      })
      .catch((e: unknown) => {
        if (alive) setError(e instanceof Error ? e.message : t(locale, 'backupPower.loadError'))
      })
      .finally(() => {
        if (alive) setLoading(false)
      })
    return () => { alive = false }
  }, [farm.id, revision, localRev, locale])

  const openForm = (form: NonNullable<ActiveForm>) => {
    setError('')
    setActiveForm(form)
    if (!overview) return
    const gen = overview.generators.find((g) => g.equipmentId === form.generatorId)

    if (form.kind === 'spec') {
      const s = gen?.currentSpec
      setSpecForm({
        effectiveFrom: todayIso(),
        ratedKva: s?.ratedKva != null ? String(s.ratedKva) : '',
        ratedKw: s?.ratedKw != null ? String(s.ratedKw) : '',
        burnRate: s?.fuelConsumptionLPerHr != null ? String(s.fuelConsumptionLPerHr) : '',
        dayTankL: s?.dayTankCapacityL != null ? String(s.dayTankCapacityL) : '',
        fuelItemId: s?.fuelItemId ?? '',
        fuelTankId: s?.fuelTankId ?? '',
        targetRuntime: s?.targetRuntimeHours != null ? String(s.targetRuntimeHours) : '',
        drillIntervalDays: s?.drillIntervalDays != null ? String(s.drillIntervalDays) : '',
        notes: '',
      })
    } else if (form.kind === 'link') {
      const preset = form.preset
      setLinkForm({
        generatorId: form.generatorId,
        assetType: preset?.assetType ?? 'cold_room',
        assetId: preset?.assetId ?? '',
        backupRole: 'primary',
        estimatedLoadKw: '',
        transferPriority: '1',
        notes: '',
      })
    } else if (form.kind === 'drill') {
      setDrillForm({
        drillAt: nowLocalInput(),
        outcome: 'pass',
        transferTimeSec: '',
        durationMin: '',
        loadTestedKw: '',
        fuelBeforeL: '',
        fuelAfterL: '',
        testedKeys: gen?.linkedAssets.map((l) => `${l.assetType}:${l.assetId}`) ?? [],
        issuesFound: '',
        notes: '',
      })
    } else if (form.kind === 'history') {
      setSpecHistory([])
      void api.generatorSpecVersions(farm.id, form.generatorId)
        .then(setSpecHistory)
        .catch((e: unknown) => setError(e instanceof Error ? e.message : String(e)))
    }
  }

  const handleUnlink = async (gen: GeneratorReadiness, linkId: string, assetLabel: string) => {
    const ok = await ask(t(locale, 'backupPower.confirmUnlink', { asset: assetLabel, generator: `${gen.code} · ${gen.name}` }))
    if (!ok) return
    setBusy(true)
    setError('')
    try {
      await api.unlinkGeneratorAsset(farm.id, linkId, newKey())
      toast.success(t(locale, 'backupPower.saved'))
      setLocalRev((r) => r + 1)
    } catch (e: unknown) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }

  const submitSpec = async (e: FormEvent) => {
    e.preventDefault()
    if (activeForm?.kind !== 'spec') return
    setBusy(true)
    setError('')
    try {
      await api.addGeneratorSpecVersion(farm.id, activeForm.generatorId, {
        effectiveFrom: specForm.effectiveFrom,
        ratedKva: optNum(specForm.ratedKva),
        ratedKw: optNum(specForm.ratedKw),
        fuelConsumptionLPerHr: optNum(specForm.burnRate),
        dayTankCapacityL: optNum(specForm.dayTankL),
        fuelItemId: specForm.fuelItemId || null,
        fuelTankId: specForm.fuelTankId || null,
        targetRuntimeHours: optNum(specForm.targetRuntime),
        drillIntervalDays: optInt(specForm.drillIntervalDays),
        notes: specForm.notes.trim() || null,
      }, newKey())
      toast.success(t(locale, 'backupPower.saved'))
      setActiveForm(null)
      setLocalRev((r) => r + 1)
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : String(err))
    } finally {
      setBusy(false)
    }
  }

  const submitLink = async (e: FormEvent) => {
    e.preventDefault()
    if (activeForm?.kind !== 'link' || !linkForm.assetId) return
    setBusy(true)
    setError('')
    try {
      await api.linkGeneratorAsset(farm.id, {
        generatorEquipmentId: linkForm.generatorId,
        assetType: linkForm.assetType,
        assetId: linkForm.assetId,
        backupRole: linkForm.backupRole,
        estimatedLoadKw: optNum(linkForm.estimatedLoadKw),
        transferPriority: optInt(linkForm.transferPriority),
        notes: linkForm.notes.trim() || null,
      }, newKey())
      toast.success(t(locale, 'backupPower.saved'))
      setActiveForm(null)
      setLocalRev((r) => r + 1)
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : String(err))
    } finally {
      setBusy(false)
    }
  }

  const submitDrill = async (e: FormEvent) => {
    e.preventDefault()
    if (activeForm?.kind !== 'drill' || !overview) return
    const issues = drillForm.issuesFound.trim()
    if (drillForm.outcome !== 'pass' && !issues) {
      setError(t(locale, 'backupPower.form.issuesRequired'))
      return
    }
    const fuelBefore = optNum(drillForm.fuelBeforeL)
    const fuelAfter = optNum(drillForm.fuelAfterL)
    if (fuelBefore != null && fuelAfter != null && fuelAfter > fuelBefore) {
      setError(t(locale, 'backupPower.form.fuelOrderError'))
      return
    }
    const gen = overview.generators.find((g) => g.equipmentId === activeForm.generatorId)
    const testedAssets: TestedAssetRef[] = (gen?.linkedAssets ?? [])
      .filter((l) => drillForm.testedKeys.includes(`${l.assetType}:${l.assetId}`))
      .map((l) => ({ assetType: l.assetType, assetId: l.assetId, code: l.assetCode, name: l.assetName }))

    setBusy(true)
    setError('')
    try {
      const drillAtIso = drillForm.drillAt ? new Date(drillForm.drillAt).toISOString() : new Date().toISOString()
      await api.logTransferDrill(farm.id, {
        id: newKey(),
        generatorEquipmentId: activeForm.generatorId,
        drillAt: drillAtIso,
        outcome: drillForm.outcome,
        transferTimeSec: optInt(drillForm.transferTimeSec),
        durationMin: optInt(drillForm.durationMin),
        loadTestedKw: optNum(drillForm.loadTestedKw),
        fuelLevelBeforeL: fuelBefore,
        fuelLevelAfterL: fuelAfter,
        testedAssets,
        issuesFound: issues || null,
        notes: drillForm.notes.trim() || null,
      }, newKey())
      toast.success(t(locale, 'backupPower.saved'))
      setActiveForm(null)
      setLocalRev((r) => r + 1)
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : String(err))
    } finally {
      setBusy(false)
    }
  }

  const activeGen = activeForm && overview
    ? overview.generators.find((g) => g.equipmentId === activeForm.generatorId)
    : undefined

  return (
    <div className="space-y-4">
      {dialog}
      {error && <Notice tone="error">{error}</Notice>}

      {activeForm?.kind === 'spec' && activeGen && (
        <Card className="space-y-3 p-4">
          <SectionHeader title={`${t(locale, 'backupPower.action.configureSpecs')} · ${activeGen.code}`} />
          <form className="form-grid" onSubmit={(e) => void submitSpec(e)}>
            <label>{t(locale, 'backupPower.form.effectiveFrom')}
              <input type="date" required value={specForm.effectiveFrom} onChange={(e) => setSpecForm((s) => ({ ...s, effectiveFrom: e.target.value }))} />
            </label>
            <label>{t(locale, 'backupPower.form.ratedKva')}
              <input type="number" min="0.01" step="any" value={specForm.ratedKva} onChange={(e) => setSpecForm((s) => ({ ...s, ratedKva: e.target.value }))} />
            </label>
            <label>{t(locale, 'backupPower.form.ratedKw')}
              <input type="number" min="0.01" step="any" value={specForm.ratedKw} onChange={(e) => setSpecForm((s) => ({ ...s, ratedKw: e.target.value }))} />
            </label>
            <label>{t(locale, 'backupPower.form.burnRate')}
              <input type="number" min="0.001" step="any" value={specForm.burnRate} onChange={(e) => setSpecForm((s) => ({ ...s, burnRate: e.target.value }))} />
            </label>
            <label>{t(locale, 'backupPower.form.dayTankL')}
              <input type="number" min="0.01" step="any" value={specForm.dayTankL} onChange={(e) => setSpecForm((s) => ({ ...s, dayTankL: e.target.value }))} />
            </label>
            <label>{t(locale, 'backupPower.form.fuelItem')}
              <select value={specForm.fuelItemId} onChange={(e) => setSpecForm((s) => ({ ...s, fuelItemId: e.target.value }))}>
                <option value="">{t(locale, 'common.none')}</option>
                {overview?.fuelItems.map((fi) => (
                  <option key={fi.id} value={fi.id}>
                    {fi.code} · {fi.name} ({fi.availableLitres != null ? `${num(fi.availableLitres, locale)} L` : fi.uomCode})
                  </option>
                ))}
              </select>
            </label>
            <label>{t(locale, 'backupPower.form.fuelTank')}
              <select value={specForm.fuelTankId} onChange={(e) => setSpecForm((s) => ({ ...s, fuelTankId: e.target.value }))}>
                <option value="">{t(locale, 'common.none')}</option>
                {overview?.fuelTanks.map((ft) => (
                  <option key={ft.id} value={ft.id}>
                    {ft.code} · {ft.name}
                  </option>
                ))}
              </select>
            </label>
            <label>{t(locale, 'backupPower.form.targetRuntime')}
              <input type="number" min="0.1" step="any" value={specForm.targetRuntime} onChange={(e) => setSpecForm((s) => ({ ...s, targetRuntime: e.target.value }))} />
            </label>
            <label>{t(locale, 'backupPower.form.drillIntervalDays')}
              <input type="number" min="1" step="1" value={specForm.drillIntervalDays} onChange={(e) => setSpecForm((s) => ({ ...s, drillIntervalDays: e.target.value }))} />
            </label>
            <label className="form-span">{t(locale, 'backupPower.form.notes')}
              <input maxLength={1000} value={specForm.notes} onChange={(e) => setSpecForm((s) => ({ ...s, notes: e.target.value }))} />
            </label>
            <div className="form-span flex gap-2">
              <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
              <Button disabled={busy} onClick={() => setActiveForm(null)}>{t(locale, 'backupPower.action.close')}</Button>
            </div>
          </form>
        </Card>
      )}

      {activeForm?.kind === 'link' && overview && (
        <Card className="space-y-3 p-4">
          <SectionHeader title={t(locale, 'backupPower.action.linkAsset')} />
          <form className="form-grid" onSubmit={(e) => void submitLink(e)}>
            <label>{t(locale, 'backupPower.col.generator')}
              <select
                required
                value={linkForm.generatorId}
                onChange={(e) => setLinkForm((s) => ({ ...s, generatorId: e.target.value }))}
              >
                {overview.generators.filter((g) => g.equipmentStatus !== 'retired').map((g) => (
                  <option key={g.equipmentId} value={g.equipmentId}>{g.code} · {g.name}</option>
                ))}
              </select>
            </label>
            <label>{t(locale, 'backupPower.form.assetType')}
              <select
                value={linkForm.assetType}
                onChange={(e) => setLinkForm((s) => ({ ...s, assetType: e.target.value as BackupAssetType, assetId: '' }))}
              >
                {(['cold_room', 'water_unit', 'pump'] as const).map((ty) => (
                  <option key={ty} value={ty}>{t(locale, `backupPower.assetType.${ty}`)}</option>
                ))}
              </select>
            </label>
            <label>{t(locale, 'backupPower.form.asset')}
              <select
                required
                value={linkForm.assetId}
                onChange={(e) => setLinkForm((s) => ({ ...s, assetId: e.target.value }))}
              >
                <option value="">{t(locale, 'common.none')}</option>
                {overview.linkableAssets
                  .filter((a) => a.assetType === linkForm.assetType)
                  .map((a) => (
                    <option key={a.assetId} value={a.assetId}>
                      {a.code} · {a.name}{a.linked ? ` ${t(locale, 'backupPower.form.alreadyLinked')}` : ''}
                    </option>
                  ))}
              </select>
            </label>
            <label>{t(locale, 'backupPower.form.backupRole')}
              <select
                value={linkForm.backupRole}
                onChange={(e) => setLinkForm((s) => ({ ...s, backupRole: e.target.value as BackupRole }))}
              >
                <option value="primary">{t(locale, 'backupPower.role.primary')}</option>
                <option value="secondary">{t(locale, 'backupPower.role.secondary')}</option>
              </select>
            </label>
            <label>{t(locale, 'backupPower.form.estimatedLoadKw')}
              <input type="number" min="0.001" step="any" value={linkForm.estimatedLoadKw} onChange={(e) => setLinkForm((s) => ({ ...s, estimatedLoadKw: e.target.value }))} />
            </label>
            <label>{t(locale, 'backupPower.form.transferPriority')}
              <input type="number" min="1" max="99" step="1" value={linkForm.transferPriority} onChange={(e) => setLinkForm((s) => ({ ...s, transferPriority: e.target.value }))} />
            </label>
            <label className="form-span">{t(locale, 'backupPower.form.notes')}
              <input maxLength={500} value={linkForm.notes} onChange={(e) => setLinkForm((s) => ({ ...s, notes: e.target.value }))} />
            </label>
            <div className="form-span flex gap-2">
              <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
              <Button disabled={busy} onClick={() => setActiveForm(null)}>{t(locale, 'backupPower.action.close')}</Button>
            </div>
          </form>
        </Card>
      )}

      {activeForm?.kind === 'drill' && activeGen && (
        <Card className="space-y-3 p-4">
          <SectionHeader title={`${t(locale, 'backupPower.action.logDrill')} · ${activeGen.code}`} />
          <form className="form-grid" onSubmit={(e) => void submitDrill(e)}>
            <label>{t(locale, 'backupPower.form.drillAt')}
              <input type="datetime-local" required value={drillForm.drillAt} onChange={(e) => setDrillForm((s) => ({ ...s, drillAt: e.target.value }))} />
            </label>
            <label>{t(locale, 'backupPower.form.outcome')}
              <select value={drillForm.outcome} onChange={(e) => setDrillForm((s) => ({ ...s, outcome: e.target.value as DrillOutcome }))}>
                <option value="pass">{t(locale, 'backupPower.outcome.pass')}</option>
                <option value="pass_with_issues">{t(locale, 'backupPower.outcome.pass_with_issues')}</option>
                <option value="fail">{t(locale, 'backupPower.outcome.fail')}</option>
              </select>
            </label>
            <label>{t(locale, 'backupPower.form.transferTimeSec')}
              <input type="number" min="0" step="1" value={drillForm.transferTimeSec} onChange={(e) => setDrillForm((s) => ({ ...s, transferTimeSec: e.target.value }))} />
            </label>
            <label>{t(locale, 'backupPower.form.durationMin')}
              <input type="number" min="1" step="1" value={drillForm.durationMin} onChange={(e) => setDrillForm((s) => ({ ...s, durationMin: e.target.value }))} />
            </label>
            <label>{t(locale, 'backupPower.form.loadTestedKw')}
              <input type="number" min="0.01" step="any" value={drillForm.loadTestedKw} onChange={(e) => setDrillForm((s) => ({ ...s, loadTestedKw: e.target.value }))} />
            </label>
            <label>{t(locale, 'backupPower.form.fuelBeforeL')}
              <input type="number" min="0" step="any" value={drillForm.fuelBeforeL} onChange={(e) => setDrillForm((s) => ({ ...s, fuelBeforeL: e.target.value }))} />
            </label>
            <label>{t(locale, 'backupPower.form.fuelAfterL')}
              <input type="number" min="0" step="any" value={drillForm.fuelAfterL} onChange={(e) => setDrillForm((s) => ({ ...s, fuelAfterL: e.target.value }))} />
            </label>
            {activeGen.linkedAssets.length > 0 && (
              <div className="form-span space-y-1">
                <div className="text-sm font-medium">{t(locale, 'backupPower.form.testedAssets')}</div>
                <div className="flex flex-wrap gap-3">
                  {activeGen.linkedAssets.map((l) => {
                    const key = `${l.assetType}:${l.assetId}`
                    const checked = drillForm.testedKeys.includes(key)
                    return (
                      <label key={key} className="inline-flex items-center gap-1.5 text-sm">
                        <input
                          type="checkbox"
                          checked={checked}
                          onChange={(e) => setDrillForm((s) => ({
                            ...s,
                            testedKeys: e.target.checked
                              ? [...s.testedKeys, key]
                              : s.testedKeys.filter((x) => x !== key),
                          }))}
                        />
                        {l.assetCode ?? l.assetId} · {l.assetName}
                      </label>
                    )
                  })}
                </div>
              </div>
            )}
            <label className="form-span">{t(locale, 'backupPower.form.issuesFound')}
              <textarea
                maxLength={2000}
                required={drillForm.outcome !== 'pass'}
                value={drillForm.issuesFound}
                onChange={(e) => setDrillForm((s) => ({ ...s, issuesFound: e.target.value }))}
              />
            </label>
            <label className="form-span">{t(locale, 'backupPower.form.notes')}
              <input maxLength={2000} value={drillForm.notes} onChange={(e) => setDrillForm((s) => ({ ...s, notes: e.target.value }))} />
            </label>
            <div className="form-span flex gap-2">
              <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
              <Button disabled={busy} onClick={() => setActiveForm(null)}>{t(locale, 'backupPower.action.close')}</Button>
            </div>
          </form>
        </Card>
      )}

      {activeForm?.kind === 'history' && activeGen && (
        <Card className="space-y-3 p-4">
          <div className="flex items-center justify-between">
            <SectionHeader title={`${t(locale, 'backupPower.specHistory.heading')} · ${activeGen.code}`} />
            <Button onClick={() => setActiveForm(null)}>{t(locale, 'backupPower.action.close')}</Button>
          </div>
          {specHistory.length === 0 ? (
            <EmptyState>{t(locale, 'backupPower.specHistory.empty')}</EmptyState>
          ) : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'backupPower.form.effectiveFrom')}</th>
                  <th>{t(locale, 'backupPower.form.ratedKva')}</th>
                  <th>{t(locale, 'backupPower.form.ratedKw')}</th>
                  <th>{t(locale, 'backupPower.form.burnRate')}</th>
                  <th>{t(locale, 'backupPower.form.targetRuntime')}</th>
                  <th>{t(locale, 'backupPower.form.drillIntervalDays')}</th>
                  <th>{t(locale, 'backupPower.form.notes')}</th>
                </tr>
              </thead>
              <tbody>
                {specHistory.map((v) => (
                  <tr key={v.id}>
                    <td>{fmtDate(v.effectiveFrom, locale)}</td>
                    <td>{v.ratedKva ?? '—'}</td>
                    <td>{v.ratedKw ?? '—'}</td>
                    <td>{v.fuelConsumptionLPerHr ?? '—'}</td>
                    <td>{v.targetRuntimeHours ?? '—'}</td>
                    <td>{v.drillIntervalDays ?? '—'}</td>
                    <td>{v.notes ?? '—'}</td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}
        </Card>
      )}

      {loading && !overview ? (
        <Card className="p-6 text-center muted">{t(locale, 'ui.loading')}</Card>
      ) : overview ? (
        <BackupPowerView
          overview={overview}
          locale={locale}
          canManage={canManage}
          busy={busy}
          onOpenForm={openForm}
          onUnlink={(gen, id, label) => void handleUnlink(gen, id, label)}
          drillFilter={drillFilter}
          onDrillFilterChange={setDrillFilter}
        />
      ) : null}
    </div>
  )
}
