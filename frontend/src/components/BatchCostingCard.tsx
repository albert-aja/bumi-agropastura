import { t, type Locale } from '../i18n'
import { fmtNum } from '../lib/locale'
import type { CostingBatchAnalysis } from '../types/api'
import { Traceable } from './TraceDrawer'
import { Badge, Card, SectionHeader } from './ui'

export function BatchCostingCard({ farmId, analysis, locale }: {
  farmId: string
  analysis: CostingBatchAnalysis
  locale: Locale
}) {
  const money = (v: number | null | undefined) =>
    v == null ? '—' : `${fmtNum(v, locale)} ${analysis.currency}`

  return (
    <Card className="mb-4">
      <div className="flex flex-wrap items-start justify-between gap-2 mb-3">
        <SectionHeader title={t(locale, 'costing.heading')} description={t(locale, 'costing.subtitle')} />
        <div className="flex flex-wrap gap-1">
          {analysis.placeholder && <Badge tone="warn">{t(locale, 'costing.placeholder')}</Badge>}
          {analysis.flags.map((f) => (
            <Badge key={f} tone="bad">{t(locale, `costing.flag.${f}`)}</Badge>
          ))}
        </div>
      </div>

      {analysis.incomplete ? (
        <div className="space-y-2">
          <Badge tone="warn">{t(locale, 'costing.incomplete')}</Badge>
          {analysis.missing.length > 0 && (
            <div className="text-sm">
              <strong>{t(locale, 'costing.missingLabel')}:</strong> {analysis.missing.join(', ')}
            </div>
          )}
        </div>
      ) : (
        <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6">
          <div>
            <div className="kpi-label">{t(locale, 'costing.totalCost')}</div>
            <div className="font-semibold">
              <Traceable farmId={farmId} runId={analysis.runId} locale={locale}>
                {money(analysis.totalCost)}
              </Traceable>
            </div>
          </div>
          <div>
            <div className="kpi-label">{t(locale, 'costing.unitCost')}</div>
            <div>{money(analysis.unitCostPerKg)}</div>
          </div>
          <div>
            <div className="kpi-label">{t(locale, 'costing.breakeven')}</div>
            <div className="font-semibold">{money(analysis.breakevenPricePerKg)}</div>
          </div>
          <div>
            <div className="kpi-label">{t(locale, 'costing.primaryRev')}</div>
            <div>{money(analysis.primaryRevenue)}</div>
          </div>
          <div>
            <div className="kpi-label">{t(locale, 'costing.byProductRev')}</div>
            <div>{money(analysis.byProductRevenue)}</div>
          </div>
          <div>
            <div className="kpi-label">{t(locale, 'costing.margin')}</div>
            <div>{money(analysis.marginAmount)}</div>
          </div>
        </div>
      )}
    </Card>
  )
}
