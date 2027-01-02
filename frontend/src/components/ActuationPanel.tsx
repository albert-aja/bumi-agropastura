import { useCallback, useEffect, useState } from 'react'
import { AlertOctagon, Power, ShieldAlert, Zap } from 'lucide-react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { formatEnumLabel } from '../lib/format'
import { fmtNum } from '../lib/locale'
import type { ActuationOverview, ActuationRule } from '../types/actuation'
import type { Farm, ZoneSummary } from '../types/api'
import {
  Badge,
  Button,
  Card,
  EmptyState,
  KpiCard,
  Notice,
  SectionHeader,
  TableCard,
  useToast,
} from './ui'

const ACTION_OPTIONS = [
  'sprinkler_on',
  'sprinkler_off',
  'valve_open',
  'valve_close',
  'pump_on',
  'pump_off',
  'fan_on',
  'fan_off',
] as const

function fmtTime(iso: string | null | undefined, locale: Locale): string {
  if (!iso) return '—'
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return '—'
  return d.toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB', { dateStyle: 'short', timeStyle: 'short' })
}

function makeKey(): string {
  return typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
    ? crypto.randomUUID()
    : `act-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}

export function ActuationView({
  farmName,
  zones,
  overview,
  error = '',
  busy = false,
  confirmEstop = false,
  confirmCommand = false,
  locale,
  onRequestEstop,
  onConfirmEstop,
  onCancelEstop,
  onToggleRule,
  onRequestDispatch,
  onConfirmDispatch,
  onCancelDispatch,
  selectedZoneId,
  onZoneChange,
  selectedAction,
  onActionChange,
  runtimeSec,
  onRuntimeChange,
  note,
  onNoteChange,
}: {
  farmName: string
  zones: ZoneSummary[]
  overview: ActuationOverview | null
  error?: string
  busy?: boolean
  confirmEstop?: boolean
  confirmCommand?: boolean
  locale: Locale
  onRequestEstop: () => void
  onConfirmEstop: () => void
  onCancelEstop: () => void
  onToggleRule: (rule: ActuationRule) => void
  onRequestDispatch: () => void
  onConfirmDispatch: () => void
  onCancelDispatch: () => void
  selectedZoneId: string
  onZoneChange: (id: string) => void
  selectedAction: string
  onActionChange: (action: string) => void
  runtimeSec: string
  onRuntimeChange: (val: string) => void
  note: string
  onNoteChange: (val: string) => void
}) {
  const status = overview?.status ?? null

  return (
    <section className="page space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-2">
          <SectionHeader title={t(locale, 'actuation.heading', { farm: farmName })} />
          <Badge tone="CRITICAL">{t(locale, 'actuation.nonAdvisoryBadge')}</Badge>
          {status?.emergencyStopActive && (
            <Badge tone="CRITICAL">{t(locale, 'actuation.estopActiveBadge')}</Badge>
          )}
        </div>
        <Button
          type="button"
          variant="primary"
          icon={AlertOctagon}
          disabled={busy}
          onClick={onRequestEstop}
        >
          {t(locale, 'actuation.emergencyStop')}
        </Button>
      </div>

      <Notice tone="warn">
        <span className="inline-flex items-center gap-2">
          <ShieldAlert size={16} aria-hidden />
          {t(locale, 'actuation.warningBanner', { mode: status?.publisherMode ?? '—' })}
        </span>
      </Notice>

      {error && <Notice tone="error">{error}</Notice>}

      {confirmEstop && (
        <Card className="space-y-3">
          <Notice tone="error">{t(locale, 'actuation.confirmEstopPrompt')}</Notice>
          <div className="flex flex-wrap gap-2">
            <Button type="button" variant="primary" disabled={busy} onClick={onConfirmEstop}>
              {t(locale, 'actuation.confirmEstopButton')}
            </Button>
            <Button type="button" variant="secondary" disabled={busy} onClick={onCancelEstop}>
              {t(locale, 'common.cancel')}
            </Button>
          </div>
        </Card>
      )}

      <div className="kpi-grid">
        <KpiCard icon={Zap} label={t(locale, 'actuation.kpiActiveRules')} value={status ? status.activeRuleCount : '—'} />
        <KpiCard icon={Power} label={t(locale, 'actuation.kpiCommands')} value={status ? status.totalCommandCount : '—'} />
        <KpiCard
          icon={ShieldAlert}
          tone={status && status.blockedCommandCount > 0 ? 'warn' : 'ok'}
          label={t(locale, 'actuation.kpiBlocked')}
          value={status ? status.blockedCommandCount : '—'}
        />
        <KpiCard
          icon={AlertOctagon}
          tone={status && status.feedbackAnomalyCount > 0 ? 'bad' : 'ok'}
          label={t(locale, 'actuation.kpiFeedbackAnomalies')}
          value={status ? status.feedbackAnomalyCount : '—'}
        />
      </div>

      <Card className="space-y-3">
        <h3 className="m-0 text-base font-semibold">{t(locale, 'actuation.manualTitle')}</h3>
        <div className="grid gap-3 md:grid-cols-4">
          <label className="text-xs font-medium space-y-1">
            <span>{t(locale, 'actuation.colZone')}</span>
            <select
              className="w-full rounded border px-2 py-1.5 text-sm"
              style={{ borderColor: 'var(--c-line)', background: 'var(--c-card)', color: 'var(--c-ink)' }}
              value={selectedZoneId}
              onChange={(e) => onZoneChange(e.target.value)}
            >
              <option value="">{t(locale, 'actuation.anyZone')}</option>
              {zones.map((z) => (
                <option key={z.id} value={z.id}>{z.code} · {z.name}</option>
              ))}
            </select>
          </label>
          <label className="text-xs font-medium space-y-1">
            <span>{t(locale, 'actuation.colAction')}</span>
            <select
              className="w-full rounded border px-2 py-1.5 text-sm"
              style={{ borderColor: 'var(--c-line)', background: 'var(--c-card)', color: 'var(--c-ink)' }}
              value={selectedAction}
              onChange={(e) => onActionChange(e.target.value)}
            >
              {ACTION_OPTIONS.map((act) => (
                <option key={act} value={act}>{formatEnumLabel(act, locale)}</option>
              ))}
            </select>
          </label>
          <label className="text-xs font-medium space-y-1">
            <span>{t(locale, 'actuation.maxRuntimeLabel')}</span>
            <input
              type="number"
              min={1}
              max={3600}
              className="w-full rounded border px-2 py-1.5 text-sm"
              style={{ borderColor: 'var(--c-line)', background: 'var(--c-card)', color: 'var(--c-ink)' }}
              value={runtimeSec}
              onChange={(e) => onRuntimeChange(e.target.value)}
            />
          </label>
          <label className="text-xs font-medium space-y-1">
            <span>{t(locale, 'actuation.noteLabel')}</span>
            <input
              type="text"
              className="w-full rounded border px-2 py-1.5 text-sm"
              style={{ borderColor: 'var(--c-line)', background: 'var(--c-card)', color: 'var(--c-ink)' }}
              value={note}
              onChange={(e) => onNoteChange(e.target.value)}
            />
          </label>
        </div>

        {!confirmCommand ? (
          <div>
            <Button type="button" variant="primary" disabled={busy} onClick={onRequestDispatch}>
              {t(locale, 'actuation.dispatchButton')}
            </Button>
          </div>
        ) : (
          <div className="space-y-2 rounded border p-3" style={{ borderColor: 'var(--c-line)', background: 'var(--c-subtle)' }}>
            <p className="m-0 text-sm font-medium">
              {t(locale, 'actuation.confirmDispatchPrompt', {
                action: formatEnumLabel(selectedAction, locale),
                runtime: runtimeSec || '—',
              })}
            </p>
            <div className="flex flex-wrap gap-2">
              <Button type="button" variant="primary" disabled={busy} onClick={onConfirmDispatch}>
                {t(locale, 'actuation.confirmDispatchButton')}
              </Button>
              <Button type="button" variant="secondary" disabled={busy} onClick={onCancelDispatch}>
                {t(locale, 'common.cancel')}
              </Button>
            </div>
          </div>
        )}
      </Card>

      <Card className="space-y-3">
        <h3 className="m-0 text-base font-semibold">{t(locale, 'actuation.rulesTitle')}</h3>
        {!overview ? (
          <p className="muted m-0">{t(locale, 'common.loading')}</p>
        ) : overview.rules.length === 0 ? (
          <EmptyState>{t(locale, 'actuation.rulesEmpty')}</EmptyState>
        ) : (
          <TableCard>
            <thead>
              <tr>
                <th>{t(locale, 'actuation.colRule')}</th>
                <th>{t(locale, 'actuation.colCondition')}</th>
                <th>{t(locale, 'actuation.colAction')}</th>
                <th>{t(locale, 'actuation.colGuards')}</th>
                <th>{t(locale, 'actuation.colStatus')}</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {overview.rules.map((rule) => (
                <tr key={rule.id}>
                  <td className="font-medium">{rule.name}</td>
                  <td className="tabular-nums text-xs">
                    {rule.channel} {rule.operator.toUpperCase()} {fmtNum(rule.thresholdValue, locale)}
                  </td>
                  <td>{formatEnumLabel(rule.actionType, locale)}</td>
                  <td className="tabular-nums text-xs muted">
                    {t(locale, 'actuation.guardsSummary', {
                      debounce: rule.debounceSec,
                      cooldown: rule.cooldownSec,
                      runtime: rule.maxRuntimeSec,
                    })}
                  </td>
                  <td>
                    <Badge tone={rule.enabled ? 'WARNING' : 'nodata'}>
                      {rule.enabled ? t(locale, 'actuation.enabled') : t(locale, 'actuation.disabled')}
                    </Badge>
                  </td>
                  <td>
                    <Button type="button" variant="secondary" disabled={busy} onClick={() => onToggleRule(rule)}>
                      {rule.enabled ? t(locale, 'actuation.disable') : t(locale, 'actuation.enable')}
                    </Button>
                  </td>
                </tr>
              ))}
            </tbody>
          </TableCard>
        )}
      </Card>

      <Card className="space-y-3">
        <h3 className="m-0 text-base font-semibold">{t(locale, 'actuation.logTitle')}</h3>
        {!overview ? (
          <p className="muted m-0">{t(locale, 'common.loading')}</p>
        ) : overview.commands.length === 0 ? (
          <EmptyState>{t(locale, 'actuation.logEmpty')}</EmptyState>
        ) : (
          <TableCard>
            <thead>
              <tr>
                <th>{t(locale, 'actuation.colTime')}</th>
                <th>{t(locale, 'actuation.colAction')}</th>
                <th>{t(locale, 'actuation.colSource')}</th>
                <th>{t(locale, 'actuation.colRuntime')}</th>
                <th>{t(locale, 'actuation.colStatus')}</th>
                <th>{t(locale, 'actuation.colReason')}</th>
              </tr>
            </thead>
            <tbody>
              {overview.commands.map((cmd) => (
                <tr key={cmd.id}>
                  <td className="tabular-nums text-xs">{fmtTime(cmd.createdAt, locale)}</td>
                  <td className="font-medium">{formatEnumLabel(cmd.actionType, locale)}</td>
                  <td>{formatEnumLabel(cmd.triggerSource, locale)}</td>
                  <td className="tabular-nums text-xs">{cmd.maxRuntimeSec != null ? `${cmd.maxRuntimeSec}s` : '—'}</td>
                  <td>
                    <Badge tone={cmd.statusAtIssue === 'issued' ? 'OK' : cmd.statusAtIssue === 'blocked' ? 'WARNING' : 'CRITICAL'}>
                      {formatEnumLabel(cmd.statusAtIssue, locale)}
                    </Badge>
                  </td>
                  <td className="text-xs muted">{cmd.blockReason ? formatEnumLabel(cmd.blockReason, locale) : cmd.note ?? '—'}</td>
                </tr>
              ))}
            </tbody>
          </TableCard>
        )}
      </Card>
    </section>
  )
}

export default function ActuationPanel({
  farm,
  zones,
  locale,
}: {
  farm: Farm
  zones: ZoneSummary[]
  locale: Locale
}) {
  const toast = useToast()
  const [overview, setOverview] = useState<ActuationOverview | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [confirmEstop, setConfirmEstop] = useState(false)
  const [confirmCommand, setConfirmCommand] = useState(false)
  const [selectedZoneId, setSelectedZoneId] = useState('')
  const [selectedAction, setSelectedAction] = useState<string>('sprinkler_on')
  const [runtimeSec, setRuntimeSec] = useState('300')
  const [note, setNote] = useState('')

  const load = useCallback(() => {
    api.actuationOverview(farm.id)
      .then((data) => {
        setOverview(data)
        setError('')
      })
      .catch((e: unknown) => setError(e instanceof Error ? e.message : String(e)))
  }, [farm.id])

  useEffect(() => {
    load()
  }, [load])

  const handleToggleRule = async (rule: ActuationRule) => {
    setBusy(true)
    setError('')
    try {
      await api.toggleActuationRule(farm.id, rule.id, !rule.enabled)
      load()
      toast.success(rule.enabled ? t(locale, 'actuation.ruleDisabledToast') : t(locale, 'actuation.ruleEnabledToast'))
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }

  const handleConfirmDispatch = async () => {
    setBusy(true)
    setError('')
    try {
      await api.dispatchActuationCommand(
        farm.id,
        {
          zoneId: selectedZoneId || null,
          actionType: selectedAction,
          maxRuntimeSec: selectedAction.endsWith('_off') || selectedAction.endsWith('_close') ? null : Number(runtimeSec || 300),
          note: note.trim() || null,
        },
        makeKey(),
      )
      setConfirmCommand(false)
      setNote('')
      load()
      toast.success(t(locale, 'actuation.commandIssuedToast'))
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }

  const handleConfirmEstop = async () => {
    setBusy(true)
    setError('')
    try {
      await api.actuationEmergencyStop(farm.id, { reason: 'Operator triggered emergency stop' }, makeKey())
      setConfirmEstop(false)
      load()
      toast.success(t(locale, 'actuation.estopIssuedToast'))
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }

  return (
    <ActuationView
      farmName={farm.name}
      zones={zones}
      overview={overview}
      error={error}
      busy={busy}
      confirmEstop={confirmEstop}
      confirmCommand={confirmCommand}
      locale={locale}
      onRequestEstop={() => setConfirmEstop(true)}
      onConfirmEstop={() => void handleConfirmEstop()}
      onCancelEstop={() => setConfirmEstop(false)}
      onToggleRule={(r) => void handleToggleRule(r)}
      onRequestDispatch={() => setConfirmCommand(true)}
      onConfirmDispatch={() => void handleConfirmDispatch()}
      onCancelDispatch={() => setConfirmCommand(false)}
      selectedZoneId={selectedZoneId}
      onZoneChange={setSelectedZoneId}
      selectedAction={selectedAction}
      onActionChange={setSelectedAction}
      runtimeSec={runtimeSec}
      onRuntimeChange={setRuntimeSec}
      note={note}
      onNoteChange={setNote}
    />
  )
}
