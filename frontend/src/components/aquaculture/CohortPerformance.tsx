import { t, type Locale } from '../../i18n'
import { fmtDate, fmtNum } from '../../lib/locale'
import type { AquaGrowth, CohortPerformance as CohortPerformanceData } from '../../types/api'
import { Badge, Card, Notice, SectionHeader } from '../ui'

const REASON_LABELS: Record<string, string> = {
  count_incomplete: 'aqua.perf.reason.countIncomplete',
  no_sample: 'aqua.perf.reason.noSample',
  old_sample: 'aqua.perf.reason.oldSample',
  no_stocked_weight: 'aqua.perf.reason.noStockedWeight',
  no_harvest_weight: 'aqua.perf.reason.noHarvestWeight',
  no_gain: 'aqua.perf.reason.noGain',
  unsettled_feedings: 'aqua.perf.reason.unsettledFeedings',
  overhead_not_allocated: 'aqua.perf.reason.overheadNotAllocated',
  no_config: 'aqua.growth.reason.noConfig',
  no_recent_sample: 'aqua.growth.reason.noRecentSample',
  check_water_first: 'aqua.growth.reason.checkWaterFirst',
}

export function missingReasonLabel(reason: string, locale: Locale): string {
  const key = REASON_LABELS[reason]
  return key ? t(locale, key) : reason
}

/** Non-financial cohort performance card. Hides FCR completely when usesFeed is false. */
export default function CohortPerformanceCard({
  cohortCode,
  usesFeed,
  data,
  growth,
  locale,
}: {
  cohortCode: string
  usesFeed: boolean
  data: CohortPerformanceData
  growth?: AquaGrowth | null
  locale: Locale
}) {
  const oldSample = data.missing.includes('old_sample')

  return (
    <Card>
      <SectionHeader title={t(locale, 'aqua.perf.title', { code: cohortCode })} />
      <div className="form-grid">
        <div>
          <div className="muted text-xs">{t(locale, 'aqua.perf.alive')}</div>
          <div className="font-medium">
            {data.aliveCount == null ? '—' : fmtNum(data.aliveCount, locale)}
          </div>
        </div>
        <div>
          <div className="muted text-xs">{t(locale, 'aqua.perf.survival')}</div>
          <div className="font-medium">
            {data.survivalPct == null ? '—' : `${fmtNum(data.survivalPct, locale)}%`}
          </div>
        </div>
        <div>
          <div className="muted text-xs">{t(locale, 'aqua.perf.standingKg')}</div>
          <div className="font-medium">
            {data.standingKg == null ? '—' : `${fmtNum(data.standingKg, locale)} kg`}
          </div>
          {data.sampledOn && (
            <div className="text-xs muted">
              {t(locale, 'aqua.perf.sampledOn', { date: fmtDate(data.sampledOn, locale) })}
              {oldSample && (
                <>
                  {' '}
                  <Badge tone="warn">{t(locale, 'aqua.perf.oldSampleBadge')}</Badge>
                </>
              )}
            </div>
          )}
        </div>
        <div>
          <div className="muted text-xs">{t(locale, 'aqua.perf.harvestedKg')}</div>
          <div className="font-medium">
            {data.harvestedKg == null ? '—' : `${fmtNum(data.harvestedKg, locale)} kg`}
          </div>
        </div>
        {usesFeed && (
          <>
            <div>
              <div className="muted text-xs">{t(locale, 'aqua.perf.feedKg')}</div>
              <div className="font-medium">
                {data.feedKg == null ? '—' : `${fmtNum(data.feedKg, locale)} kg`}
              </div>
            </div>
            <div>
              <div className="muted text-xs">{t(locale, 'aqua.perf.fcr')}</div>
              <div className="font-medium">
                {data.fcr == null ? '—' : fmtNum(data.fcr, locale)}
                {data.targetFcr != null && (
                  <span className="text-xs muted">
                    {' '}
                    ({t(locale, 'aqua.perf.target', { value: fmtNum(data.targetFcr, locale) })})
                  </span>
                )}
              </div>
            </div>
          </>
        )}
      </div>
      {data.missing.length > 0 && (
        <div className="stack gap-1 mt-3">
          {data.missing.map((reason) => (
            <div key={reason} className="text-xs muted">
              • {missingReasonLabel(reason, locale)}
            </div>
          ))}
        </div>
      )}
      {usesFeed && growth && (
        <div className="stack gap-2 mt-4 pt-3 border-t">
          <div className="row gap-2">
            <strong className="text-sm">{t(locale, 'aqua.growth.title')}</strong>
            <Badge tone="flag">{t(locale, 'aqua.growth.estimateBadge')}</Badge>
            {growth.placeholderConfig && (
              <Badge tone="warn">{t(locale, 'aqua.growth.placeholderBadge')}</Badge>
            )}
          </div>
          <p className="muted text-xs">{t(locale, 'aqua.growth.note')}</p>
          {growth.placeholderConfig && (
            <Notice tone="warn">{t(locale, 'aqua.growth.placeholderNotice')}</Notice>
          )}
          <div className="form-grid">
            <div>
              <div className="muted text-xs">{t(locale, 'aqua.growth.estWeight')}</div>
              <div className="font-medium">
                {growth.estimatedAvgWeightG == null ? '—' : `${fmtNum(growth.estimatedAvgWeightG, locale)} g`}
              </div>
            </div>
            <div>
              <div className="muted text-xs">{t(locale, 'aqua.growth.estBiomass')}</div>
              <div className="font-medium">
                {growth.estimatedBiomassKg == null ? '—' : `${fmtNum(growth.estimatedBiomassKg, locale)} kg`}
              </div>
            </div>
            <div>
              <div className="muted text-xs">{t(locale, 'aqua.growth.feedAdvice')}</div>
              <div className="font-medium">
                {growth.feedAdviceKg == null ? '—' : `${fmtNum(growth.feedAdviceKg, locale)} kg`}
              </div>
            </div>
            <div>
              <div className="muted text-xs">{t(locale, 'aqua.growth.stockDays')}</div>
              <div className="font-medium">
                {growth.feedStockDays == null ? '—' : fmtNum(growth.feedStockDays, locale)}
              </div>
            </div>
          </div>
          {growth.sampledOn && (
            <div className="text-xs muted">
              {t(locale, 'aqua.perf.sampledOn', { date: fmtDate(growth.sampledOn, locale) })}
            </div>
          )}
          {growth.missing.length > 0 && (
            <div className="stack gap-1">
              {growth.missing.map((reason) => (
                <div key={reason} className="text-xs muted">
                  • {missingReasonLabel(reason, locale)}
                </div>
              ))}
            </div>
          )}
        </div>
      )}
    </Card>
  )
}
