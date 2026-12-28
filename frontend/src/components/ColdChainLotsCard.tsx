import { t, type Locale } from '../i18n'
import { fmtNum } from '../lib/locale'
import type { CarcassAnalysis } from '../types/api'
import { Traceable } from './TraceDrawer'
import { Badge, Card, SectionHeader } from './ui'

export function CarcassYieldBody({ farmId, analysis, locale }: {
  farmId: string
  analysis: CarcassAnalysis
  locale: Locale
}) {
  const num = (v: number | null) => (v == null ? '—' : `${fmtNum(v, locale)} kg`)
  return (
    <Card className="mb-4">
      <div className="flex flex-wrap items-start justify-between gap-2 mb-3">
        <SectionHeader title={t(locale, 'cold.heading')} description={t(locale, 'cold.subtitle')} />
        <div className="flex flex-wrap gap-1">
          {analysis.placeholder && <Badge tone="warn">{t(locale, 'cold.placeholder')}</Badge>}
          {analysis.flags.map((f) => <Badge key={f} tone="bad">{t(locale, `cold.flag.${f}`)}</Badge>)}
        </div>
      </div>

      {analysis.incomplete ? <Badge tone="warn">{t(locale, 'cold.incomplete')}</Badge> : (
        <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6">
          <div>
            <div className="kpi-label">{t(locale, 'cold.shrunkLw')}</div>
            <div className="font-semibold">
              <Traceable farmId={farmId} runId={analysis.runId} locale={locale}>
                {num(analysis.shrunkLwKg)}
              </Traceable>
            </div>
          </div>
          <div>
            <div className="kpi-label">{t(locale, 'cold.hcw')}</div>
            <div>{`${num(analysis.predictedHcwKg)} / ${num(analysis.actualHcwKg)}`}</div>
          </div>
          <div>
            <div className="kpi-label">{t(locale, 'cold.ccw')}</div>
            <div>{`${num(analysis.predictedCcwKg)} / ${num(analysis.actualCcwKg)}`}</div>
          </div>
          <div>
            <div className="kpi-label">{t(locale, 'cold.saleable')}</div>
            <div>{num(analysis.predictedSaleableKg)}</div>
          </div>
          <div>
            <div className="kpi-label">{t(locale, 'cold.accepted')}</div>
            <div>{num(analysis.acceptedBuyerKg)}</div>
          </div>
          <div>
            <div className="kpi-label">{t(locale, 'cold.costHcw')}</div>
            <div>{analysis.costPerKgHcw == null ? '—' : fmtNum(analysis.costPerKgHcw, locale)}</div>
          </div>
        </div>
      )}
    </Card>
  )
}
