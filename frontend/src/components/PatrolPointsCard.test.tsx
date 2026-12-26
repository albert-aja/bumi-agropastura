import { describe, expect, it, vi } from 'vitest'
import { renderToString } from 'react-dom/server'
import type { PatrolPoint, PatrolPointVisit } from '../types/api'

vi.mock('./FireMap', () => ({ default: () => null }))
const { PatrolPointsView, pointFormError } = await import('./PatrolPointsCard')

const visit = (over: Partial<PatrolPointVisit> = {}): PatrolPointVisit => ({
  pointId: 'p1', name: 'North Gate', lat: 1.5, lon: 102.1, radiusM: 50,
  visitedAt: null, proven: false, lastVisitedAt: null, ...over,
})

const point = (over: Partial<PatrolPoint> = {}): PatrolPoint => ({
  id: 'p1', name: 'North Gate', lat: 1.5, lon: 102.1, radiusM: 50,
  note: null, createdAt: '2026-09-10T01:00:00Z', retiredAt: null, ...over,
})

const render = (visits: PatrolPointVisit[], activePoints: PatrolPoint[] = []) =>
  renderToString(
    <PatrolPointsView
      visits={visits}
      activePoints={activePoints}
      date="2026-09-10"
      locale="en"
      when={(iso) => iso}
    />,
  ).replace(/<!-- -->/g, '')

describe('PatrolPointsCard', () => {
  it('shows empty-farm instructions and the unsynced-phones note', () => {
    const h = render([])
    expect(h).toContain('No fixed patrol points yet')
    expect(h).toContain('Phones that have not synced yet are not counted.')
  })

  it('shows unvisited count first and marks visited points without GPS proof', () => {
    const h = render([
      visit({ pointId: 'p1', name: 'Gate A', visitedAt: null }),
      visit({ pointId: 'p2', name: 'Gate B', visitedAt: '2026-09-10T02:00:00Z', proven: false }),
      visit({ pointId: 'p3', name: 'Gate C', visitedAt: '2026-09-10T03:00:00Z', proven: true }),
    ], [point({ id: 'p1', name: 'Gate A' })])
    expect(h).toContain('Not visited (1)')
    expect(h).toContain('Visited (2)')
    expect(h).toContain('Place not proven')
    expect(h).toContain('Place proven')
    expect(h.indexOf('Not visited (1)')).toBeLessThan(h.indexOf('Visited (2)'))
  })

  it('validates name, coordinates and proof radius like the server', () => {
    expect(pointFormError({ name: '', lat: '1.5', lon: '102.1', radiusM: '50', note: '' })).toBe('invalidName')
    expect(pointFormError({ name: 'A', lat: '91', lon: '102.1', radiusM: '50', note: '' })).toBe('invalidCoords')
    expect(pointFormError({ name: 'A', lat: '1.5', lon: '181', radiusM: '50', note: '' })).toBe('invalidCoords')
    expect(pointFormError({ name: 'A', lat: '1.5', lon: '102.1', radiusM: '5', note: '' })).toBe('invalidRadius')
    expect(pointFormError({ name: 'A', lat: '1.5', lon: '102.1', radiusM: '50.5', note: '' })).toBe('invalidRadius')
    expect(pointFormError({ name: 'A', lat: '1.5', lon: '102.1', radiusM: '50', note: '' })).toBeNull()
  })
})

