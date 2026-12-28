import { useState } from 'react'
import { t, type Locale } from '../../i18n'
import { fmtNum } from '../../lib/locale'
import type { AquaLedgerLine, AquaUnsettledFeeding } from '../../types/api'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader } from '../ui'

export interface AquaUnsettledFeedingsViewProps {
  locale: Locale
  feedings: AquaUnsettledFeeding[]
  unlinkedIssues: AquaLedgerLine[]
  canSettle: boolean
  busy?: boolean
  onSettle?: (eventId: string, body: Record<string, unknown>) => Promise<void> | void
}

export function AquaStockBadge({ status, locale }: { status: string | null; locale: Locale }) {
  if (!status) {
    return <Badge tone="neutral">{t(locale, 'aqua.feed.status.notChecked')}</Badge>
  }
  const tone = status === 'posted' || status === 'settled' ? 'ok' : 'warn'
  return <Badge tone={tone}>{t(locale, `aqua.feed.status.${status}`)}</Badge>
}

export function AquaUnsettledFeedingsView({
  locale,
  feedings,
  unlinkedIssues,
  canSettle,
  busy = false,
  onSettle,
}: AquaUnsettledFeedingsViewProps) {
  const [reasons, setReasons] = useState<Record<string, string>>({})
  const [selectedLedger, setSelectedLedger] = useState<Record<string, string>>({})

  if (feedings.length === 0) {
    return (
      <Card>
        <SectionHeader title={t(locale, 'aqua.feed.unsettledTitle')} />
        <EmptyState>{t(locale, 'aqua.feed.unsettledEmpty')}</EmptyState>
      </Card>
    )
  }

  return (
    <Card>
      <SectionHeader title={t(locale, 'aqua.feed.unsettledTitle')} />
      <div className="stack gap-3">
        {feedings.map((f) => {
          const cohortIssues = unlinkedIssues.filter((l) => l.cohortId === f.cohortId)
          const linkOptions = [...f.priorLedgerLines, ...cohortIssues]
          const reason = (reasons[f.eventId] ?? '').trim()
          const chosenLedger = selectedLedger[f.eventId] ?? linkOptions[0]?.ledgerId ?? ''
          return (
            <div key={f.eventId} className="card-subtle p-3">
              <div className="row gap-2" style={{ justifyContent: 'space-between', flexWrap: 'wrap' }}>
                <div>
                  <strong>{f.cohortCode}</strong> · {new Date(f.eventAt).toLocaleString(locale)}
                  {f.correctsEventId && (
                    <span className="ml-2">
                      <Badge tone="warn">{t(locale, 'aqua.feed.correctionOf')}</Badge>
                    </span>
                  )}
                </div>
                <AquaStockBadge status={f.stockStatus} locale={locale} />
              </div>
              <div className="text-xs muted mt-1">
                {t(locale, 'aqua.feed.askedIssued')}: {f.requestedKg == null ? '—' : fmtNum(f.requestedKg, locale)} kg / {fmtNum(f.issuedKg, locale)} kg
              </div>
              {f.heldStockPresent && (
                <div className="mt-2">
                  <Notice tone="warn">{t(locale, 'aqua.feed.heldNotice')}</Notice>
                </div>
              )}
              {f.priorLedgerLines.length > 0 && (
                <div className="text-xs mt-2">
                  <strong>{t(locale, 'aqua.feed.priorLines')}:</strong>{' '}
                  {f.priorLedgerLines.map((l) => `${l.itemCode} ${fmtNum(l.quantity, locale)} ${l.uomCode}`).join(', ')}
                </div>
              )}
              {canSettle && onSettle && (
                <div className="stack gap-2 mt-3">
                  <div className="row gap-2" style={{ flexWrap: 'wrap' }}>
                    {f.itemId && f.stockStatus !== 'inventory_off' && (
                      <Button
                        disabled={busy}
                        onClick={() => void onSettle(f.eventId, { mode: 'draw', itemId: f.itemId })}
                      >
                        {t(locale, 'aqua.feed.settleDraw')}
                      </Button>
                    )}
                    {linkOptions.length > 0 && (
                      <>
                        <select
                          value={chosenLedger}
                          onChange={(e) => setSelectedLedger({ ...selectedLedger, [f.eventId]: e.target.value })}
                        >
                          {linkOptions.map((l) => (
                            <option key={l.ledgerId} value={l.ledgerId}>
                              {l.itemCode} · {fmtNum(l.quantity, locale)} {l.uomCode}
                              {l.linkedEventId ? ` (${t(locale, 'aqua.feed.correctionOf')})` : ''}
                            </option>
                          ))}
                        </select>
                        <Button
                          disabled={busy || !chosenLedger}
                          onClick={() => void onSettle(f.eventId, { mode: 'link_existing', ledgerIds: [chosenLedger] })}
                        >
                          {t(locale, 'aqua.feed.settleLink')}
                        </Button>
                      </>
                    )}
                  </div>
                  <div className="row gap-2" style={{ flexWrap: 'wrap' }}>
                    <input
                      maxLength={500}
                      placeholder={t(locale, 'aqua.feed.reasonPlaceholder')}
                      value={reasons[f.eventId] ?? ''}
                      onChange={(e) => setReasons({ ...reasons, [f.eventId]: e.target.value })}
                    />
                    <Button
                      disabled={busy || reason.length === 0}
                      onClick={() => void onSettle(f.eventId, { mode: 'no_stock', reason })}
                    >
                      {t(locale, 'aqua.feed.settleNoStock')}
                    </Button>
                  </div>
                </div>
              )}
            </div>
          )
        })}
      </div>
    </Card>
  )
}

