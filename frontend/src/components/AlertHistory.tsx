import { phrase } from '../lib/traceNotes'
import { t, type Locale } from '../i18n'
import type { AlertTransition } from '../types/api'
import { Badge, Button, Notice } from './ui'
import { formatEnumLabel } from '../lib/format'

export default function AlertHistory({ code, transitions, currentUserId, actorNames = {}, error, onClose, locale = 'en' }: {
  code: string
  /** null while loading */
  transitions: AlertTransition[] | null
  currentUserId: string | null
  actorNames?: Record<string, string>
  error?: string
  onClose: () => void
  locale?: Locale
}) {
  const actor = (id: string | null) =>
    id === null ? t(locale, 'alerts.actorSystem')
      : id === currentUserId ? t(locale, 'alerts.actorYou')
        : actorNames[id] ?? t(locale, 'alerts.actorUser', { id: id.slice(0, 8) })
  const when = (iso: string) => new Date(iso).toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB')
  const title = t(locale, 'alerts.historyTitle', { code })

  return (
    <div className="map-modal-backdrop" role="dialog" aria-modal="true" aria-label={title}
      onKeyDown={(e) => { if (e.key === 'Escape') onClose() }}>
      <div className="map-modal">
        <div className="map-drawer-head">
          <h3>{title}</h3>
          <Button autoFocus onClick={onClose}>{t(locale, 'common.close')}</Button>
        </div>
        {error ? <Notice tone="error">{error}</Notice>
          : transitions === null ? <p className="muted">{t(locale, 'alerts.historyLoading')}</p>
            : transitions.length === 0 ? <p className="muted">{t(locale, 'alerts.historyEmpty')}</p>
              : (
                <ol>
                  {transitions.map((x) => (
                    <li key={x.id}>
                      {x.fromStatus && <><Badge tone={x.fromStatus}>{formatEnumLabel(x.fromStatus, locale)}</Badge> → </>}
                      <Badge tone={x.toStatus}>{formatEnumLabel(x.toStatus, locale)}</Badge>
                      <div className="muted">{when(x.createdAt)} · {actor(x.actorUserId)}</div>
                      {x.reason && <div>{phrase(x.reason, locale)}</div>}
                    </li>
                  ))}
                </ol>
              )}
      </div>
    </div>
  )
}
