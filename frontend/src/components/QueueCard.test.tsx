import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it, vi } from 'vitest'
import type { QueueItem } from './ActionQueue'
import QueueCard, { queueCounts } from './QueueCard'

const item = (over: Partial<QueueItem['alert']> = {}): QueueItem => ({
  farmId: 'f1',
  zoneCode: 'Z1',
  zoneName: 'Zone 1',
  alert: {
    id: 'a1',
    zoneId: 'z1',
    code: 'HEAT_STRESS',
    severity: 'CRITICAL',
    status: 'OPEN',
    message: 'Too hot',
    details: {},
    firstSeenDate: '2026-03-01',
    lastSeenDate: '2026-03-05',
    occurrenceCount: 2,
    resolvedAt: null, lastRunId: null,
    ...over,
  },
})

describe('QueueCard', () => {
  it('shows severity text, zone code, and last seen date', () => {
    const html = renderToStaticMarkup(<QueueCard item={item()} locale="en" onOpen={vi.fn()} />)
    expect(html).toContain('Critical')
    expect(html).toContain('Z1')
    expect(html).toContain('5 Mar 2026')
    expect(html).toContain('<button')
  })

  it('renders no open button for a farm-level alert', () => {
    const html = renderToStaticMarkup(<QueueCard item={item({ zoneId: null })} locale="en" onOpen={vi.fn()} />)
    expect(html).not.toContain('<button')
  })

  it('counts severities with zero for missing levels', () => {
    expect(queueCounts([item({ severity: 'CRITICAL' }), item({ id: 'a2', severity: 'CRITICAL' })])).toEqual({
      CRITICAL: 2,
      WARNING: 0,
      INFO: 0,
    })
  })
})
