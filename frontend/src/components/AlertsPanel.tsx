import { needsReason } from '../lib/compliance'
import { alertText } from '../lib/alertText'
import { fmtDate } from '../lib/locale'
import { useCallback, useEffect, useState } from 'react'
import { api, getUserId } from '../api/client'
import { t, type Locale } from '../i18n'
import type { Alert, AlertTransition } from '../types/api'
import AlertHistory from './AlertHistory'
import { BellOff } from 'lucide-react'
import { Badge, Button, Card, EmptyState, Modal, Notice, TableCard } from './ui'
import { formatEnumLabel } from '../lib/format'

export default function AlertsPanel({ farmId, zoneId, canAct, refreshKey, onChanged, locale = 'en' }: {
  farmId: string
  zoneId: string
  canAct: boolean
  refreshKey: number
  onChanged: () => void
  locale?: Locale
}) {
  const [alerts, setAlerts] = useState<Alert[]>([])
  const [showResolved, setShowResolved] = useState(false)
  const [err, setErr] = useState('')
  const [historyOf, setHistoryOf] = useState<Alert | null>(null)
  const [transitions, setTransitions] = useState<AlertTransition[] | null>(null)
  const [historyErr, setHistoryErr] = useState('')
  const [userId, setUserId] = useState<string | null>(null)
  const [asking, setAsking] = useState<{ verb: 'acknowledge' | 'resolve'; alert: Alert } | null>(null)
  const [note, setNote] = useState('')
  const ask = (verb: 'acknowledge' | 'resolve', alert: Alert) => { setNote(''); setAsking({ verb, alert }) }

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

  const load = useCallback(() => {
    api.alerts(farmId, zoneId, showResolved).then(setAlerts).catch((e) => setErr(String(e.message ?? e)))
  }, [farmId, zoneId, showResolved])
  useEffect(load, [load, refreshKey])

  const act = async (fn: () => Promise<unknown>) => {
    setErr('')
    try { await fn(); load(); onChanged() } catch (e) { setErr(String((e as Error).message)) }
  }

  return (
    <Card>
      <label className="mb-3 flex-row items-center gap-2">
        <input type="checkbox" checked={showResolved} onChange={(e) => setShowResolved(e.target.checked)} /> {t(locale, 'alerts.includeResolved')}
      </label>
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
            {alerts.map((a) => (
              <tr key={a.id}>
                <td><Badge tone={a.severity}>{formatEnumLabel(a.severity, locale)}</Badge></td>
                <td><strong>{formatEnumLabel(a.code, locale)}</strong><div className="muted">{alertText(a, locale)}</div></td>
                <td><Badge tone={a.status}>{formatEnumLabel(a.status, locale)}</Badge></td>
                <td>{fmtDate(a.firstSeenDate, locale)} → {fmtDate(a.lastSeenDate, locale)} ({a.occurrenceCount}×)</td>
                <td>
                  <Button onClick={() => setHistoryOf(a)}>{t(locale, 'alerts.history')}</Button>{' '}
                  {canAct && a.status === 'OPEN' && <Button onClick={() => ask('acknowledge', a)}>{t(locale, 'alerts.acknowledge')}</Button>}{' '}
                  {canAct && a.status !== 'RESOLVED' && <Button onClick={() => ask('resolve', a)}>{t(locale, 'alerts.resolve')}</Button>}
                </td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}
      {asking && (
        <Modal title={t(locale, `alerts.${asking.verb}`)} closeLabel={t(locale, 'ui.cancel')} onClose={() => setAsking(null)}>
          <p className="muted mb-3"><strong>{formatEnumLabel(asking.alert.code, locale)}</strong> · {alertText(asking.alert, locale)}</p>
          <label>{t(locale, 'ui.note')}<textarea rows={3} value={note} onChange={(e) => setNote(e.target.value)} /></label>
          {needsReason(asking.alert.code, asking.verb) && !note.trim() && <p className="muted">{t(locale, 'alerts.reasonRequired')}</p>}
          <div className="mt-3 flex justify-end">
            <Button variant="primary" disabled={needsReason(asking.alert.code, asking.verb) && !note.trim()} onClick={() => {
              const { verb, alert } = asking
              setAsking(null)
              void act(() => api[verb](farmId, alert.id, note.trim() || undefined))
            }}>{t(locale, 'ui.confirm')}</Button>
          </div>
        </Modal>
      )}
      {historyOf && <AlertHistory code={formatEnumLabel(historyOf.code, locale)} transitions={transitions} currentUserId={userId}
        error={historyErr} locale={locale} onClose={() => setHistoryOf(null)} />}
    </Card>
  )
}
