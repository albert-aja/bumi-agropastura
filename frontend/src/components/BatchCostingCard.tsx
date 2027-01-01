import { t, type Locale } from '../i18n'
import { fmtNum } from '../lib/locale'
import type { CostingBatchAnalysis } from '../types/api'
import { Traceable } from './TraceDrawer'
import { Badge, Card, SectionHeader, TableCard } from './ui'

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

      {analysis.sharedSpaceSplits && analysis.sharedSpaceSplits.length > 0 && (
        <div className="mt-4 space-y-3 border-t pt-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h4 className="text-sm font-semibold">{t(locale, 'sharedSpace.heading')}</h4>
            {analysis.allocationBasis && (
              <Badge tone="flag">{t(locale, `sharedSpace.basis.${analysis.allocationBasis}` as never)}</Badge>
            )}
          </div>
          {analysis.sharedSpaceSplits.map((sp) => (
            <div key={sp.ruleId} className="space-y-2">
              <div className="flex flex-wrap items-center gap-2 text-xs">
                <span className="font-semibold">{sp.ruleName}</span>
                <Badge tone="flag">{t(locale, `sharedSpace.spaceType.${sp.spaceType}` as never)}</Badge>
                {sp.isEstimated && <Badge tone="warn">{t(locale, 'sharedSpace.estimated')}</Badge>}
                {sp.incomplete && <Badge tone="warn">{t(locale, 'sharedSpace.incomplete')}</Badge>}
                <span className="muted">
                  {t(locale, 'sharedSpace.poolCost')}:{' '}
                  <Traceable farmId={farmId} runId={sp.runId} locale={locale}>
                    {money(sp.poolCostIdr)}
                  </Traceable>
                </span>
              </div>
              <TableCard>
                <thead>
                  <tr>
                    <th>{t(locale, 'sharedSpace.colLayer')}</th>
                    <th>{t(locale, 'sharedSpace.colSubject')}</th>
                    <th>{t(locale, 'sharedSpace.colBasis')}</th>
                    <th>{t(locale, 'sharedSpace.colShare')}</th>
                    <th>{t(locale, 'sharedSpace.colAllocated')}</th>
                  </tr>
                </thead>
                <tbody>
                  {sp.layers.map((l) => (
                    <tr key={l.id}>
                      <td className="font-medium">{l.layerLabel}</td>
                      <td className="muted text-xs">{l.subjectLabel}</td>
                      <td>
                        {l.missingBasis
                          ? <Badge tone="warn">{t(locale, 'sharedSpace.missingBasis')}</Badge>
                          : l.weightPct != null
                            ? `${fmtNum(l.weightPct, locale)}%`
                            : l.basisValue == null
                              ? '—'
                              : `${fmtNum(l.basisValue, locale)} ${l.basisUnit ?? ''}`}
                      </td>
                      <td>{l.sharePct == null ? '—' : `${fmtNum(l.sharePct, locale)}%`}</td>
                      <td>{money(l.allocatedCostIdr)}</td>
                    </tr>
                  ))}
                </tbody>
              </TableCard>
            </div>
          ))}
        </div>
      )}
    </Card>
  )
}
