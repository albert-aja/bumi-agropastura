import { REASONS, reasonText, type Reason } from '../lib/harvest'
import { needsReason } from '../lib/compliance'
import { alertText } from '../lib/alertText'
import { useState } from 'react'
import { CircleCheck } from 'lucide-react'
import { t, type Locale } from '../i18n'
import { formatEnumLabel } from '../lib/format'
import type { Alert, Farm, QueueAlert, ZoneSummary } from '../types/api'
import { Badge, Button, EmptyState, Modal } from './ui'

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

export function buildQueue(alerts: QueueAlert[], zones: ZoneSummary[], farms: Farm[] = []): QueueItem[] {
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

type Verb = 'ack' | 'resolve'

export default function ActionQueue({ items, canAct, onOpen, onAct, locale = 'en' }: {
  items: QueueItem[]
  canAct: (farmId: string) => boolean
  onOpen: (zoneId: string) => void
  onAct: (verb: Verb, item: QueueItem, reason?: string) => void
  locale?: Locale
}) {
  const [asking, setAsking] = useState<{ verb: Verb; item: QueueItem } | null>(null)
  const [note, setNote] = useState('')
  const [reasonCode, setReasonCode] = useState<Reason>('miscount')
  const ask = (verb: Verb, item: QueueItem) => { setNote(''); setReasonCode('miscount'); setAsking({ verb, item }) }
  const isHarvestResolve = asking?.verb === 'resolve' && asking.item.alert.code.startsWith('HARVEST_')
  const overdueBunches = (() => {
    const d = asking?.item.alert.details
    if (!d || typeof d !== 'object' || Array.isArray(d)) return null
    const v = (d as Record<string, unknown>).overdueBunches
    return typeof v === 'number' ? v : null
  })()
  return (
    <div className="queue-list">
      <h3 className="pane-title">{t(locale, 'queue.title')} ({items.length})</h3>
      {items.length === 0 && <EmptyState icon={CircleCheck}>{t(locale, 'queue.empty')}</EmptyState>}
      {items.map((i) => (
        <article key={i.alert.id} className={`queue-card ${i.alert.severity}`}>
          <div className="flex items-start justify-between gap-2">
            <strong>{formatEnumLabel(i.alert.code, locale)}</strong>
            <Badge tone={i.alert.status}>{formatEnumLabel(i.alert.status, locale)}</Badge>
          </div>
          {i.alert.zoneId
            ? <button type="button" className="zone-pill" onClick={() => onOpen(i.alert.zoneId!)}>{i.zoneCode}</button>
            : <span className="zone-pill">{i.zoneCode}</span>}
          <p className="muted">{alertText(i.alert, locale)}</p>
          {canAct(i.farmId) && (
            <div className="flex gap-2">
              {i.alert.status === 'OPEN' && <Button onClick={() => ask('ack', i)}>{t(locale, 'queue.ack')}</Button>}
              <Button onClick={() => ask('resolve', i)}>{t(locale, 'queue.resolve')}</Button>
            </div>
          )}
        </article>
      ))}
      {asking && (
        <Modal title={t(locale, `queue.${asking.verb}`)} closeLabel={t(locale, 'ui.cancel')} onClose={() => setAsking(null)}>
          <p className="mb-2"><strong>{asking.item.zoneCode}</strong> · {formatEnumLabel(asking.item.alert.code, locale)}</p>
          <p className="muted mb-3">{alertText(asking.item.alert, locale)}</p>
          {isHarvestResolve && asking.item.alert.code === 'HARVEST_NOT_COLLECTED' && overdueBunches != null && (
            <p className="mb-2"><strong>{t(locale, 'harvest.writeOffNotice', { bunches: overdueBunches })}</strong></p>
          )}
          {isHarvestResolve && (
            <label className="mb-2 block">
              {t(locale, 'harvest.reasonLabel')}
              <select value={reasonCode} onChange={(e) => setReasonCode(e.target.value as Reason)}>
                {REASONS.map((r) => <option key={r} value={r}>{t(locale, `harvest.reason.${r}`)}</option>)}
              </select>
            </label>
          )}
          <label>{t(locale, 'ui.note')}<textarea rows={3} value={note} onChange={(e) => setNote(e.target.value)} /></label>
          <div className="mt-3 flex justify-end">
            <Button variant="primary" disabled={!isHarvestResolve && needsReason(asking.item.alert.code, asking.verb) && !note.trim()}
              onClick={() => {
                const payload = isHarvestResolve ? reasonText(reasonCode, note) : (note.trim() || undefined)
                onAct(asking.verb, asking.item, payload)
                setAsking(null)
              }}>
              {t(locale, 'ui.confirm')}
            </Button>
          </div>
        </Modal>
      )}
    </div>
  )
}
