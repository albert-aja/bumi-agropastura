import { t, type Locale } from '../i18n'
import { fmtNum } from '../lib/locale'
import type { CircularCompostAnalysis } from '../types/api'
import { Traceable } from './TraceDrawer'
import { Badge, Card, SectionHeader } from './ui'

const WARN_FLAGS = new Set(['MANURE_NUTRIENT_ESTIMATED'])

export function CompostAnalysisCard({ farmId, analysis, locale }: {
  farmId: string
  analysis: CircularCompostAnalysis
  locale: Locale
}) {
  const num = (v: number | null | undefined, unit: string) =>
    v == null ? '—' : `${fmtNum(v, locale)} ${unit}`

  const triplet = (a: number | null, b: number | null, c: number | null, unit: string) =>
    a == null || b == null || c == null
      ? '—'
      : `${fmtNum(a, locale)} / ${fmtNum(b, locale)} / ${fmtNum(c, locale)} ${unit}`

  return (
    <Card className="mb-4">
      <div className="flex flex-wrap items-start justify-between gap-2 mb-3">
        <SectionHeader title={t(locale, 'compost.heading')} description={t(locale, 'compost.subtitle')} />
        <div className="flex flex-wrap gap-1">
          {analysis.placeholder && <Badge tone="warn">{t(locale, 'compost.placeholder')}</Badge>}
          {analysis.estimated && <Badge tone="warn">{t(locale, 'compost.estimated')}</Badge>}
          {analysis.flags.map((f) => (
            <Badge key={f} tone={WARN_FLAGS.has(f) ? 'warn' : 'bad'}>
              {t(locale, `compost.flag.${f}`)}
            </Badge>
          ))}
        </div>
      </div>

      {analysis.incomplete ? <Badge tone="warn">{t(locale, 'compost.incomplete')}</Badge> : (
        <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6">
          <div>
            <div className="kpi-label">{t(locale, 'compost.curedNpk')}</div>
            <div className="font-semibold">
              <Traceable farmId={farmId} runId={analysis.runId} locale={locale}>
                {triplet(analysis.curedNKg, analysis.curedPKg, analysis.curedKKg, 'kg')}
              </Traceable>
            </div>
          </div>
          <div>
            <div className="kpi-label">{t(locale, 'compost.estPct')}</div>
            <div>{triplet(analysis.estNPct, analysis.estPPct, analysis.estKPct, '%')}</div>
          </div>
          <div>
            <div className="kpi-label">{t(locale, 'compost.nAfterFieldLoss')}</div>
            <div>{num(analysis.nOrgAfterFieldLossKg, 'kg')}</div>
          </div>
          <div>
            <div className="kpi-label">{t(locale, 'compost.cnRatio')}</div>
            <div>{analysis.blendedCnRatio == null ? '—' : fmtNum(analysis.blendedCnRatio, locale)}</div>
          </div>
          <div>
            <div className="kpi-label">{t(locale, 'compost.moisture')}</div>
            <div>{num(analysis.meanMoisturePct, '%')}</div>
          </div>
          <div>
            <div className="kpi-label">{t(locale, 'compost.thermophilicDays')}</div>
            <div>{`${analysis.thermophilicDays} d`}</div>
          </div>
        </div>
      )}
    </Card>
  )
}
