import type { Alert, Farm, ZoneSummary } from '../types/api'

export interface QueueItem { alert: Alert; farmId: string; zoneCode: string; zoneName: string }

const SEV: Record<Alert['severity'], number> = { CRITICAL: 3, WARNING: 2, INFO: 1 }

/** Most urgent first: severity, then untouched (OPEN) before ACKNOWLEDGED, then most recently seen. */
export function sortQueue(items: QueueItem[]): QueueItem[] {
  return [...items]
    .filter((i) => i.alert.status !== 'RESOLVED')
    .sort((a, b) =>
      SEV[b.alert.severity] - SEV[a.alert.severity] ||
      (a.alert.status === 'OPEN' ? 0 : 1) - (b.alert.status === 'OPEN' ? 0 : 1) ||
      b.alert.lastSeenDate.localeCompare(a.alert.lastSeenDate))
}

export function buildQueue(alerts: Alert[], zones: ZoneSummary[], farms: Farm[] = []): QueueItem[] {
  const farmById = new Map(farms.map((f) => [f.id, f]))
  const byId = new Map(zones.map((z) => [z.id, z]))
  return sortQueue(alerts.flatMap((alert) => {
    if (alert.zoneId === null) {
      const f = farmById.get(alert.farmId ?? '')
      // no zone to name, so the row carries the farm's name
      return f ? [{ alert, farmId: f.id, zoneCode: f.name, zoneName: f.name }] : []
    }
    const z = byId.get(alert.zoneId)
    return z ? [{ alert, farmId: z.farmId, zoneCode: z.code, zoneName: z.name }] : []
  }))
}

export default function ActionQueue({ items, canAct, onOpen, onAck, onResolve }: {
  items: QueueItem[]
  canAct: (farmId: string) => boolean
  onOpen: (zoneId: string) => void
  onAck: (item: QueueItem) => void
  onResolve: (item: QueueItem) => void
}) {
  return (
    <div className="queue">
      <h3 className="pane-title">Action queue ({items.length})</h3>
      {items.length === 0 && <p className="muted" style={{ padding: '0 14px' }}>Nothing needs attention.</p>}
      {items.map((i) => (
        <div key={i.alert.id} className="qitem" onClick={() => { if (i.alert.zoneId) onOpen(i.alert.zoneId) }}
          style={i.alert.zoneId ? undefined : { cursor: 'default' }}>
          <span className={`badge ${i.alert.severity}`}>{i.alert.severity}</span>
          <span className={`badge ${i.alert.status}`}>{i.alert.status}</span>
          <strong>{i.zoneCode}</strong> {i.alert.code}
          <div className="meta">{i.alert.message}</div>
          {canAct(i.farmId) && (
            <div onClick={(e) => e.stopPropagation()}>
              {i.alert.status === 'OPEN' && <button onClick={() => onAck(i)}>Acknowledge</button>}{' '}
              <button onClick={() => onResolve(i)}>Resolve</button>
            </div>
          )}
        </div>
      ))}
    </div>
  )
}
