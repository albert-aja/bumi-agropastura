import { useEffect, useState } from 'react'
import { createPortal } from 'react-dom'
import { AlertTriangle, CheckCircle2, FileText, Layers } from 'lucide-react'
import { api } from '../api/client'
import { t, type Locale, type TranslationKey } from '../i18n'
import { formatEnumLabel } from '../lib/format'
import { fmtDate, fmtNum } from '../lib/locale'
import type {
  AssetPassport,
  PassportAssetType,
  PassportCurvePoint,
} from '../types/api'
import { TraceButton } from './TraceDrawer'
import { LineageSection } from './LineageSection'
import MotherBadges from './livestock/MotherBadges'
import { Badge, Button, Card, MilestoneList, Notice, SlideOverDrawer } from './ui'

function CurveSparkline({ points }: { points: PassportCurvePoint[] }) {
  const width = 280
  const height = 64
  const pad = 6
  const values = points.map((p) => p.value)
  const min = Math.min(...values)
  const max = Math.max(...values)
  const span = max - min || 1
  const coords = points.map((p, i) => {
    const x = pad + (i / (points.length - 1)) * (width - pad * 2)
    const y = height - pad - ((p.value - min) / span) * (height - pad * 2)
    return `${x.toFixed(1)},${y.toFixed(1)}`
  })
  return (
    <svg
      viewBox={`0 0 ${width} ${height}`}
      className="w-full h-16"
      role="img"
      aria-label={points[points.length - 1]?.metricLabel ?? 'curve'}
    >
      <polyline
        fill="none"
        stroke="currentColor"
        strokeWidth="2"
        strokeLinejoin="round"
        strokeLinecap="round"
        points={coords.join(' ')}
      />
    </svg>
  )
}

