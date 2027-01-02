// @vitest-environment jsdom
import { act } from 'react'
import { createRoot } from 'react-dom/client'
import { describe, expect, it, vi } from 'vitest'
import type { Farm, ZoneSummary } from '../types/api'

const api = vi.hoisted(() => ({
  currentReadings: vi.fn(), irrigationPlans: vi.fn(), workOrders: vi.fn(),
  farmSnapshots: vi.fn(), cropStageTimeline: vi.fn(),
}))
vi.mock('../api/client', async (original) => ({ ...(await original<object>()), api }))
const { default: IncompleteQueue } = await import('./IncompleteQueue')

;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true

const farm = (id: string, name: string) => ({ id, name, timezone: 'Asia/Jakarta' }) as Farm

describe('IncompleteQueue', () => {
  it('lists zones without a reading and says when a farm failed', async () => {
    api.currentReadings.mockResolvedValue({})
    api.irrigationPlans.mockImplementation(async (farmId: string) => {
      if (farmId === 'f2') throw new Error('boom')
      return []
    })
    api.workOrders.mockResolvedValue([])
    api.farmSnapshots.mockResolvedValue({})
    api.cropStageTimeline.mockResolvedValue([])
    const zones = [{ id: 'z1', farmId: 'f1', code: 'Z-01', name: 'North' } as ZoneSummary]
    const host = document.body.appendChild(document.createElement('div'))
    const root = createRoot(host)
    await act(async () => root.render(
      <IncompleteQueue farms={[farm('f1', 'One'), farm('f2', 'Two')]} zones={zones} locale="en"
        onOpenZone={() => {}} onNavigate={() => {}} />,
    ))
    expect(host.textContent).toContain('Z-01 · North')
    expect(host.textContent).toContain('Two')
    expect(host.textContent).toContain('boom')
    await act(async () => root.unmount())
    host.remove()
  })
})
