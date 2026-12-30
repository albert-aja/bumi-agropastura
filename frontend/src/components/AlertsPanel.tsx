import { alertText } from '../lib/alertText'
import { getPlaybook, type AlertPlaybook } from '../lib/alertPlaybooks'
import { fmtDate } from '../lib/locale'
import { useCallback, useEffect, useState, useRef } from 'react'
import { api, getUserId } from '../api/client'
import { t, type Locale } from '../i18n'
import type { Alert, AlertTransition } from '../types/api'
import { TraceButton } from './TraceDrawer'
import AlertActionDialog from './AlertActionDialog'
import AlertHistory from './AlertHistory'
import UnconfirmedNotice from './UnconfirmedNotice'
import { BellOff } from 'lucide-react'
import { Badge, Button, Card, EmptyState, Notice, Pagination, TableCard, useToast } from './ui'
import { formatEnumLabel } from '../lib/format'
import { createLatest } from '../lib/loads'
import { DEFAULT_PAGE_SIZE } from '../lib/paging'

export function AlertPlaybookBlock({
  playbook,
  locale,
  canCreateWorkOrder,
  busy = false,
  created = false,
  onCreateWorkOrder,
}: {
  playbook: AlertPlaybook
  locale: Locale
  canCreateWorkOrder: boolean
  busy?: boolean
  created?: boolean
  onCreateWorkOrder: () => void
}) {
  return (
    <details className="mt-2 rounded border p-2 text-xs">
      <summary className="cursor-pointer font-semibold">
        {t(locale, 'playbook.toggle')} — {playbook.title[locale]}
      </summary>
      <div className="mt-2 space-y-2">
        <p className="muted">{t(locale, 'playbook.disclaimer')}</p>
        <ol className="list-decimal space-y-1 pl-5">
          {playbook.steps[locale].map((step, i) => (
            <li key={i}>{step}</li>
          ))}
        </ol>
        <div className="flex flex-wrap items-center gap-3 pt-1">
          <a href="#/help" className="underline">{t(locale, 'playbook.openEncyclopedia')}</a>
          {canCreateWorkOrder && (
            created ? (
              <Badge tone="ok">{t(locale, 'playbook.workOrderCreated')}</Badge>
            ) : (
              <Button disabled={busy} onClick={onCreateWorkOrder}>
                {t(locale, 'playbook.createWorkOrder')}
              </Button>
            )
          )}
        </div>
      </div>
    </details>
  )
}

