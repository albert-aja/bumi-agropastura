import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it, vi } from 'vitest'
import type { Alert } from '../types/api'
import AlertActionDialog from './AlertActionDialog'

const makeAlert = (code: string): Alert => ({
  id: 'a1',
  zoneId: 'z1',
  code,
  severity: 'CRITICAL',
  status: 'OPEN',
  message: 'check',
  details: {},
  firstSeenDate: '2026-03-01',
  lastSeenDate: '2026-03-02',
  occurrenceCount: 1,
  resolvedAt: null, lastRunId: null,
})

describe('AlertActionDialog', () => {
  it('blocks resolving a compliance alert without a reason', () => {
    const html = renderToStaticMarkup(
      <AlertActionDialog alert={makeAlert('PHI_CONFLICT_ON_HARVEST')} verb="resolve" locale="en" onConfirm={vi.fn()} onClose={vi.fn()} />,
    )
    expect(html).toContain('disabled=""')
    expect(html).toContain('Write why before closing this alert.')
  })

  it('allows resolving a normal alert without a reason', () => {
    const html = renderToStaticMarkup(
      <AlertActionDialog alert={makeAlert('HEAT_STRESS')} verb="resolve" locale="en" onConfirm={vi.fn()} onClose={vi.fn()} />,
    )
    expect(html).not.toContain('disabled=""')
    expect(html).not.toContain('Write why before closing this alert.')
  })

  it('shows harvest reason selector for HARVEST_NOT_COLLECTED', () => {
    const html = renderToStaticMarkup(
      <AlertActionDialog
        alert={{ ...makeAlert('HARVEST_NOT_COLLECTED'), details: { overdueBunches: 12 } }}
        verb="resolve"
        locale="en"
        onConfirm={vi.fn()}
        onClose={vi.fn()}
      />,
    )
    expect(html).toContain('<select')
    expect(html).toContain('12')
    expect(html).not.toContain('disabled=""')
  })
})
