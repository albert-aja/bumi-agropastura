import { useCallback, useEffect, useState } from 'react'
import { api } from '../api/client'
import type { Alert } from '../types/api'

export default function AlertsPanel({ farmId, zoneId, canAct, refreshKey, onChanged }: {
  farmId: string
  zoneId: string
  canAct: boolean
  refreshKey: number
  onChanged: () => void
}) {
  const [alerts, setAlerts] = useState<Alert[]>([])
  const [showResolved, setShowResolved] = useState(false)
  const [err, setErr] = useState('')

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
        <input type="checkbox" checked={showResolved} onChange={(e) => setShowResolved(e.target.checked)} /> include resolved
      </label>
      {err && <div className="error">{err}</div>}
      {alerts.length === 0 ? <p className="muted">No alerts.</p> : (
        <table>
          <thead><tr><th>Severity</th><th>Code</th><th>Status</th><th>Seen</th><th /></tr></thead>
          <tbody>
            {alerts.map((a) => (
              <tr key={a.id}>
                <td><span className={`badge ${a.severity}`}>{a.severity}</span></td>
                <td>{a.code}<div className="muted">{a.message}</div></td>
                <td><span className={`badge ${a.status}`}>{a.status}</span></td>
                <td>{a.firstSeenDate} → {a.lastSeenDate} ({a.occurrenceCount}×)</td>
                <td>
                  {canAct && a.status === 'OPEN' && <button onClick={() => act(() => api.acknowledge(farmId, a.id))}>Acknowledge</button>}{' '}
                  {canAct && a.status !== 'RESOLVED' && <button onClick={() => act(() => api.resolve(farmId, a.id))}>Resolve</button>}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </div>
  )
}