export function AssetPassportBody({
  passport,
  locale,
}: {
  passport: AssetPassport
  locale: Locale
}) {
  const holdCount = passport.activeHolds.length
  const careCases = passport.activeCareCases ?? []
  const milestones = passport.milestones ?? []
  const curve = passport.growthCurve
  const latestPoint = curve.length > 0 ? curve[curve.length - 1] : null

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-2">
          <Badge tone="neutral">
            {t(locale, `passport.type.${passport.assetType}` as TranslationKey)}
          </Badge>
          <strong className="tabular-nums">
            {passport.code ?? passport.name ?? '—'}
          </strong>
          {passport.code && passport.name && passport.name !== passport.code && (
            <span className="muted">{passport.name}</span>
          )}
        </div>
        {holdCount > 0 ? (
          <Badge tone="CRITICAL">
            <AlertTriangle size={12} aria-hidden />{' '}
            {t(locale, 'passport.holdsActive', { count: holdCount })}
          </Badge>
        ) : (
          <Badge tone="OK">
            <CheckCircle2 size={12} aria-hidden /> {t(locale, 'passport.clear')}
          </Badge>
        )}
      </div>

      {passport.motherState && (
        <div className="flex flex-wrap items-center gap-2">
          <MotherBadges state={passport.motherState} locale={locale} />
        </div>
      )}

      <div className="flex flex-wrap items-center gap-2 text-xs muted">
        <span>{formatEnumLabel(passport.status, locale)}</span>
        {passport.activeProfileName && (
          <>
            <span>·</span>
            <span>{passport.activeProfileName}</span>
          </>
        )}
        {passport.isPlaceholder && (
          <Badge tone="WARNING">{t(locale, 'passport.placeholderBadge')}</Badge>
        )}
        <span>·</span>
        <span className="tabular-nums">
          {passport.farmLocalTime ? passport.farmLocalTime.slice(0, 16).replace('T', ' ') : '—'}
        </span>
      </div>

      {careCases.length > 0 && (
        <Card className="border-danger">
          <div className="flex flex-wrap items-center justify-between gap-2 mb-2">
            <h4 className="m-0 flex items-center gap-1.5">
              <AlertTriangle size={15} aria-hidden />
              {t(locale, 'passport.careTitle')}
            </h4>
            <Badge tone={careCases.some((c) => c.severity === 'critical') ? 'CRITICAL' : 'WARNING'}>
              {t(locale, 'passport.careBanner')}
            </Badge>
          </div>
          <p className="text-xs muted mt-0 mb-2">{t(locale, 'passport.careLabel')}</p>
          <div className="flex flex-col gap-3">
            {careCases.map((c) => (
              <div key={c.caseId} className="rounded-[10px] border border-line p-2.5 flex flex-col gap-1">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <strong>{c.conditionName}</strong>
                  <div className="flex flex-wrap items-center gap-1.5">
                    <Badge tone={c.severity === 'critical' ? 'CRITICAL' : c.severity === 'moderate' ? 'WARNING' : 'neutral'}>
                      {t(locale, `careCases.severity.${c.severity}` as TranslationKey)}
                    </Badge>
                    <Badge tone={c.status === 'recovering' ? 'OK' : 'WARNING'}>
                      {t(locale, `careCases.status.${c.status}` as TranslationKey)}
                    </Badge>
                  </div>
                </div>
                <div className="flex flex-wrap items-center gap-2 text-xs muted tabular-nums">
                  <span>{t(locale, 'passport.careOpened', { date: fmtDate(c.openedOn, locale) })}</span>
                  {c.isolationRequired && (
                    <Badge tone="CRITICAL">{t(locale, 'passport.careIsolation')}</Badge>
                  )}
                  {c.withdrawalUntilDate && (
                    <Badge tone="WARNING">
                      {t(locale, 'passport.careWithdrawal', { date: fmtDate(c.withdrawalUntilDate, locale) })}
                    </Badge>
                  )}
                </div>
                <p className="m-0 text-sm whitespace-pre-wrap">{c.careInstructions}</p>
              </div>
            ))}
          </div>
        </Card>
      )}

      {holdCount > 0 && (
        <Notice tone="error">
          <strong>{t(locale, 'passport.holdsTitle')}:</strong>{' '}
          {t(locale, 'passport.holdsActive', { count: holdCount })}
        </Notice>
      )}

      {milestones.length > 0 && (
        <Card>
          <h4 className="mt-0 mb-2">{t(locale, 'passport.milestonesTitle')}</h4>
          <MilestoneList milestones={milestones} locale={locale} layout="cards" />
        </Card>
      )}

      <Card>
        <h4 className="mt-0 mb-2">{t(locale, 'passport.curveTitle')}</h4>
        {curve.length < 2 ? (
          <p className="muted m-0 tabular-nums">{t(locale, 'passport.curveEmpty')}</p>
        ) : (
          <div className="flex flex-col gap-2">
            <CurveSparkline points={curve} />
            <div className="flex items-center justify-between text-xs tabular-nums">
              <span className="muted">
                {fmtDate(curve[0].date, locale)} → {fmtDate(latestPoint!.date, locale)}
              </span>
              <strong>
                {fmtNum(latestPoint!.value, locale)} {latestPoint!.unit ?? ''}
              </strong>
            </div>
            <div className="text-xs muted">{latestPoint!.metricLabel}</div>
          </div>
        )}
      </Card>

      <Card>
        <h4 className="mt-0 mb-2">{t(locale, 'passport.holdsTitle')}</h4>
        {holdCount === 0 ? (
          <p className="muted m-0">{t(locale, 'passport.holdsNone')}</p>
        ) : (
          <ul className="m-0 pl-4 flex flex-col gap-1">
            {passport.activeHolds.map((h, i) => (
              <li key={`${h.reasonCode}:${h.source}:${i}`} className="text-sm">
                <strong>{t(locale, h.labelKey as TranslationKey)}</strong>
                {h.detail && <span className="muted"> · {h.detail}</span>}
                {h.holdUntil && (
                  <span className="muted tabular-nums">
                    {' '}
                    ({t(locale, 'passport.holdUntil', { date: fmtDate(h.holdUntil, locale) })})
                  </span>
                )}
              </li>
            ))}
          </ul>
        )}
      </Card>

      {passport.costRollup && (
        <Card>
          <div className="flex items-center justify-between gap-2 mb-2">
            <h4 className="m-0">{t(locale, 'passport.costTitle')}</h4>
            <TraceButton
              farmId={passport.farmId}
              runId={passport.costRollup.runId}
              locale={locale}
              className="btn btn-sm"
            />
          </div>
          <dl className="grid grid-cols-2 gap-x-3 gap-y-1 m-0 tabular-nums">
            <dt className="muted">{t(locale, 'passport.unitCost')}</dt>
            <dd className="m-0 text-right">
              {passport.costRollup.unitCostPerKg == null
                ? '—'
                : `${passport.costRollup.currency} ${fmtNum(passport.costRollup.unitCostPerKg, locale)}`}
            </dd>
            <dt className="muted">{t(locale, 'passport.totalCost')}</dt>
            <dd className="m-0 text-right">
              {passport.costRollup.totalCost == null
                ? '—'
                : `${passport.costRollup.currency} ${fmtNum(passport.costRollup.totalCost, locale)}`}
            </dd>
            <dt className="muted">{t(locale, 'passport.breakeven')}</dt>
            <dd className="m-0 text-right">
              {passport.costRollup.breakevenPricePerKg == null
                ? '—'
                : `${passport.costRollup.currency} ${fmtNum(passport.costRollup.breakevenPricePerKg, locale)}`}
            </dd>
          </dl>
        </Card>
      )}

      <Card>
        <h4 className="mt-0 mb-2">{t(locale, 'passport.lotsTitle')}</h4>
        {passport.linkedLots.length === 0 ? (
          <p className="muted m-0">{t(locale, 'passport.lotsEmpty')}</p>
        ) : (
          <div className="flex flex-wrap gap-2">
            {passport.linkedLots.map((lot) => (
              <Badge
                key={lot.id}
                tone={lot.status === 'quarantined' ? 'CRITICAL' : lot.status === 'active' ? 'OK' : 'neutral'}
              >
                <span className="tabular-nums">
                  {lot.lotCode} · {lot.quantity == null ? '—' : fmtNum(lot.quantity, locale)}{' '}
                  {lot.uomCode ?? ''}
                </span>
              </Badge>
            ))}
          </div>
        )}
      </Card>

      {passport.lineage.length > 0 && (
        <Card>
          <h4 className="mt-0 mb-2 flex items-center gap-1">
            <Layers size={14} aria-hidden /> {t(locale, 'passport.lineageTitle')}
          </h4>
          <ul className="m-0 pl-4 flex flex-col gap-1">
            {passport.lineage.map((n, i) => (
              <li key={`${n.nodeType}:${n.id}:${i}`} className="text-sm">
                <span className="muted">{formatEnumLabel(n.relation, locale)}</span> ·{' '}
                <strong>{n.code ?? n.name ?? '—'}</strong>
                {n.code && n.name && <span className="muted"> · {n.name}</span>}
              </li>
            ))}
          </ul>
        </Card>
      )}

      {passport.newborns && passport.newborns.length > 0 && (
        <Card>
          <h4 className="mt-0 mb-2">{t(locale, 'passport.newbornsTitle')}</h4>
          <ul className="m-0 p-0 list-none flex flex-col gap-2">
            {passport.newborns.map((newborn) => (
              <li key={newborn.id} className="flex flex-wrap items-center justify-between gap-2 text-sm">
                <span className="tabular-nums">
                  <strong>{newborn.tag}</strong>{' '}
                  · {t(locale, 'passport.newbornAge', { days: newborn.ageDays, date: fmtDate(newborn.bornOn, locale) })}
                </span>
                <PassportButton farmId={passport.farmId} assetType="animal" assetId={newborn.id} locale={locale} />
              </li>
            ))}
          </ul>
        </Card>
      )}

      <Card>
        <h4 className="mt-0 mb-2">{t(locale, 'passport.eventsTitle')}</h4>
        {passport.recentEvents.length === 0 ? (
          <p className="muted m-0">{t(locale, 'passport.eventsEmpty')}</p>
        ) : (
          <ul className="m-0 pl-4 flex flex-col gap-1">
            {passport.recentEvents.map((ev, i) => (
              <li key={`${ev.eventType}:${ev.occurredAt ?? i}:${i}`} className="text-sm">
                <span className="muted tabular-nums">
                  {ev.occurredAt ? fmtDate(ev.occurredAt, locale) : '—'}
                </span>{' '}
                · <strong>{ev.summary ?? formatEnumLabel(ev.eventType, locale)}</strong>
                {ev.valueLabel && (
                  <span className="muted tabular-nums"> · {ev.valueLabel}</span>
                )}
              </li>
            ))}
          </ul>
        )}
      </Card>

      <p className="muted text-xs m-0">{t(locale, 'passport.advisoryNote')}</p>
    </div>
  )
}

