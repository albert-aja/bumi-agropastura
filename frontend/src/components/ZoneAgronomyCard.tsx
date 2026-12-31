import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { fmtDate, fmtNum } from '../lib/locale'
import type { ZoneAgronomy, ZoneSummary } from '../types/api'
import { Traceable } from './TraceDrawer'
import { Badge, Card, Notice, Progress, SectionHeader } from './ui'

export function ZoneAgronomyBody({ zone, data, locale }: {
  zone: ZoneSummary
  data: ZoneAgronomy
  locale: Locale
}) {
  const gdd = data.gdd
  const vpd = data.vpd
  const disease = data.disease
  const yld = data.yield

  const gddShare = gdd && !gdd.skipped && gdd.gddCum != null && gdd.targetGdd && gdd.targetGdd > 0
    ? Math.min(100, Math.round((gdd.gddCum / gdd.targetGdd) * 100))
    : null

  return (
    <Card className="mb-4">
      <div className="flex flex-wrap items-start justify-between gap-2 mb-3">
        <SectionHeader title={t(locale, 'agro.heading')} description={t(locale, 'agro.subtitle')} />
        {data.placeholder && <Badge tone="warn">{t(locale, 'agro.placeholder')}</Badge>}
      </div>

      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
        <div>
          <div className="kpi-label">{t(locale, 'agro.gdd')}</div>
          {!gdd ? <div className="muted">{t(locale, 'agro.noData')}</div>
            : gdd.skipped ? <div className="muted">{t(locale, 'agro.gddSkipped')}</div>
            : gdd.incomplete ? <Badge tone="warn">{t(locale, 'agro.incomplete')}</Badge>
            : <>
                <div className="font-semibold">
                  <Traceable farmId={zone.farmId} runId={gdd.runId} locale={locale}>
                    {`${gdd.gddCum == null ? '—' : fmtNum(gdd.gddCum, locale)} °C·d`}
                  </Traceable>
                </div>
                {gddShare != null && <Progress label={t(locale, 'agro.gdd')} value={gddShare} tone="ok" />}
                {gdd.gddDay != null && <div className="muted">{`${t(locale, 'agro.gddDay')}: ${fmtNum(gdd.gddDay, locale)}`}</div>}
                {gdd.remainingGdd != null && (
                  <div className="muted tabular-nums">{`${t(locale, 'agro.remainingGdd')}: ${fmtNum(gdd.remainingGdd, locale)} °C·d`}</div>
                )}
                <div className="muted tabular-nums">
                  {`${t(locale, 'agro.estHarvest')}: ${gdd.estimatedHarvestDate ? fmtDate(gdd.estimatedHarvestDate, locale) : '—'}`}
                </div>
                <div className="mt-1 flex flex-wrap gap-1">
                  {gdd.flags.map((f) => <Badge key={f} tone="info">{t(locale, `agro.flag.${f}`)}</Badge>)}
                </div>
              </>}
        </div>

        <div>
          <div className="kpi-label">{t(locale, 'agro.vpd')}</div>
          {!vpd ? <div className="muted">{t(locale, 'agro.noData')}</div>
            : vpd.incomplete ? <Badge tone="warn">{t(locale, 'agro.incomplete')}</Badge>
            : <>
                <div className="font-semibold">
                  <Traceable farmId={zone.farmId} runId={vpd.runId} locale={locale}>
                    {`${vpd.vpdKpa == null ? '—' : fmtNum(vpd.vpdKpa, locale)} kPa`}
                  </Traceable>
                </div>
                {vpd.resultQuality === 'estimated' && (
                  <div className="mt-1"><Badge tone="warn">{t(locale, 'agro.vpdEstimated')}</Badge></div>
                )}
                <div className="mt-1 flex flex-wrap gap-1">
                  {vpd.flags.filter((f) => f !== 'VPD_RH_MEAN_FALLBACK').map((f) => (
                    <Badge key={f} tone="warn">{t(locale, `agro.flag.${f}`)}</Badge>
                  ))}
                </div>
              </>}
        </div>

        <div>
          <div className="kpi-label">{t(locale, 'agro.disease')}</div>
          {!disease ? <div className="muted">{t(locale, 'agro.noData')}</div>
            : disease.skipped ? <div className="muted">{t(locale, 'agro.diseaseSkipped')}</div>
            : disease.incomplete ? <Badge tone="warn">{t(locale, 'agro.incomplete')}</Badge>
            : <>
                <div className="font-semibold">
                  <Traceable farmId={zone.farmId} runId={disease.runId} locale={locale}>
                    {disease.riskIndex == null ? '—' : fmtNum(disease.riskIndex, locale)}
                  </Traceable>
                </div>
                {disease.wetHours != null && (
                  <div className="muted">{`${t(locale, 'agro.wetHours')}: ${disease.wetHours} h`}</div>
                )}
                <div className="mt-1 flex flex-wrap gap-1">
                  {disease.flags.map((f) => <Badge key={f} tone="warn">{t(locale, `agro.flag.${f}`)}</Badge>)}
                </div>
              </>}
          <div className="muted mt-1" style={{ fontSize: '0.75rem' }}>{t(locale, 'agro.diseaseNote')}</div>
        </div>

        <div>
          <div className="kpi-label">{t(locale, 'agro.yield')}</div>
          {!yld || yld.incomplete ? (
            <>
              <Badge tone="warn">{t(locale, 'agro.incomplete')}</Badge>
              {yld?.missing?.includes('water_balance_v2_transpiration') && (
                <div className="muted mt-1" style={{ fontSize: '0.75rem' }}>{t(locale, 'agro.yieldNeedsV2')}</div>
              )}
            </>
          ) : (
            <>
              <div className="font-semibold">
                <Traceable farmId={zone.farmId} runId={yld.runId} locale={locale}>
                  {`${yld.forecastYieldKgHa == null ? '—' : fmtNum(yld.forecastYieldKgHa, locale)} kg/ha`}
                </Traceable>
              </div>
              {yld.relativeYieldRatio != null && (
                <div className="muted">{`Ya/Ym: ${fmtNum(yld.relativeYieldRatio * 100, locale)}%`}</div>
              )}
              <div className="mt-1 flex flex-wrap gap-1">
                {yld.flags.map((f) => <Badge key={f} tone="bad">{t(locale, `agro.flag.${f}`)}</Badge>)}
              </div>
            </>
          )}
        </div>
      </div>
    </Card>
  )
}

export default function ZoneAgronomyCard({ zone, locale, revision = 0 }: {
  zone: ZoneSummary
  locale: Locale
  revision?: number
}) {
  const [data, setData] = useState<ZoneAgronomy | null>(null)
  const [err, setErr] = useState('')

  useEffect(() => {
    let active = true
    setErr('')
    api.zoneAgronomy(zone.farmId, zone.id)
      .then((res) => { if (active) setData(res) })
      .catch((e: unknown) => {
        if (active) {
          setData(null)
          setErr(e instanceof Error ? e.message : String(e))
        }
      })
    return () => { active = false }
  }, [zone.farmId, zone.id, revision])

  if (err) return <Notice tone="error">{err}</Notice>
  if (!data) return null
  return <ZoneAgronomyBody zone={zone} data={data} locale={locale} />
}
