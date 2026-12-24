import { useCallback, useEffect, useState } from 'react'
import { api, getUserId } from '../api/client'
import { t, type Locale } from '../i18n'
import type { Alert, AlertTransition } from '../types/api'
import AlertHistory from './AlertHistory'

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
    <div className="card">
      <label style={{ flexDirection: 'row', gap: 6 }}>
        <input type="checkbox" checked={showResolved} onChange={(e) => setShowResolved(e.target.checked)} /> {t(locale, 'alerts.includeResolved')}
      </label>
      {err && <div className="error">{err}</div>}
      {alerts.length === 0 ? <p className="muted">{t(locale, 'alerts.empty')}</p> : (
        <table>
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
                <td><span className={`badge ${a.severity}`}>{a.severity}</span></td>
                <td>{a.code}<div className="muted">{a.message}</div></td>
                <td><span className={`badge ${a.status}`}>{a.status}</span></td>
                <td>{a.firstSeenDate} → {a.lastSeenDate} ({a.occurrenceCount}×)</td>
                <td>
                  <button onClick={() => setHistoryOf(a)}>{t(locale, 'alerts.history')}</button>{' '}
                  {canAct && a.status === 'OPEN' && <button onClick={() => act(() => api.acknowledge(farmId, a.id))}>{t(locale, 'alerts.acknowledge')}</button>}{' '}
                  {canAct && a.status !== 'RESOLVED' && <button onClick={() => act(() => api.resolve(farmId, a.id))}>{t(locale, 'alerts.resolve')}</button>}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {historyOf && <AlertHistory code={historyOf.code} transitions={transitions} currentUserId={userId}
        error={historyErr} locale={locale} onClose={() => setHistoryOf(null)} />}
    </div>
  )
}
