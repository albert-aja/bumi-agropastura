import { t, type Locale } from '../i18n'
import type { AlertTransition } from '../types/api'

export default function AlertHistory({ code, transitions, currentUserId, error, onClose, locale = 'en' }: {
  code: string
  /** null while loading */
  transitions: AlertTransition[] | null
  currentUserId: string | null
  error?: string
  onClose: () => void
  locale?: Locale
}) {
  const actor = (id: string | null) =>
    id === null ? t(locale, 'alerts.actorSystem')
      : id === currentUserId ? t(locale, 'alerts.actorYou')
        : t(locale, 'alerts.actorUser', { id: id.slice(0, 8) })
  const when = (iso: string) => new Date(iso).toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB')
  const title = t(locale, 'alerts.historyTitle', { code })

  return (
    <div className="map-modal-backdrop" role="dialog" aria-modal="true" aria-label={title}
      onKeyDown={(e) => { if (e.key === 'Escape') onClose() }}>
      <div className="map-modal">
        <div className="map-drawer-head">
          <h3>{title}</h3>
          <button type="button" autoFocus onClick={onClose}>{t(locale, 'common.close')}</button>
        </div>
        {error ? <div className="error">{error}</div>
          : transitions === null ? <p className="muted">{t(locale, 'alerts.historyLoading')}</p>
            : transitions.length === 0 ? <p className="muted">{t(locale, 'alerts.historyEmpty')}</p>
              : (
                <ol>
                  {transitions.map((x) => (
                    <li key={x.id}>
                      {x.fromStatus && <><span className={`badge ${x.fromStatus}`}>{x.fromStatus}</span> → </>}
                      <span className={`badge ${x.toStatus}`}>{x.toStatus}</span>
                      <div className="muted">{when(x.createdAt)} · {actor(x.actorUserId)}</div>
                      {x.reason && <div>{x.reason}</div>}
                    </li>
                  ))}
                </ol>
              )}
      </div>
    </div>
  )
}
