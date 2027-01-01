// @vitest-environment jsdom
import { act } from 'react'
import { createRoot, type Root } from 'react-dom/client'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { Role } from '../../types/api'

const api = vi.hoisted(() => ({
  cropBatches: vi.fn(), cycleTargets: vi.fn(), cycleScorecards: vi.fn(), closeCropBatch: vi.fn(),
}))
vi.mock('../../api/client', async (original) => ({ ...(await original<object>()), api }))
const { default: CropCycleSection } = await import('./CropCycleSection')

;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true

const empty = { endOn: null, yieldKg: null, survivalPct: null, fcr: null }
let root: Root | undefined
let box: HTMLDivElement
afterEach(() => { act(() => root?.unmount()); box?.remove(); vi.resetAllMocks() })

async function render(role: Role, status: 'active' | 'closed') {
  api.cropBatches.mockResolvedValue([{ id: 'b1', cropCode: 'CORN', startedOn: '2026-01-01',
    lastDay: status === 'closed' ? '2026-04-01' : null, status }])
  api.cycleTargets.mockResolvedValue({ current: empty, suggested: empty, locked: status === 'closed' })
  api.cycleScorecards.mockResolvedValue([])
  box = document.body.appendChild(document.createElement('div'))
  root = createRoot(box)
  await act(async () => {
    root!.render(<CropCycleSection farmId="f1" zoneId="z1" role={role} timeZone="Asia/Jakarta" locale="en" costEnabled />)
  })
}
const closeButton = () => [...box.querySelectorAll('button')].find((b) => b.textContent === 'Close crop')

describe('CropCycleSection', () => {
  it('offers closing to a supervisor', async () => {
    await render('supervisor', 'active')
    expect(closeButton()).toBeDefined()
  })

  it('hides closing from a field operator', async () => {
    await render('field_operator', 'active')
    expect(box.textContent).toContain('CORN')
    expect(closeButton()).toBeUndefined()
  })

  it('still shows the scorecard of a closed crop', async () => {
    await render('supervisor', 'closed')
    expect(box.textContent).toContain('Closed cycles')
    expect(api.cycleScorecards).toHaveBeenCalledWith('f1', 'batch', 'b1')
    expect(closeButton()).toBeUndefined()
  })
})