export default function AssetPassportDrawer({
  farmId,
  assetType,
  assetId,
  locale,
  onClose,
}: {
  farmId: string
  assetType: PassportAssetType
  assetId: string
  locale: Locale
  onClose: () => void
}) {
  const [passport, setPassport] = useState<AssetPassport | null>(null)
  const [error, setError] = useState('')

  useEffect(() => {
    let stale = false
    setPassport(null)
    setError('')
    api
      .assetPassport(farmId, assetType, assetId)
      .then((res) => {
        if (!stale) setPassport(res)
      })
      .catch((e: unknown) => {
        if (!stale) setError(e instanceof Error ? e.message : String(e))
      })
    return () => {
      stale = true
    }
  }, [farmId, assetType, assetId])

  return (
    <SlideOverDrawer
      title={t(locale, 'passport.title')}
      closeLabel={t(locale, 'common.close')}
      onClose={onClose}
    >
      {error && <Notice tone="error">{error}</Notice>}
      {!passport && !error && <p className="muted">{t(locale, 'common.loading')}</p>}
      {passport && <AssetPassportBody passport={passport} locale={locale} />}
      {passport && assetType === 'herd' && (
        <LineageSection farmId={farmId} type="animal_group" id={assetId} locale={locale} />
      )}
    </SlideOverDrawer>
  )
}

/** Compact button that opens the read-only Asset Passport drawer in place. */
export function PassportButton({
  farmId,
  assetType,
  assetId,
  locale,
  className,
}: {
  farmId: string
  assetType: PassportAssetType
  assetId: string
  locale: Locale
  className?: string
}) {
  const [open, setOpen] = useState(false)
  if (!farmId || !assetId) return null
  return (
    <span onClick={(e) => e.stopPropagation()}>
      <Button
        variant="secondary"
        icon={FileText}
        className={className ? `btn-sm ${className}` : 'btn-sm'}
        onClick={() => setOpen(true)}
      >
        {t(locale, 'passport.open')}
      </Button>
      {open &&
        createPortal(
          <AssetPassportDrawer
            farmId={farmId}
            assetType={assetType}
            assetId={assetId}
            locale={locale}
            onClose={() => setOpen(false)}
          />,
          document.body,
        )}
    </span>
  )
}
