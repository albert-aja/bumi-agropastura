import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it, vi } from 'vitest'
import type { CalibrationProposal } from '../types/api'
import { CalibrationProposalsView } from './CalibrationProposalsCard'

const sampleProposal: CalibrationProposal = {
  id: 'prop-1',
  organizationId: 'org-1',
  farmId: 'farm-1',
  domain: 'aqua',
  profileId: 'prof-1',
  profileCode: 'TILAPIA',
  profileName: 'Nile Tilapia',
  baseVersionId: 'ver-1',
  baseVersionNo: 1,
  moduleKey: 'aqua.growth',
  sourceRunId: 'run-1',
  sampleCount: 6,
  minSampleThreshold: 3,
  meanError: 0.3,
  meanErrorPct: 20,
  divergenceThresholdPct: 10,
  currentParams: { targetFcr: 1.5 },
  proposedParams: { targetFcr: 1.65 },
  diffSummary: [
    { param: 'targetFcr', current: 1.5, proposed: 1.65, delta: 0.15, deltaPct: 10, unit: 'ratio' },
  ],
  confidenceNote: 'Based on 6 completed samples (confidence: medium).',
  isPlaceholder: true,
  status: 'pending',
  mintedVersionId: null,
  mintedVersionNo: null,
  decisionNote: null,
  decidedBy: null,
  decidedAt: null,
  createdAt: '2026-12-01T00:00:00Z',
}

describe('CalibrationProposalsView', () => {
  it('renders pending diff, placeholder badge, and manager actions in EN and ID', () => {
    const enHtml = renderToStaticMarkup(
      <CalibrationProposalsView
        proposals={[sampleProposal]}
        locale="en"
        onScan={vi.fn()}
        onMint={vi.fn()}
        onDismiss={vi.fn()}
      />,
    )
    expect(enHtml).toContain('Calibration proposals')
    expect(enHtml).toContain('Pending')
    expect(enHtml).toContain('TILAPIA')
    expect(enHtml).toContain('targetFcr')
    expect(enHtml).toContain('1.65')
    expect(enHtml).toContain('Placeholder')
    expect(enHtml).toContain('Mint new profile version')
    expect(enHtml).toContain('Dismiss')

    const idHtml = renderToStaticMarkup(
      <CalibrationProposalsView
        proposals={[sampleProposal]}
        locale="id"
        onScan={vi.fn()}
        onMint={vi.fn()}
        onDismiss={vi.fn()}
      />,
    )
    expect(idHtml).toContain('Usulan kalibrasi profil')
    expect(idHtml).toContain('Menunggu')
    expect(idHtml).toContain('Terbitkan versi profil baru')
    expect(idHtml).toContain('Abaikan')
  })

  it('hides action buttons for approved proposals and shows minted version', () => {
    const approved: CalibrationProposal = {
      ...sampleProposal,
      status: 'approved',
      mintedVersionId: 'ver-2',
      mintedVersionNo: 2,
    }
    const html = renderToStaticMarkup(
      <CalibrationProposalsView
        proposals={[approved]}
        locale="en"
        onMint={vi.fn()}
        onDismiss={vi.fn()}
      />,
    )
    expect(html).toContain('Approved (minted v2)')
    expect(html).not.toContain('Mint new profile version')
  })
})
