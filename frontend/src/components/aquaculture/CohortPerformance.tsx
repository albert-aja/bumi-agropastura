import { t, type Locale } from '../../i18n'
import { fmtDate, fmtNum } from '../../lib/locale'
import type { CohortPerformance as CohortPerformanceData } from '../../types/api'
import { Badge, Card, SectionHeader } from '../ui'

const REASON_LABELS: Record<string, string> = {
  count_incomplete: 'aqua.perf.reason.countIncomplete',
  no_sample: 'aqua.perf.reason.noSample',
  old_sample: 'aqua.perf.reason.oldSample',
  no_stocked_weight: 'aqua.perf.reason.noStockedWeight',
  no_harvest_weight: 'aqua.perf.reason.noHarvestWeight',
  no_gain: 'aqua.perf.reason.noGain',
  unsettled_feedings: 'aqua.perf.reason.unsettledFeedings',
  overhead_not_allocated: 'aqua.perf.reason.overheadNotAllocated',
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
  locale,
}: {
  cohortCode: string
  usesFeed: boolean
  data: CohortPerformanceData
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
    </Card>
  )
}
