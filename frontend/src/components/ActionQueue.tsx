import { useState } from 'react'
import { CircleCheck } from 'lucide-react'
import { t, type Locale } from '../i18n'
import type { Alert, Farm, QueueAlert, ZoneSummary } from '../types/api'
import AlertActionDialog from './AlertActionDialog'
import QueueCard from './QueueCard'
import { Button, EmptyState } from './ui'

export interface QueueItem { alert: Alert; farmId: string; zoneCode: string; zoneName: string; runId?: string | null }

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

/** `canTrace` says who may open a calculation trace on a farm; the server asks for the water scope. */
export function buildQueue(alerts: QueueAlert[], zones: ZoneSummary[], farms: Farm[] = [],
  canTrace: (farmId: string) => boolean = () => true): QueueItem[] {
  const runFor = (farmId: string, runId: string | null) => (canTrace(farmId) ? runId : null)
  const farmById = new Map(farms.map((f) => [f.id, f]))
  const byId = new Map(zones.map((z) => [z.id, z]))
  return sortQueue(alerts.flatMap((alert) => {
    if (alert.zoneId === null) {
      const f = farmById.get(alert.farmId ?? '')
      // no zone to name, so the row carries the farm's name
      return f ? [{ alert, farmId: f.id, zoneCode: f.name, zoneName: f.name, runId: runFor(f.id, alert.lastRunId) }] : []
    }
    const z = byId.get(alert.zoneId)
    return z ? [{ alert, farmId: z.farmId, zoneCode: z.code, zoneName: z.name, runId: runFor(z.farmId, alert.lastRunId) }] : []
  }))
}

type Verb = 'ack' | 'resolve'

export default function ActionQueue({ items, canAct, onOpen, onAct, locale = 'en' }: {
  items: QueueItem[]
  canAct: (farmId: string) => boolean
  onOpen: (zoneId: string) => void
  onAct: (verb: Verb, item: QueueItem, reason?: string) => void
  locale?: Locale
}) {
  const [asking, setAsking] = useState<{ verb: Verb; item: QueueItem } | null>(null)
  const ask = (verb: Verb, item: QueueItem) => setAsking({ verb, item })
  return (
    <div className="queue-list">
      <h3 className="pane-title">{t(locale, 'queue.title')} ({items.length})</h3>
      {items.length === 0 && <EmptyState icon={CircleCheck}>{t(locale, 'queue.empty')}</EmptyState>}
      {items.map((i) => (
        <QueueCard
          key={i.alert.id}
          item={i}
          locale={locale}
          onOpen={onOpen}
          actions={canAct(i.farmId) ? (
            <>
              {i.alert.status === 'OPEN' && <Button onClick={() => ask('ack', i)}>{t(locale, 'queue.ack')}</Button>}
              <Button onClick={() => ask('resolve', i)}>{t(locale, 'queue.resolve')}</Button>
            </>
          ) : undefined}
        />
      ))}
      {asking && (
        <AlertActionDialog
          alert={asking.item.alert}
          verb={asking.verb === 'ack' ? 'acknowledge' : 'resolve'}
          place={asking.item.zoneCode}
          locale={locale}
          onClose={() => setAsking(null)}
          onConfirm={(reason) => {
            onAct(asking.verb, asking.item, reason)
            setAsking(null)
          }}
        />
      )}
    </div>
  )
}
