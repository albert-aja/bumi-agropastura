import { CardTable } from '../ui'
import React, { useState } from 'react'
import { api } from '../../api/client'
import { t as tr, type Locale } from '../../i18n'
import { farmTodayIso } from '../../lib/farmDate'
import { ui } from '../../theme/colors'
import type {
  HarvestAdvisories,
  MillComparison,
  SettlementMatch,
} from '../../types/api'

export interface SettlementTicketOption {
  id: string
  ticketNo: string
  millName: string
}

export interface BlockOption {
  id: string
  code: string
}

export interface HarvestEnhancementsSectionProps {
  farmId: string
  from: string
  to: string
  timeZone?: string
  locale?: Locale
  canReconcileSettlements: boolean
  comparisons: MillComparison[]
  settlements: SettlementMatch[]
  advisories: HarvestAdvisories | null
  ticketOptions: SettlementTicketOption[]
  blocks?: BlockOption[]
  onSettlementRecorded?: () => void
}

function fmtNum(v: number | null | undefined, digits = 0, locale: Locale = 'en'): string {
  if (v == null || !Number.isFinite(v)) return '—'
  return v.toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB', { maximumFractionDigits: digits, minimumFractionDigits: digits })
}

export function HarvestEnhancementsSection({
  farmId,
  from,
  to,
  timeZone,
  locale = 'en',
  canReconcileSettlements,
  comparisons,
  settlements,
  advisories,
  ticketOptions,
  blocks = [],
  onSettlementRecorded,
}: HarvestEnhancementsSectionProps) {
  const t = (key: string) => tr(locale, key)
  const [millFilter, setMillFilter] = useState('')
  const [blockFilter, setBlockFilter] = useState('')
  const [ticketId, setTicketId] = useState(ticketOptions[0]?.id ?? '')
  const [bankReference, setBankReference] = useState('')
  const [settledOn, setSettledOn] = useState(() => farmTodayIso(timeZone))
  const [receivedIdr, setReceivedIdr] = useState('')
  const [notes, setNotes] = useState('')
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const csvUrl = api.harvestDeliveriesCsvUrl(farmId, from, to, millFilter || undefined, blockFilter || undefined)

  async function submitSettlement(e: React.FormEvent) {
    e.preventDefault()
    if (!ticketId || !bankReference.trim() || !receivedIdr) return
    setSaving(true)
    setError(null)
    try {
      await api.recordHarvestSettlement(farmId, {
        millTicketId: ticketId,
        bankReference: bankReference.trim(),
        settledOn,
        receivedIdr: Number(receivedIdr),
        notes: notes.trim() || null,
      })
      setBankReference('')
      setReceivedIdr('')
      setNotes('')
      onSettlementRecorded?.()
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err))
    } finally {
      setSaving(false)
    }
  }

  const staleCount = advisories?.staleBunchWeights.length ?? 0
  const overdueCount = advisories?.overdueHarvestRounds.length ?? 0

  return (
    <section
      style={{
        display: 'grid',
        gap: 16,
        marginTop: 16,
      }}
    >
      {/* Advisory banners: stale bunch weights & overdue harvest rounds */}
      {staleCount > 0 && (
        <div
          role="status"
          style={{
            background: ui.warnSoft,
            border: `1px solid ${ui.warnDot}`,
            color: ui.warn,
            borderRadius: 8,
            padding: '10px 14px',
            fontSize: '0.8125rem',
          }}
        >
          <strong>{t('harvestEnh.staleBunchTitle')}:</strong>{' '}
          {staleCount} {t('harvestEnh.staleBunchBody')} (
          {advisories!.staleBunchWeights
            .slice(0, 5)
            .map(s => `${s.zoneCode}: ${s.daysSinceSample == null ? t('harvestEnh.neverSampled') : `${s.daysSinceSample} ${t('harvestEnh.daysAgo')}`}`)
            .join(', ')}
          )
        </div>
      )}

      {overdueCount > 0 && (
        <div
          role="status"
          style={{
            background: ui.badSoft,
            border: `1px solid ${ui.badDot}`,
            color: ui.bad,
            borderRadius: 8,
            padding: '10px 14px',
            fontSize: '0.8125rem',
          }}
        >
          <strong>{t('harvestEnh.overdueRoundTitle')}:</strong>{' '}
          {overdueCount} {t('harvestEnh.overdueRoundBody')} (
          {advisories!.overdueHarvestRounds
            .slice(0, 5)
            .map(b => `${b.blockCode}: ${b.daysSinceHarvest == null ? t('harvestEnh.neverHarvested') : `${b.daysSinceHarvest} ${t('harvestEnh.daysAgo')}`}`)
            .join(', ')}
          )
        </div>
      )}

      {/* Mill Comparison + CSV Export */}
      <div
        style={{
          background: ui.card,
          border: `1px solid ${ui.line}`,
          borderRadius: 10,
          padding: 16,
        }}
      >
        <div
          style={{
            display: 'flex',
            flexWrap: 'wrap',
            alignItems: 'center',
            justifyContent: 'space-between',
            gap: 10,
            marginBottom: 12,
          }}
        >
          <h3 style={{ margin: 0, fontSize: '0.9375rem', color: ui.ink }}>
            {t('harvestEnh.millComparison')}
          </h3>
          <div style={{ display: 'flex', flexWrap: 'wrap', gap: 8, alignItems: 'center' }}>
            <input
              type="text"
              value={millFilter}
              onChange={e => setMillFilter(e.target.value)}
              placeholder={t('harvestEnh.filterMill')}
              style={{
                border: `1px solid ${ui.lineStrong}`,
                borderRadius: 6,
                padding: '5px 8px',
                fontSize: '0.75rem',
                background: ui.card,
                color: ui.ink,
              }}
            />
            {blocks.length > 0 && (
              <select
                value={blockFilter}
                onChange={e => setBlockFilter(e.target.value)}
                style={{
                  border: `1px solid ${ui.lineStrong}`,
                  borderRadius: 6,
                  padding: '5px 8px',
                  fontSize: '0.75rem',
                  background: ui.card,
                  color: ui.ink,
                }}
              >
                <option value="">{t('harvestEnh.filterBlock')}</option>
                {blocks.map(b => (
                  <option key={b.id} value={b.id}>{b.code}</option>
                ))}
              </select>
            )}
            <a
              href={csvUrl}
              download="fruit-deliveries.csv"
              style={{
                background: ui.brand,
                color: ui.onBrand,
                borderRadius: 6,
                padding: '6px 12px',
                fontSize: '0.75rem',
                fontWeight: 600,
                textDecoration: 'none',
              }}
            >
              {t('harvestEnh.exportCsv')}
            </a>
          </div>
        </div>

        {comparisons.length === 0 ? (
          <p style={{ margin: 0, fontSize: '0.8125rem', color: ui.muted }}>{t('harvestEnh.noMillData')}</p>
        ) : (
          <div style={{ overflowX: 'auto' }}>
            <CardTable style={{ width: '100%', borderCollapse: 'collapse', fontSize: '0.8125rem' }}>
              <thead>
                <tr style={{ borderBottom: `1px solid ${ui.line}`, color: ui.secondary, textAlign: 'left' }}>
                  <th style={{ padding: '6px 8px' }}>{t('harvestEnh.colMill')}</th>
                  <th style={{ padding: '6px 8px' }}>{t('harvestEnh.colTickets')}</th>
                  <th style={{ padding: '6px 8px' }}>{t('harvestEnh.colTotalNetKg')}</th>
                  <th style={{ padding: '6px 8px' }}>{t('harvestEnh.colAvgCutPct')}</th>
                  <th style={{ padding: '6px 8px' }}>{t('harvestEnh.colTotalDeductions')}</th>
                  <th style={{ padding: '6px 8px' }}>{t('harvestEnh.colEffectivePrice')}</th>
                </tr>
              </thead>
              <tbody>
                {comparisons.map(m => {
                  const totalDed =
                    m.totalFreightIdr == null && m.totalTaxIdr == null
                      ? null
                      : (m.totalFreightIdr ?? 0) + (m.totalTaxIdr ?? 0)
                  return (
                    <tr key={m.millId} style={{ borderBottom: `1px solid ${ui.line}`, color: ui.ink }}>
                      <td style={{ padding: '8px' }}>{m.millName}</td>
                      <td style={{ padding: '8px' }}>{m.ticketCount}</td>
                      <td style={{ padding: '8px' }}>{fmtNum(m.totalNetKg, 1)}</td>
                      <td style={{ padding: '8px' }}>{fmtNum(m.avgGradingCutPct, 2)}</td>
                      <td style={{ padding: '8px' }}>{fmtNum(totalDed, 0)}</td>
                      <td style={{ padding: '8px', fontWeight: 600 }}>{fmtNum(m.netEffectivePricePerKg, 2)}</td>
                    </tr>
                  )
                })}
              </tbody>
            </CardTable>
          </div>
        )}
      </div>

      {/* Bank Settlement Reconciliation (manager+) */}
      {canReconcileSettlements && (
        <div
          style={{
            background: ui.card,
            border: `1px solid ${ui.line}`,
            borderRadius: 10,
            padding: 16,
          }}
        >
          <div style={{ marginBottom: 10 }}>
            <h3 style={{ margin: 0, fontSize: '0.9375rem', color: ui.ink }}>
              {t('harvestEnh.settlementTitle')}
            </h3>
            <p style={{ margin: '4px 0 0', fontSize: '0.75rem', color: ui.muted }}>
              {t('harvestEnh.managementRecordOnly')}
            </p>
          </div>

          {ticketOptions.length > 0 && (
            <form
              onSubmit={submitSettlement}
              style={{ display: 'flex', flexWrap: 'wrap', gap: 8, alignItems: 'flex-end', marginBottom: 14 }}
            >
              <label style={{ display: 'grid', gap: 4, fontSize: '0.75rem', color: ui.secondary }}>
                {t('harvestEnh.settlementTicket')}
                <select
                  value={ticketId}
                  onChange={e => setTicketId(e.target.value)}
                  style={{ border: `1px solid ${ui.lineStrong}`, borderRadius: 6, padding: '6px 8px', background: ui.card, color: ui.ink }}
                >
                  {ticketOptions.map(opt => (
                    <option key={opt.id} value={opt.id}>
                      {opt.ticketNo} ({opt.millName})
                    </option>
                  ))}
                </select>
              </label>
              <label style={{ display: 'grid', gap: 4, fontSize: '0.75rem', color: ui.secondary }}>
                {t('harvestEnh.bankReference')}
                <input
                  required
                  value={bankReference}
                  onChange={e => setBankReference(e.target.value)}
                  style={{ border: `1px solid ${ui.lineStrong}`, borderRadius: 6, padding: '6px 8px', background: ui.card, color: ui.ink }}
                />
              </label>
              <label style={{ display: 'grid', gap: 4, fontSize: '0.75rem', color: ui.secondary }}>
                {t('harvestEnh.settledOn')}
                <input
                  required
                  type="date"
                  value={settledOn}
                  onChange={e => setSettledOn(e.target.value)}
                  style={{ border: `1px solid ${ui.lineStrong}`, borderRadius: 6, padding: '6px 8px', background: ui.card, color: ui.ink }}
                />
              </label>
              <label style={{ display: 'grid', gap: 4, fontSize: '0.75rem', color: ui.secondary }}>
                {t('harvestEnh.receivedIdr')}
                <input
                  required
                  type="number"
                  min="0"
                  step="0.01"
                  value={receivedIdr}
                  onChange={e => setReceivedIdr(e.target.value)}
                  style={{ border: `1px solid ${ui.lineStrong}`, borderRadius: 6, padding: '6px 8px', width: 150, background: ui.card, color: ui.ink }}
                />
              </label>
              <label style={{ display: 'grid', gap: 4, fontSize: '0.75rem', color: ui.secondary }}>
                {t('harvestEnh.notes')}
                <input
                  value={notes}
                  onChange={e => setNotes(e.target.value)}
                  style={{ border: `1px solid ${ui.lineStrong}`, borderRadius: 6, padding: '6px 8px', background: ui.card, color: ui.ink }}
                />
              </label>
              <button
                type="submit"
                disabled={saving}
                style={{
                  background: ui.brand,
                  color: ui.onBrand,
                  border: 'none',
                  borderRadius: 6,
                  padding: '7px 14px',
                  fontSize: '0.75rem',
                  fontWeight: 600,
                  cursor: saving ? 'default' : 'pointer',
                }}
              >
                {saving ? t('harvestEnh.saving') : t('harvestEnh.recordSettlement')}
              </button>
            </form>
          )}

          {error && (
            <div style={{ color: ui.bad, fontSize: '0.75rem', marginBottom: 8 }}>{error}</div>
          )}

          {settlements.length === 0 ? (
            <p style={{ margin: 0, fontSize: '0.8125rem', color: ui.muted }}>{t('harvestEnh.settlementEmpty')}</p>
          ) : (
            <div style={{ overflowX: 'auto' }}>
              <CardTable style={{ width: '100%', borderCollapse: 'collapse', fontSize: '0.8125rem' }}>
                <thead>
                  <tr style={{ borderBottom: `1px solid ${ui.line}`, color: ui.secondary, textAlign: 'left' }}>
                    <th style={{ padding: '6px 8px' }}>{t('harvestEnh.settlementTicket')}</th>
                    <th style={{ padding: '6px 8px' }}>{t('harvestEnh.bankReference')}</th>
                    <th style={{ padding: '6px 8px' }}>{t('harvestEnh.settledOn')}</th>
                    <th style={{ padding: '6px 8px' }}>{t('harvestEnh.colExpectedNet')}</th>
                    <th style={{ padding: '6px 8px' }}>{t('harvestEnh.colReceived')}</th>
                    <th style={{ padding: '6px 8px' }}>{t('harvestEnh.colVariance')}</th>
                    <th style={{ padding: '6px 8px' }}>{t('harvestEnh.colStatus')}</th>
                  </tr>
                </thead>
                <tbody>
                  {settlements.map(s => {
                    const badgeBg = s.status === 'matched' ? ui.okSoft : s.status === 'short' ? ui.badSoft : ui.warnSoft
                    const badgeFg = s.status === 'matched' ? ui.ok : s.status === 'short' ? ui.bad : ui.warn
                    const label =
                      s.status === 'matched'
                        ? t('harvestEnh.statusMatched')
                        : s.status === 'short'
                          ? t('harvestEnh.statusShort')
                          : t('harvestEnh.statusOver')
                    return (
                      <tr key={s.id} style={{ borderBottom: `1px solid ${ui.line}`, color: ui.ink }}>
                        <td style={{ padding: '8px' }}>{s.ticketNo} ({s.millName})</td>
                        <td style={{ padding: '8px' }}>{s.bankReference}</td>
                        <td style={{ padding: '8px' }}>{s.settledOn}</td>
                        <td style={{ padding: '8px' }}>{fmtNum(s.expectedNetIdr, 0)}</td>
                        <td style={{ padding: '8px' }}>{fmtNum(s.receivedIdr, 0)}</td>
                        <td style={{ padding: '8px' }}>{fmtNum(s.varianceIdr, 0)}</td>
                        <td style={{ padding: '8px' }}>
                          <span
                            style={{
                              display: 'inline-block',
                              padding: '2px 8px',
                              borderRadius: 999,
                              fontSize: '0.75rem',
                              fontWeight: 600,
                              background: badgeBg,
                              color: badgeFg,
                            }}
                          >
                            {label}
                          </span>
                        </td>
                      </tr>
                    )
                  })}
                </tbody>
              </CardTable>
            </div>
          )}
        </div>
      )}
    </section>
  )
}
