import { useCallback, useEffect, useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtNum } from '../../lib/locale'
import { atLeast } from '../../lib/roles'
import { makeIdempotencyKey } from '../../lib/wizard'
import type { Farm, UnlinkedHerdIssue, UnsettledFeeding } from '../../types/api'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, TableCard } from '../ui'

const msgOf = (e: unknown) => (e instanceof Error ? e.message : String(e))

export function missingKgOf(f: Pick<UnsettledFeeding, 'requestedKg' | 'issuedKg'>): number | null {
  if (f.requestedKg == null) return null
  return Math.max(0, Number((f.requestedKg - f.issuedKg).toFixed(4)))
}

/** Pure view exported for SSR tests. */
export function UnsettledFeedingsView({
  locale,
  canSettle,
  feedings,
  unlinkedIssues,
  selectedIssueByEvent,
  reasonByEvent,
  error,
  busyEventId,
  onSelectIssue,
  onReasonChange,
  onSettle,
}: {
  locale: Locale
  canSettle: boolean
  feedings: UnsettledFeeding[]
  unlinkedIssues: UnlinkedHerdIssue[]
  selectedIssueByEvent?: Record<string, string>
  reasonByEvent?: Record<string, string>
  error?: string
  busyEventId?: string | null
  onSelectIssue?: (eventId: string, ledgerId: string) => void
  onReasonChange?: (eventId: string, reason: string) => void
  onSettle?: (feeding: UnsettledFeeding, mode: 'draw' | 'link_existing' | 'no_stock') => void
}) {
  return (
    <Card className="mt-4">
      <SectionHeader title={t(locale, 'feed.unsettledTitle')} />
      {error && <Notice tone="error">{error}</Notice>}
      {feedings.length === 0 ? (
        <EmptyState>{t(locale, 'feed.unsettledEmpty')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'livestock.groups')}</th>
              <th>{t(locale, 'livestock.item')}</th>
              <th>{t(locale, 'feed.status')}</th>
              <th>{t(locale, 'feed.asked')}</th>
              <th>{t(locale, 'feed.drawn')}</th>
              <th>{t(locale, 'feed.missing')}</th>
              {canSettle && <th>{t(locale, 'ui.actions')}</th>}
            </tr>
          </thead>
          <tbody>
            {feedings.map((f) => {
              const missing = missingKgOf(f)
              const matchingIssues = unlinkedIssues.filter((i) => i.groupId === f.groupId)
              const busy = busyEventId === f.eventId
              return (
                <tr key={f.eventId}>
                  <td><strong>{f.groupCode}</strong> · {f.groupName}</td>
                  <td>{f.itemText ?? '—'}</td>
                  <td>
                    <div className="flex flex-wrap gap-1">
                      <Badge tone="warn">{f.stockStatus}</Badge>
                      {f.heldStockPresent && <Badge tone="bad">{t(locale, 'feed.heldStockPresent')}</Badge>}
                    </div>
                  </td>
                  <td>{f.requestedKg == null ? '—' : fmtNum(f.requestedKg, locale, 2)}</td>
                  <td>{fmtNum(f.issuedKg, locale, 2)}</td>
                  <td>{missing == null ? '—' : fmtNum(missing, locale, 2)}</td>
                  {canSettle && (
                    <td>
                      <div className="stack-tight">
                        <div className="flex flex-wrap gap-1">
                          {f.itemId && (
                            <Button variant="secondary" disabled={busy} onClick={() => onSettle?.(f, 'draw')}>
                              {t(locale, 'feed.settleDraw')}
                            </Button>
                          )}
                          {matchingIssues.length > 0 && (
                            <>
                              <select
                                aria-label={t(locale, 'feed.pickIssue')}
                                value={selectedIssueByEvent?.[f.eventId] ?? matchingIssues[0].ledgerId}
                                onChange={(e) => onSelectIssue?.(f.eventId, e.target.value)}
                              >
                                {matchingIssues.map((iss) => (
                                  <option key={iss.ledgerId} value={iss.ledgerId}>
                                    {iss.itemCode} · {fmtNum(iss.quantity, locale, 2)} {iss.uomCode}
                                  </option>
                                ))}
                              </select>
                              <Button variant="secondary" disabled={busy} onClick={() => onSettle?.(f, 'link_existing')}>
                                {t(locale, 'feed.settleLink')}
                              </Button>
                            </>
                          )}
                        </div>
                        <div className="flex flex-wrap gap-1">
                          <input
                            aria-label={t(locale, 'feed.noStockReason')}
                            placeholder={t(locale, 'feed.noStockReason')}
                            value={reasonByEvent?.[f.eventId] ?? ''}
                            onChange={(e) => onReasonChange?.(f.eventId, e.target.value)}
                          />
                          <Button variant="secondary" disabled={busy} onClick={() => onSettle?.(f, 'no_stock')}>
                            {t(locale, 'feed.settleNoStock')}
                          </Button>
                        </div>
                      </div>
                    </td>
                  )}
                </tr>
              )
            })}
          </tbody>
        </TableCard>
      )}
    </Card>
  )
}

