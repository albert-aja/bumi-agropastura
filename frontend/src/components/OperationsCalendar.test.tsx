import { describe, expect, it } from 'vitest'
import { groupEventsByDate, monthGrid } from './OperationsCalendar'

describe('OperationsCalendar helpers', () => {
  it('builds a Monday-first padded month grid divisible by 7', () => {
    const grid = monthGrid(2026, 0) // January 2026 starts Thursday (offset 3)
    expect(grid.length % 7).toBe(0)
    expect(grid[0]).toBeNull()
    expect(grid[1]).toBeNull()
    expect(grid[2]).toBeNull()
    expect(grid[3]).toBe('2026-01-01')
    expect(grid.filter(Boolean)).toHaveLength(31)
  })

  it('groups events by ISO date string', () => {
    const grouped = groupEventsByDate([
      { id: '1', date: '2026-01-10', kind: 'work_order', title: 'Inspect pump', detail: 'Assigned', tone: 'INFO' },
      { id: '2', date: '2026-01-10', kind: 'irrigation', title: 'Z1 (12 mm)', detail: 'Planned', tone: 'INFO' },
      { id: '3', date: '2026-01-12', kind: 'vaccination', title: 'Herd A · FMD', detail: 'Due', tone: 'WARNING' },
    ])
    expect(grouped.get('2026-01-10')).toHaveLength(2)
    expect(grouped.get('2026-01-12')).toHaveLength(1)
    expect(grouped.get('2026-01-15')).toBeUndefined()
  })
})