export default function AlertsPanel({ farmId, zoneId, canTrace = true, canAct, refreshKey, onChanged, onOpenDiagnostic, locale = 'en' }: {
  farmId: string
  zoneId: string
  /** false hides the trace button: opening a trace needs the water scope */
  canTrace?: boolean
  canAct: boolean
  refreshKey: number
  onChanged: () => void
  onOpenDiagnostic?: (kind: 'dewpoint' | 'residual') => void
  locale?: Locale
}) {
  const [alerts, setAlerts] = useState<Alert[]>([])
  const [showResolved, setShowResolved] = useState(false)
  const [searchInput, setSearchInput] = useState('')
  const [searchQuery, setSearchQuery] = useState('')
  const [page, setPage] = useState(1)
  const [pageSize, setPageSize] = useState<number>(DEFAULT_PAGE_SIZE)
  const [totalCount, setTotalCount] = useState<number | null>(null)
  const [err, setErr] = useState('')
  const [historyOf, setHistoryOf] = useState<Alert | null>(null)
  const [transitions, setTransitions] = useState<AlertTransition[] | null>(null)
  const [historyErr, setHistoryErr] = useState('')
  const [userId, setUserId] = useState<string | null>(null)
  const [asking, setAsking] = useState<{ verb: 'acknowledge' | 'resolve'; alert: Alert } | null>(null)
  const [woBusyId, setWoBusyId] = useState<string | null>(null)
  const [woCreatedIds, setWoCreatedIds] = useState<Record<string, boolean>>({})
  const [alertsRequest] = useState(createLatest)
  const toast = useToast()
  const ask = (verb: 'acknowledge' | 'resolve', alert: Alert) => setAsking({ verb, alert })

  const createWorkOrder = async (a: Alert, pb: AlertPlaybook) => {
    setWoBusyId(a.id)
    setErr('')
    try {
      await api.createWorkOrder(farmId, {
        zoneId: a.zoneId ?? (zoneId || null),
        title: `${pb.title[locale]} (${formatEnumLabel(a.code, locale)})`.slice(0, 200),
        description: alertText(a, locale).slice(0, 2000),
        priority: a.severity === 'CRITICAL' ? 'high' : 'normal',
        checklist: pb.steps[locale].map((label) => ({ label: label.slice(0, 200), required: false })),
      })
      setWoCreatedIds((cur) => ({ ...cur, [a.id]: true }))
      toast.success(t(locale, 'playbook.workOrderCreated'))
      onChanged()
    } catch (e) {
      const m = String((e as Error).message)
      setErr(m)
      toast.error(m || t(locale, 'toast.error'))
    } finally {
      setWoBusyId(null)
    }
  }

  useEffect(() => {
    if (!historyOf) return
    let stale = false
    setTransitions(null)
    setHistoryErr('')
    Promise.all([api.alertTransitions(farmId, historyOf.id), getUserId()])
      .then(([rows, id]) => { if (!stale) { setTransitions(rows); setUserId(id) } })
      .catch((e) => { if (!stale) setHistoryErr(String(e.message ?? e)) })
    return () => { stale = true }
  }, [farmId, historyOf])

  // debounce search input before querying the server
  useEffect(() => {
    const timer = window.setTimeout(() => {
      setSearchQuery(searchInput.trim())
      setPage(1)
    }, 250)
    return () => window.clearTimeout(timer)
  }, [searchInput])

  // the previous zone's rows and history must not stay on screen under the new one
  useEffect(() => {
    setAlerts([])
    setTotalCount(null)
    setPage(1)
    setErr('')
    setHistoryOf(null)
  }, [farmId, zoneId])

  const load = useCallback(() => {
    const isLatest = alertsRequest.next()
    const offset = (page - 1) * pageSize
    api.alertsPage(farmId, {
      zoneId,
      includeResolved: showResolved,
      ...(searchQuery ? { q: searchQuery } : {}),
      limit: pageSize,
      offset,
    })
      .then((res) => {
        if (isLatest()) {
          setAlerts(res.items)
          setTotalCount(res.totalCount)
          setErr('')
        }
      })
      .catch((e) => {
        if (isLatest()) {
          setTotalCount(null)
          setErr(String(e.message ?? e))
        }
      })
  }, [farmId, zoneId, showResolved, searchQuery, page, pageSize, alertsRequest])
  useEffect(load, [load, refreshKey])
  // an action that finishes after a zone switch must reload the zone now shown, not the one it started on
  const loadRef = useRef(load)
  loadRef.current = load

  const act = async (fn: () => Promise<unknown>, successKey?: 'toast.acknowledged' | 'toast.resolved') => {
    setErr('')
    try {
      await fn()
      if (successKey) toast.success(t(locale, successKey))
      loadRef.current()
      onChanged()
    } catch (e) {
      const m = String((e as Error).message)
      setErr(m)
      toast.error(m || t(locale, 'toast.error'))
    }
  }

  const pages = totalCount == null ? 1 : Math.max(1, Math.ceil(totalCount / pageSize))

  return (
    <Card>
      <UnconfirmedNotice farmIds={[farmId]} prefixes={null} locale={locale} />
      <form
        className="filter-row mb-3"
        onSubmit={(e) => {
          e.preventDefault()
          setSearchQuery(searchInput.trim())
          setPage(1)
        }}
      >
        <input
          type="search"
          aria-label={t(locale, 'ui.search')}
          placeholder={t(locale, 'alerts.searchPlaceholder')}
          value={searchInput}
          onChange={(e) => setSearchInput(e.target.value)}
        />
        <Button type="submit">{t(locale, 'ui.search')}</Button>
        {searchInput && (
          <Button
            onClick={() => {
              setSearchInput('')
              setSearchQuery('')
              setPage(1)
            }}
          >
            {t(locale, 'alerts.clearSearch')}
          </Button>
        )}
        <label className="flex-row items-center gap-2">
          <input
            type="checkbox"
            checked={showResolved}
            onChange={(e) => {
              setShowResolved(e.target.checked)
              setPage(1)
            }}
          />{' '}
          {t(locale, 'alerts.includeResolved')}
        </label>
      </form>
      {err && <Notice tone="error">{err}</Notice>}
      {alerts.length === 0 ? <EmptyState icon={BellOff}>{t(locale, 'alerts.empty')}</EmptyState> : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'alerts.colSeverity')}</th>
              <th>{t(locale, 'alerts.colCode')}</th>
              <th>{t(locale, 'alerts.colStatus')}</th>
              <th>{t(locale, 'alerts.colSeen')}</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {alerts.map((a) => {
              const pb = getPlaybook(a.code)
              return (
              <tr key={a.id}>
                <td><Badge tone={a.severity}>{formatEnumLabel(a.severity, locale)}</Badge></td>
                <td>
                  <strong>{formatEnumLabel(a.code, locale)}</strong>
                  <div className="muted">{alertText(a, locale)}</div>
                  {pb && (
                    <AlertPlaybookBlock
                      playbook={pb}
                      locale={locale}
                      canCreateWorkOrder={canAct}
                      busy={woBusyId === a.id}
                      created={Boolean(woCreatedIds[a.id])}
                      onCreateWorkOrder={() => void createWorkOrder(a, pb)}
                    />
                  )}
                </td>
                <td><Badge tone={a.status}>{formatEnumLabel(a.status, locale)}</Badge></td>
                <td>{fmtDate(a.firstSeenDate, locale)} → {fmtDate(a.lastSeenDate, locale)} ({a.occurrenceCount}×)</td>
                <td>
                  <div className="table-actions">
                    <TraceButton farmId={farmId} runId={canTrace ? a.lastRunId : null} locale={locale} />
                    {onOpenDiagnostic && a.code === 'CONDENSATION_RISK' && (
                      <Button onClick={() => onOpenDiagnostic('dewpoint')}>
                        {t(locale, 'alerts.openDiagnosticChart')}
                      </Button>
                    )}
                    {onOpenDiagnostic && a.code === 'SENSOR_BIAS_SUSPECT' && (
                      <Button onClick={() => onOpenDiagnostic('residual')}>
                        {t(locale, 'alerts.openDiagnosticChart')}
                      </Button>
                    )}
                    <Button onClick={() => setHistoryOf(a)}>{t(locale, 'alerts.history')}</Button>
                    {canAct && a.status === 'OPEN' && <Button onClick={() => ask('acknowledge', a)}>{t(locale, 'alerts.acknowledge')}</Button>}
                    {canAct && a.status !== 'RESOLVED' && <Button onClick={() => ask('resolve', a)}>{t(locale, 'alerts.resolve')}</Button>}
                  </div>
                </td>
              </tr>
              )
            })}
          </tbody>
        </TableCard>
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
      {asking && (
        <AlertActionDialog
          alert={asking.alert}
          verb={asking.verb}
          locale={locale}
          onClose={() => setAsking(null)}
          onConfirm={(reason) => {
            const { verb, alert } = asking
            setAsking(null)
            void act(
              () => api[verb](farmId, alert.id, reason),
              verb === 'acknowledge' ? 'toast.acknowledged' : 'toast.resolved',
            )
          }}
        />
      )}
      {historyOf && <AlertHistory code={formatEnumLabel(historyOf.code, locale)} transitions={transitions} currentUserId={userId}
        error={historyErr} locale={locale} onClose={() => setHistoryOf(null)} />}
    </Card>
  )
}