export default function UnsettledFeedings({
  farm,
  locale,
  revision,
  onChanged,
}: {
  farm: Farm
  locale: Locale
  revision: number
  onChanged: () => void
}) {
  const canSettle = atLeast(farm.role, 'supervisor')
  const [feedings, setFeedings] = useState<UnsettledFeeding[]>([])
  const [unlinkedIssues, setUnlinkedIssues] = useState<UnlinkedHerdIssue[]>([])
  const [selectedIssue, setSelectedIssue] = useState<Record<string, string>>({})
  const [reasons, setReasons] = useState<Record<string, string>>({})
  const [error, setError] = useState('')
  const [busyEventId, setBusyEventId] = useState<string | null>(null)

  const load = useCallback(async () => {
    if (!canSettle) return
    try {
      const res = await api.unsettledFeedings(farm.id)
      setFeedings(res.feedings)
      setUnlinkedIssues(res.unlinkedIssues)
      setError('')
    } catch (e) {
      setError(msgOf(e))
    }
  }, [farm.id, canSettle])

  useEffect(() => {
    void load()
  }, [load, revision])

  if (!canSettle) return null

  const settle = async (f: UnsettledFeeding, mode: 'draw' | 'link_existing' | 'no_stock') => {
    const reason = (reasons[f.eventId] ?? '').trim()
    if (mode === 'no_stock' && !reason) {
      setError(t(locale, 'feed.reasonRequired'))
      return
    }
    const matching = unlinkedIssues.filter((i) => i.groupId === f.groupId)
    const ledgerId = selectedIssue[f.eventId] ?? matching[0]?.ledgerId
    const body =
      mode === 'draw'
        ? { mode, itemId: f.itemId, reason: reason || null }
        : mode === 'link_existing'
          ? { mode, ledgerIds: ledgerId ? [ledgerId] : [], reason: reason || null }
          : { mode, reason }

    setBusyEventId(f.eventId)
    setError('')
    try {
      await api.settleFeeding(farm.id, f.eventId, body, makeIdempotencyKey())
      await load()
      onChanged()
    } catch (e) {
      setError(msgOf(e))
    } finally {
      setBusyEventId(null)
    }
  }

  return (
    <UnsettledFeedingsView
      locale={locale}
      canSettle={canSettle}
      feedings={feedings}
      unlinkedIssues={unlinkedIssues}
      selectedIssueByEvent={selectedIssue}
      reasonByEvent={reasons}
      error={error}
      busyEventId={busyEventId}
      onSelectIssue={(id, ledgerId) => setSelectedIssue((cur) => ({ ...cur, [id]: ledgerId }))}
      onReasonChange={(id, r) => setReasons((cur) => ({ ...cur, [id]: r }))}
      onSettle={(f, mode) => void settle(f, mode)}
    />
  )
}
