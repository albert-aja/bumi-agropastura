import { useCallback, useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import type { CalibrationProposal } from '../types/api'
import { Traceable } from './TraceDrawer'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, TableCard, useConfirm } from './ui'

export function CalibrationProposalsView({
  proposals,
  locale,
  busy = false,
  error = '',
  notice = '',
  onScan,
  onMint,
  onDismiss,
}: {
  proposals: CalibrationProposal[]
  locale: Locale
  busy?: boolean
  error?: string
  notice?: string
  onScan?: () => void
  onMint?: (proposal: CalibrationProposal) => void
  onDismiss?: (proposal: CalibrationProposal) => void
}) {
  return (
    <Card className="space-y-3 mx-4 mb-4">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <SectionHeader
          title={t(locale, 'calibration.heading')}
          description={t(locale, 'calibration.subtitle')}
        />
        {onScan && (
          <Button variant="secondary" disabled={busy} onClick={onScan}>
            {t(locale, 'calibration.scan')}
          </Button>
        )}
      </div>

      {error && <Notice tone="error">{error}</Notice>}
      {notice && <p role="status" className="text-sm font-medium">{notice}</p>}

      {proposals.length === 0 ? (
        <EmptyState>{t(locale, 'calibration.empty')}</EmptyState>
      ) : (
        <div className="space-y-3">
          {proposals.map((p) => (
            <div key={p.id} className="rounded border p-3 space-y-2">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <span className="font-semibold">{p.profileName}</span>{' '}
                  <span className="muted font-mono text-xs">{p.profileCode} · v{p.baseVersionNo}</span>{' '}
                  <span className="muted text-xs">({p.moduleKey})</span>
                </div>
                <div className="flex flex-wrap gap-1">
                  {p.isPlaceholder && (
                    <Badge tone="warn">{t(locale, 'calibration.placeholder')}</Badge>
                  )}
                  <Badge tone={p.status === 'approved' ? 'ok' : p.status === 'dismissed' ? 'flag' : 'warn'}>
                    {p.status === 'approved'
                      ? t(locale, 'calibration.status.approved', { v: p.mintedVersionNo ?? p.baseVersionNo + 1 })
                      : t(locale, `calibration.status.${p.status}`)}
                  </Badge>
                </div>
              </div>

              <div className="muted text-xs flex flex-wrap gap-3">
                <span>{t(locale, 'calibration.samples', { n: p.sampleCount, min: p.minSampleThreshold })}</span>
                {p.meanErrorPct != null && (
                  <span>
                    {p.farmId && p.sourceRunId ? (
                      <Traceable farmId={p.farmId} runId={p.sourceRunId} locale={locale}>
                        {t(locale, 'calibration.meanError', { pct: p.meanErrorPct })}
                      </Traceable>
                    ) : (
                      t(locale, 'calibration.meanError', { pct: p.meanErrorPct })
                    )}
                  </span>
                )}
              </div>
              <p className="muted text-xs">{p.confidenceNote}</p>

              {p.diffSummary.length > 0 && (
                <TableCard>
                  <thead>
                    <tr>
                      <th>{t(locale, 'calibration.colParam')}</th>
                      <th>{t(locale, 'calibration.colCurrent')}</th>
                      <th>{t(locale, 'calibration.colProposed')}</th>
                      <th>{t(locale, 'calibration.colDelta')}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {p.diffSummary.map((d) => (
                      <tr key={d.param}>
                        <td className="font-mono text-xs">{d.param}</td>
                        <td>{d.current == null ? '—' : String(d.current)} {d.unit ?? ''}</td>
                        <td className="font-semibold">{d.proposed == null ? '—' : String(d.proposed)} {d.unit ?? ''}</td>
                        <td className="muted text-xs">
                          {d.delta == null ? '—' : `${d.delta > 0 ? '+' : ''}${d.delta}`}
                          {d.deltaPct == null ? '' : ` (${d.deltaPct > 0 ? '+' : ''}${d.deltaPct}%)`}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </TableCard>
              )}

              {p.status === 'pending' && (onMint || onDismiss) && (
                <div className="flex flex-wrap gap-2">
                  {onMint && (
                    <Button variant="primary" disabled={busy} onClick={() => onMint(p)}>
                      {t(locale, 'calibration.action.mint')}
                    </Button>
                  )}
                  {onDismiss && (
                    <Button disabled={busy} onClick={() => onDismiss(p)}>
                      {t(locale, 'calibration.action.dismiss')}
                    </Button>
                  )}
                </div>
              )}
            </div>
          ))}
        </div>
      )}
    </Card>
  )
}

export function CalibrationProposalsCard({ organizationId, locale }: {
  organizationId: string
  locale: Locale
}) {
  const [proposals, setProposals] = useState<CalibrationProposal[]>([])
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [confirm, confirmDialog] = useConfirm(locale)

  const load = useCallback(async () => {
    try {
      const rows = await api.listCalibrationProposals(organizationId)
      setProposals(rows)
    } catch {
      // Non-managers receive 403; hide silently rather than polluting ProfilesPanel for operators.
      setProposals([])
    }
  }, [organizationId])

  useEffect(() => { void load() }, [load])

  const handleScan = async () => {
    setBusy(true); setError(''); setNotice('')
    try {
      await api.scanCalibrationProposals(organizationId)
      await load()
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }

  const handleMint = async (proposal: CalibrationProposal) => {
    const ok = await confirm(
      `${t(locale, 'calibration.confirmMintTitle')} — ${t(locale, 'calibration.confirmMintBody', { code: proposal.profileCode })}`,
    )
    if (!ok) return
    setBusy(true); setError(''); setNotice('')
    try {
      const res = await api.approveCalibrationProposal(organizationId, proposal.id)
      setNotice(t(locale, 'calibration.mintedNotice', { v: res.mintedVersionNo ?? proposal.baseVersionNo + 1 }))
      await load()
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }

  const handleDismiss = async (proposal: CalibrationProposal) => {
    setBusy(true); setError(''); setNotice('')
    try {
      await api.dismissCalibrationProposal(organizationId, proposal.id)
      setNotice(t(locale, 'calibration.dismissedNotice'))
      await load()
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }

  return (
    <>
      {confirmDialog}
      <CalibrationProposalsView
        proposals={proposals}
        locale={locale}
        busy={busy}
        error={error}
        notice={notice}
        onScan={() => void handleScan()}
        onMint={(p) => void handleMint(p)}
        onDismiss={(p) => void handleDismiss(p)}
      />
    </>
  )
}
