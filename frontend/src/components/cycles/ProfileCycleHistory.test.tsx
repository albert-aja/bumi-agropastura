// @vitest-environment jsdom
import { act } from 'react'
import { createRoot, type Root } from 'react-dom/client'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { CycleHistoryRow, CycleMetric, Farm, OrgProfileSummary } from '../../types/api'

const api = vi.hoisted(() => ({ cycleHistory: vi.fn() }))
vi.mock('../../api/client', async (original) => ({ ...(await original<object>()), api }))
const { default: ProfileCycleHistory } = await import('./ProfileCycleHistory')

;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true

let root: Root | undefined
let box: HTMLDivElement
afterEach(() => { act(() => root?.unmount()); box?.remove(); vi.resetAllMocks() })

const metric = (key: CycleMetric['key'], actual: number | null): CycleMetric =>
  ({ key, planned: null, actual, diff: null, verdict: null, missing: [] })
const row = (id: string, version: number, metrics: CycleMetric[]): CycleHistoryRow => ({
  subjectId: id, subjectType: 'herd', label: id, profileVersionId: `v${version}`, profileVersion: version,
  startedOn: '2026-01-01', endedOn: '2026-03-01', metrics, notes: [],
})

async function render(rows: CycleHistoryRow[]) {
  api.cycleHistory.mockResolvedValue(rows)
  box = document.body.appendChild(document.createElement('div'))
  root = createRoot(box)
  await act(async () => {
    root!.render(<ProfileCycleHistory farms={[{ id: 'f1', name: 'Farm 1' } as Farm]} kind="species" locale="en"
      profiles={[{ profileId: 'p1', code: 'GOAT', name: 'Goat' } as OrgProfileSummary]} />)
  })
}

describe('ProfileCycleHistory', () => {
  it('averages only the cycles that have a value and says how many', async () => {
    await render([row('A', 2, [metric('fcr', 1.2)]), row('B', 2, [metric('fcr', 1.5)]),
      row('C', 1, [metric('fcr', 1.26)]), row('D', 1, [metric('fcr', null)])])
    expect(api.cycleHistory).toHaveBeenCalledWith('f1', 'species', 'p1')
    expect(box.textContent).toContain('Feed per kg (FCR) 1.32, average of 3 cycles')
    expect(box.textContent).toContain('Version 1')
  })

  it('offers no button that could change a profile', async () => {
    await render([row('A', 1, [metric('fcr', 1.2)])])
    expect(box.querySelectorAll('button')).toHaveLength(0)
  })

  it('says when there are no closed cycles', async () => {
    await render([])
    expect(box.textContent).toContain('No closed cycle uses this profile yet')
  })
})
