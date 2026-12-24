import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import AlertHistory from './AlertHistory'
import type { AlertTransition } from '../types/api'

const rows: AlertTransition[] = [
  { id: 't1', alertId: 'a1', fromStatus: null, toStatus: 'OPEN', actorUserId: null, reason: 'raised by run', createdAt: '2026-12-01T01:00:00Z' },
  { id: 't2', alertId: 'a1', fromStatus: 'OPEN', toStatus: 'ACKNOWLEDGED', actorUserId: 'me-id', reason: null, createdAt: '2026-12-02T01:00:00Z' },
  { id: 't3', alertId: 'a1', fromStatus: 'ACKNOWLEDGED', toStatus: 'RESOLVED', actorUserId: '3f2a91c0-1111-2222-3333-444455556666', reason: null, createdAt: '2026-12-03T01:00:00Z' },
]
const html = (props: Partial<Parameters<typeof AlertHistory>[0]> = {}) =>
  renderToString(<AlertHistory code="LOW_MOISTURE" transitions={rows} currentUserId="me-id" onClose={() => {}} {...props} />)

describe('AlertHistory', () => {
  it('names the actor as System, You or a short user id', () => {
    const h = html()
    expect(h).toContain('System')
    expect(h).toContain('You')
    expect(h).toContain('User 3f2a91c0')
    expect(h).not.toContain('3f2a91c0-1111')
  })
  it('shows the alert code, status changes and reason in the order given', () => {
    const h = html()
    expect(h).toContain('LOW_MOISTURE')
    expect(h).toContain('raised by run')
    expect(h.indexOf('>Open<')).toBeLessThan(h.indexOf('>Resolved<'))
  })
  it('translates to Indonesian', () => {
    const h = html({ locale: 'id' })
    expect(h).toContain('Riwayat peringatan')
    expect(h).toContain('Anda')
    expect(h).toContain('Sistem')
  })
  it('shows loading, empty and error states', () => {
    expect(html({ transitions: null })).toContain('Loading')
    expect(html({ transitions: [] })).toContain('No history')
    const failed = html({ transitions: null, error: 'boom' })
    expect(failed).toContain('boom')
    expect(failed).not.toContain('Loading')
  })
})
