// @vitest-environment jsdom
import { act } from 'react'
import { createRoot, type Root } from 'react-dom/client'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { AnimalGroup, Farm } from '../../types/api'

const api = vi.hoisted(() => ({
  animalGroups: vi.fn(), groupAnalytics: vi.fn(), penAnalytics: vi.fn(), pens: vi.fn(), alerts: vi.fn(), bootstrap: vi.fn(),
  cycleTargets: vi.fn(), cycleScorecards: vi.fn(), closeAnimalGroup: vi.fn(), unconfirmedModules: vi.fn(),
}))
vi.mock('../../api/client', async (original) => ({ ...(await original<object>()), api }))
const { default: HerdCycleSection } = await import('./HerdCycleSection')
const { default: HerdIntelligence } = await import('../HerdIntelligence')

;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true

const group = (id: string, closedOn: string | null): AnimalGroup => ({
  id, code: id, name: id, species: 'goat', penId: 'p1', headCount: closedOn ? 0 : 5, quarantined: false,
  withdrawalUntil: null, placedOn: '2026-01-01', ageDays: null, placedAgeDays: null, closedOn,
})
const empty = { endOn: null, yieldKg: null, survivalPct: null, fcr: null }
let root: Root | undefined
let box: HTMLDivElement
afterEach(() => { act(() => root?.unmount()); box?.remove(); vi.resetAllMocks() })

async function render(node: React.ReactNode) {
  api.cycleTargets.mockResolvedValue({ current: empty, suggested: empty, locked: false })
  api.cycleScorecards.mockResolvedValue([])
  box = document.body.appendChild(document.createElement('div'))
  root = createRoot(box)
  await act(async () => { root!.render(node) })
}
const section = (g: AnimalGroup, canManage: boolean) => (
  <HerdCycleSection farmId="f1" group={g} canManage={canManage} canSeeCost={false} timeZone="Asia/Jakarta"
    locale="en" onClosed={() => {}} />
)
const closeButton = () => [...box.querySelectorAll('button')].find((b) => b.textContent === 'Close flock')

describe('HerdCycleSection', () => {
  it('offers closing only to someone who manages the flock', async () => {
    await render(section(group('G1', null), true))
    expect(closeButton()).toBeDefined()
    act(() => root!.unmount())
    box.remove()
    await render(section(group('G1', null), false))
    expect(closeButton()).toBeUndefined()
  })

  it('shows the scorecard of a closed flock and no close button', async () => {
    await render(section(group('G1', '2026-05-01'), true))
    expect(api.cycleScorecards).toHaveBeenCalledWith('f1', 'herd', 'G1')
    expect(closeButton()).toBeUndefined()
  })

  it('lists closed flocks apart from the active ones', async () => {
    api.animalGroups.mockResolvedValue([group('OPEN-1', null), group('DONE-1', '2026-05-01')])
    api.groupAnalytics.mockResolvedValue([])
    api.penAnalytics.mockResolvedValue([])
    api.pens.mockResolvedValue([])
    api.alerts.mockResolvedValue([])
    api.bootstrap.mockResolvedValue({ farms: [] })
    api.unconfirmedModules.mockResolvedValue([])
    const farm = { id: 'f1', role: 'supervisor', timezone: 'Asia/Jakarta' } as Farm
    await render(<HerdIntelligence farm={farm} tab="herds" locale="en" />)
    const active = box.querySelector('table')!
    expect(active.textContent).toContain('OPEN-1')
    expect(active.textContent).not.toContain('DONE-1')
    expect(box.textContent).toContain('Closed cycles')
    expect(box.textContent).toContain('DONE-1')
  })
})
