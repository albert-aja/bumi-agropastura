import { useContext, useEffect, useState, type ReactNode } from 'react'
import { createPortal } from 'react-dom'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { formatEnumLabel } from '../lib/format'
import { canViewPassport, PassportAccessContext, passportTarget } from '../lib/passportAccess'
import type { RunDetail } from '../types/api'
import { PassportButton } from './AssetPassportDrawer'
import { fieldLabel, Flags, TraceSteps } from './TraceViewer'
import { Badge, Notice, SlideOverDrawer } from './ui'

const scalar = (v: unknown) => v === null || ['number', 'string', 'boolean'].includes(typeof v)

export function TraceBody({ run, farmId = '', locale }: { run: RunDetail; farmId?: string; locale: Locale }) {
  const access = useContext(PassportAccessContext)
  const target = passportTarget(run)
  const passport = target && (!access || canViewPassport(target.type, access(farmId))) ? target : null
  const missing = (run.completeness.missing as string[] | undefined) ?? []
  const show = (v: unknown) => (v === null ? '—' : typeof v === 'number' ? String(v) : formatEnumLabel(String(v), locale))
  return (
    <div>
      <p className="mt-0">
        <strong>{formatEnumLabel(run.moduleKey.replace('.', ' '), locale)}</strong> · v{run.moduleVersion} · {run.calcDate}{' '}
        <Badge tone={run.status}>{formatEnumLabel(run.status, locale)}</Badge>
      </p>
      {passport && <PassportButton farmId={farmId} assetType={passport.type} assetId={passport.id} locale={locale} />}
      {run.unconfirmedValues && (
        <Notice tone="warn">{t(locale, 'unconfirmed.trace')}</Notice>
      )}
      {missing.length > 0 && (
        <Notice tone="warn">
          {t(locale, 'trace.incompleteBannerPrefix')}
          <strong>{missing.join(', ')}</strong>
          {t(locale, 'trace.incompleteBannerSuffix')}
        </Notice>
      )}
      <Flags flags={run.activeFlags} locale={locale} />

      <h4>{t(locale, 'trace.results')}</h4>
      <dl className="grid grid-cols-2 gap-x-3 gap-y-1">
        {Object.entries(run.outputs).filter(([, v]) => scalar(v)).map(([k, v]) => (
          <div key={k} className="contents">
            <dt className="muted">{fieldLabel(k, locale)}</dt>
            <dd className="m-0 text-right">{show(v)}</dd>
          </div>
        ))}
      </dl>

      <h4>{t(locale, 'trace.heading')}</h4>
      <TraceSteps steps={run.traceSteps} locale={locale} />

      <h4>{t(locale, 'trace.inputRefs')}</h4>
      <ul className="m-0 pl-4">
        {run.inputRefs.map((r, i) => (
          <li key={`${r.refType}:${r.refId}:${i}`}>
            {formatEnumLabel(r.refType, locale)} <span className="muted">{r.refId?.slice(0, 8) ?? '—'}</span>
          </li>
        ))}
      </ul>
      <p className="muted">{t(locale, 'trace.advisoryNote')}</p>
    </div>
  )
}

export default function TraceDrawer({ farmId, runId, locale, onClose }: {
  farmId: string
  runId: string
  locale: Locale
  onClose: () => void
}) {
  const [run, setRun] = useState<RunDetail | null>(null)
  const [error, setError] = useState('')
  useEffect(() => {
    let stale = false
    setRun(null); setError('')
    api.runDetail(farmId, runId)
      .then((r) => { if (!stale) setRun(r) })
      .catch((e) => { if (!stale) setError(e instanceof Error ? e.message : String(e)) })
    return () => { stale = true }
  }, [farmId, runId])

  return (
    <SlideOverDrawer title={t(locale, 'trace.drawerTitle')} closeLabel={t(locale, 'common.close')} onClose={onClose}>
      {error && <Notice tone="error">{error}</Notice>}
      {!run && !error && <p className="muted">{t(locale, 'common.loading')}</p>}
      {run && <TraceBody run={run} farmId={farmId} locale={locale} />}
    </SlideOverDrawer>
  )
}

/** An explicit "View trace" button. Renders nothing without a run. */
export function TraceButton({ farmId, runId, locale, className }: {
  farmId: string
  runId: string | null | undefined
  locale: Locale
  className?: string
}) {
  const [open, setOpen] = useState(false)
  if (!runId) return null
  return (
    <span onClick={(e) => e.stopPropagation()}>
      <button type="button" className={className} onClick={() => setOpen(true)}>{t(locale, 'trace.view')}</button>
      {open && createPortal(
        <TraceDrawer farmId={farmId} runId={runId} locale={locale} onClose={() => setOpen(false)} />,
        document.body,
      )}
    </span>
  )
}

/** A calculated value that opens its trace in place. Without a run there is nothing to open: plain text. */
export function Traceable({ farmId, runId, locale, children }: {
  farmId: string
  runId: string | null | undefined
  locale: Locale
  children: ReactNode
}) {
  const [open, setOpen] = useState(false)
  if (!runId) return <>{children}</>
  return (
    // the drawer's events bubble through React to whatever holds the value (a clickable row): stop them here
    <span onClick={(e) => e.stopPropagation()}>
      <button type="button" className="map-link-btn" title={t(locale, 'trace.showTrace')} onClick={() => setOpen(true)}>
        {children}
      </button>
      {open && createPortal(
        <TraceDrawer farmId={farmId} runId={runId} locale={locale} onClose={() => setOpen(false)} />,
        document.body,
      )}
    </span>
  )
}
