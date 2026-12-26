import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { fmtDate, fmtNum } from '../lib/locale'
import type { ZoneNutrientBalance, ZoneSummary } from '../types/api'
import { Traceable } from './TraceDrawer'
import { Badge, Card, Notice, SectionHeader } from './ui'

const val = (v: number | null | undefined, locale: Locale) => (v == null ? '—' : fmtNum(v, locale))
const npk = (n: number | null, p: number | null, k: number | null, locale: Locale) =>
  `${val(n, locale)} / ${val(p, locale)} / ${val(k, locale)}`

export function ZoneNpkBody({ zone, balance, locale }: {
  zone: ZoneSummary
  balance: ZoneNutrientBalance
  locale: Locale
}) {
  if (!balance.runId) {
    return (
      <Card className="mb-4">
        <SectionHeader title={t(locale, 'npk.heading')} description={t(locale, 'npk.subtitle')} />
        <p className="muted m-0">{t(locale, 'npk.noData')}</p>
      </Card>
    )
  }
  const hasShortfall = (balance.shortfallNKgHa ?? 0) > 0
    || (balance.shortfallPKgHa ?? 0) > 0
    || (balance.shortfallKKgHa ?? 0) > 0

  return (
    <Card className="mb-4">
      <div className="flex flex-wrap items-start justify-between gap-2 mb-3">
        <SectionHeader title={t(locale, 'npk.heading')} description={t(locale, 'npk.subtitle')} />
        <div className="flex flex-wrap items-center gap-2">
          {balance.date && <span className="zone-pill">{fmtDate(balance.date, locale)}</span>}
          {balance.activeFlags.map((flag) => (
            <Badge key={flag} tone="WARNING">{t(locale, `alertCode.${flag}`)}</Badge>
          ))}
        </div>
      </div>

      <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6">
        <div>
          <div className="kpi-label">{t(locale, 'npk.closing')}</div>
          <div className="font-semibold">
            <Traceable farmId={zone.farmId} runId={balance.runId} locale={locale}>
              {`${npk(balance.nCloseKgHa, balance.pCloseKgHa, balance.kCloseKgHa, locale)} ${t(locale, 'npk.unit')}`}
            </Traceable>
          </div>
        </div>
        <div>
          <div className="kpi-label">{t(locale, 'npk.organicN')}</div>
          <div>{balance.nOrgCloseKgHa == null ? '—' : `${fmtNum(balance.nOrgCloseKgHa, locale)} ${t(locale, 'npk.unit')}`}</div>
        </div>
        <div>
          <div className="kpi-label">{t(locale, 'npk.uptake')}</div>
          <div>{`${npk(balance.actualUptakeNKgHa, balance.actualUptakePKgHa, balance.actualUptakeKKgHa, locale)} ${t(locale, 'npk.unit')}`}</div>
        </div>
        <div>
          <div className="kpi-label">{t(locale, 'npk.shortfall')}</div>
          <div className={hasShortfall ? 'font-semibold' : 'muted'}>
            {hasShortfall ? <Badge tone="WARNING">{`${npk(balance.shortfallNKgHa, balance.shortfallPKgHa, balance.shortfallKKgHa, locale)} ${t(locale, 'npk.unit')}`}</Badge> : '0 / 0 / 0'}
          </div>
        </div>
        <div>
          <div className="kpi-label">{t(locale, 'npk.credits')}</div>
          <div>{`${npk(balance.creditNKgHa, balance.creditPKgHa, balance.creditKKgHa, locale)} ${t(locale, 'npk.unit')}`}</div>
        </div>
        <div>
          <div className="kpi-label">{t(locale, 'npk.purchased')}</div>
          <div>{`${npk(balance.appliedNKgHa, balance.appliedPKgHa, balance.appliedKKgHa, locale)} ${t(locale, 'npk.unit')}`}</div>
        </div>
        <div>
          <div className="kpi-label">{t(locale, 'npk.leached')}</div>
          <div>{balance.nLeachedKgHa == null ? '—' : `${fmtNum(balance.nLeachedKgHa, locale)} ${t(locale, 'npk.unit')}`}</div>
        </div>
      </div>
    </Card>
  )
}

export default function ZoneNpkCard({ zone, locale, revision = 0 }: {
  zone: ZoneSummary
  locale: Locale
  revision?: number
}) {
  const [balance, setBalance] = useState<ZoneNutrientBalance | null>(null)
  const [err, setErr] = useState('')

  useEffect(() => {
    let active = true
    setErr('')
    api.zoneNutrientBalance(zone.farmId, zone.id)
      .then((data) => { if (active) setBalance(data) })
      .catch((e: unknown) => {
        if (active) {
          setBalance(null)
          setErr(e instanceof Error ? e.message : String(e))
        }
      })
    return () => { active = false }
  }, [zone.farmId, zone.id, revision])

  if (err) return <Notice tone="error">{err}</Notice>
  if (!balance) return null
  return <ZoneNpkBody zone={zone} balance={balance} locale={locale} />
}

