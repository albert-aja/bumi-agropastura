import { describe, expect, it, vi } from 'vitest'
import { renderToString } from 'react-dom/server'
import { ActuationView } from './ActuationPanel'
import type { ActuationOverview } from '../types/actuation'

const OVERVIEW: ActuationOverview = {
  status: {
    moduleEnabled: true,
    emergencyStopActive: true,
    activeRuleCount: 1,
    totalCommandCount: 2,
    blockedCommandCount: 1,
    feedbackAnomalyCount: 1,
    publisherMode: 'dry_run_log',
    lastEmergencyStopAt: '2027-01-02T03:00:00Z',
  },
  rules: [
    {
      id: 'rule-1',
      farmId: 'farm-1',
      zoneId: 'z-1',
      name: 'Heat sprinkler (> 45 C)',
      sourceDeviceId: null,
      channel: 'temp_c',
      operator: 'gt',
      thresholdValue: 45,
      targetDeviceId: null,
      actionType: 'sprinkler_on',
      debounceSec: 120,
      cooldownSec: 600,
      maxRuntimeSec: 300,
      staleAfterSec: 300,
      requireFeedbackCheck: true,
      feedbackDeviceId: null,
      enabled: true,
      createdBy: 'u-1',
      createdAt: '2027-01-02T02:00:00Z',
      updatedAt: '2027-01-02T02:00:00Z',
    },
  ],
  commands: [
    {
      id: 'cmd-1',
      farmId: 'farm-1',
      zoneId: 'z-1',
      targetDeviceId: null,
      ruleId: 'rule-1',
      actionType: 'sprinkler_on',
      triggerSource: 'rule',
      maxRuntimeSec: 300,
      statusAtIssue: 'blocked',
      blockReason: 'phi_hold',
      note: null,
      requestedBy: 'u-1',
      expiresAt: null,
      createdAt: '2027-01-02T03:00:00Z',
    },
  ],
  events: [],
  evaluations: [],
}

function render(overrides: Partial<Parameters<typeof ActuationView>[0]> = {}) {
  return renderToString(
    <ActuationView
      farmName="North Estate"
      zones={[]}
      overview={OVERVIEW}
      locale="en"
      onRequestEstop={vi.fn()}
      onConfirmEstop={vi.fn()}
      onCancelEstop={vi.fn()}
      onToggleRule={vi.fn()}
      onRequestDispatch={vi.fn()}
      onConfirmDispatch={vi.fn()}
      onCancelDispatch={vi.fn()}
      selectedZoneId=""
      onZoneChange={vi.fn()}
      selectedAction="sprinkler_on"
      onActionChange={vi.fn()}
      runtimeSec="300"
      onRuntimeChange={vi.fn()}
      note=""
      onNoteChange={vi.fn()}
      {...overrides}
    />,
  )
}

describe('ActuationView', () => {
  it('shows non-advisory badge, emergency stop badge, rules, and blocked command log', () => {
    const html = render()
    expect(html).toContain('NON-ADVISORY')
    expect(html).toContain('EMERGENCY STOP ACTIVE')
    expect(html).toContain('dry_run_log')
    expect(html).toContain('Heat sprinkler (&gt; 45 C)')
    expect(html).toContain('Phi Hold')
  })

  it('renders em dashes (—) when overview has not loaded yet', () => {
    const html = render({ overview: null })
    expect((html.match(/—/g) ?? []).length).toBeGreaterThanOrEqual(4)
  })

  it('renders two-step emergency stop confirmation when requested', () => {
    const html = render({ confirmEstop: true })
    expect(html).toContain('Confirm Emergency Stop')
  })

  it('renders Indonesian labels cleanly', () => {
    const html = render({ locale: 'id' })
    expect(html).toContain('NON-SARAN')
    expect(html).toContain('Henti Darurat')
    expect(html).toContain('Log Audit Perintah')
  })
})
