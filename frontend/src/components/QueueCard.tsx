import type { ReactNode } from 'react'
import { type Locale } from '../i18n'
import { alertText } from '../lib/alertText'
import { formatEnumLabel } from '../lib/format'
import { fmtDate } from '../lib/locale'
import type { Severity } from '../types/api'
import type { QueueItem } from './ActionQueue'
import { TraceButton } from './TraceDrawer'
import { Badge } from './ui'

export function queueCounts(items: QueueItem[]): Record<Severity, number> {
  const counts: Record<Severity, number> = { CRITICAL: 0, WARNING: 0, INFO: 0 }
  for (const item of items) counts[item.alert.severity] += 1
  return counts
}

export default function QueueCard({ item, locale, onOpen, actions }: {
  item: QueueItem
  locale: Locale
  onOpen?: (zoneId: string) => void
  actions?: ReactNode
}) {
  const { alert } = item
  return (
    <article className={`queue-card ${alert.severity}`}>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span className="flex flex-wrap items-center gap-2">
          <Badge tone={alert.severity}>{formatEnumLabel(alert.severity, locale)}</Badge>
          {alert.zoneId && onOpen ? (
            <button type="button" className="zone-pill" onClick={() => onOpen(alert.zoneId!)}>{item.zoneCode}</button>
          ) : (
            <span className="zone-pill">{item.zoneCode}</span>
          )}
        </span>
        <Badge tone={alert.status}>{formatEnumLabel(alert.status, locale)}</Badge>
      </div>
      <div className="queue-card-title">{formatEnumLabel(alert.code, locale)}</div>
      <p className="muted">{alertText(alert, locale)}</p>
      <div className="muted text-xs">{fmtDate(alert.lastSeenDate, locale)}</div>
      {(actions || item.runId) && (
        <div className="flex flex-wrap gap-2">
          <TraceButton farmId={item.farmId} runId={item.runId} locale={locale} />
          {actions}
        </div>
      )}
    </article>
  )
}
