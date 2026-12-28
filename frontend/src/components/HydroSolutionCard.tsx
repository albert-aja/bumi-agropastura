import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { fmtNum } from '../lib/locale'
import type { HydroSolutionAdvice } from '../types/api'
import { Traceable } from './TraceDrawer'
import { Badge, Card, Notice, SectionHeader } from './ui'

export function HydroSolutionBody({ farmId, advice, locale }: {
  farmId: string
  advice: HydroSolutionAdvice
  locale: Locale
}) {
  return (
    <Card className="mb-4">
      <div className="flex flex-wrap items-start justify-between gap-2 mb-3">
        <SectionHeader title={t(locale, 'hydro.heading')} description={t(locale, 'hydro.subtitle')} />
        {advice.placeholder && <Badge tone="warn">{t(locale, 'hydro.placeholder')}</Badge>}
      </div>

      {advice.flags.length > 0 && (
        <div className="mb-3 flex flex-wrap gap-1">
          {advice.flags.map((f) => <Badge key={f} tone="warn">{t(locale, `hydro.flag.${f}`)}</Badge>)}
        </div>
      )}

      <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <div>
          <div className="kpi-label">{t(locale, 'hydro.ec25')}</div>
          <div className="font-semibold">
            <Traceable farmId={farmId} runId={advice.runId} locale={locale}>
              {advice.ec25MsCm == null ? '—' : `${fmtNum(advice.ec25MsCm, locale)} mS/cm`}
            </Traceable>
          </div>
        </div>

        <div>
          <div className="kpi-label">{t(locale, 'hydro.stockAB')}</div>
          <div>{advice.stockAMl == null ? '—' : `${fmtNum(advice.stockAMl, locale)} mL`}</div>
          {advice.stockAMl != null && (
            <div className="muted" style={{ fontSize: '0.75rem' }}>{t(locale, 'hydro.stockABNote')}</div>
          )}
        </div>

        <div>
          <div className="kpi-label">{t(locale, 'hydro.drainReplace')}</div>
          <div>{advice.drainReplaceL == null ? '—' : `${fmtNum(advice.drainReplaceL, locale)} L`}</div>
          {advice.drainReplaceL != null && (
            <div className="muted" style={{ fontSize: '0.75rem' }}>{t(locale, 'hydro.drainReplaceNote')}</div>
          )}
        </div>

        <div>
          <div className="kpi-label">{t(locale, 'hydro.phDir')}</div>
          <div>{advice.phDirection ? t(locale, `hydro.${advice.phDirection}`) : '—'}</div>
          {advice.daysSinceFlush != null && (
            <div className="muted">{`${t(locale, 'hydro.flush')}: ${advice.daysSinceFlush}${advice.flushIntervalDays != null ? ` / ${advice.flushIntervalDays}` : ''} d`}</div>
          )}
        </div>
      </div>
    </Card>
  )
}

export default function HydroSolutionCard({ farmId, cycleId, locale, revision = 0 }: {
  farmId: string
  cycleId: string
  locale: Locale
  revision?: number
}) {
  const [advice, setAdvice] = useState<HydroSolutionAdvice | null>(null)
  const [err, setErr] = useState('')

  useEffect(() => {
    let active = true
    setErr('')
    api.hydroSolutionAdvice(farmId, cycleId)
      .then((res) => { if (active) setAdvice(res) })
      .catch((e: unknown) => {
        if (active) {
          setAdvice(null)
          setErr(e instanceof Error ? e.message : String(e))
        }
      })
    return () => { active = false }
  }, [farmId, cycleId, revision])

  if (err) return <Notice tone="error">{err}</Notice>
  if (!advice) return null
  return <HydroSolutionBody farmId={farmId} advice={advice} locale={locale} />
}
