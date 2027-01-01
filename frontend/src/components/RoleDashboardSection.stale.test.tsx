// @vitest-environment jsdom
import { act } from 'react'
import { createRoot } from 'react-dom/client'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { Farm, OwnerDashboard } from '../types/api'

const api = vi.hoisted(() => ({ ownerDashboard: vi.fn(), managerDashboard: vi.fn(), supervisorDashboard: vi.fn() }))
vi.mock('../api/client', async (original) => ({ ...(await original<object>()), api }))
const { default: RoleDashboardSection } = await import('./RoleDashboardSection')

;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true

const farms = () => [{ id: 'f1', code: 'F1', name: 'Farm', role: 'owner', timezone: 'Asia/Jakarta' } as Farm]

const answer = (farmName: string): OwnerDashboard => ({
  organizationId: 'o1', from: '2026-12-01', to: '2026-12-26', currency: 'IDR',
  farmCount: 1, totalLotsInPeriod: 0, totalWeightKg: 0, totalQuarantinedLots: 0,
  totalIncomeIdr: null, knownTotalCostIdr: null, totalCostIdr: null, marginIdr: null,
  incomplete: true, totalOverBudgetCount: 0, totalCriticalAlerts: 0, totalHeatStressPens: 0,
  farms: [{
    farmId: 'f1', farmCode: 'F1', farmName, lotsInPeriod: 0, lotsWeightKg: 0, quarantinedLots: 0,
    totalIncomeIdr: null, knownTotalCostIdr: null, totalCostIdr: null, marginIdr: null,
    incomplete: true, missingReasons: [], overBudgetCount: 0, criticalAlerts: 0, heatStressPens: 0,
  }],
})

function deferred() {
  let resolve!: (d: OwnerDashboard) => void
  let reject!: (e: Error) => void
  const promise = new Promise<OwnerDashboard>((ok, no) => { resolve = ok; reject = no })
  return { promise, resolve, reject }
}

/** Mounts, then refreshes the farms as App's loadAll() does, leaving two owner requests in flight. */
async function twoInFlight() {
  const older = deferred()
  const newer = deferred()
  api.ownerDashboard.mockReturnValueOnce(older.promise).mockReturnValueOnce(newer.promise)
  const host = document.body.appendChild(document.createElement('div'))
  const root = createRoot(host)
  await act(async () => root.render(<RoleDashboardSection farms={farms()} locale="en" />))
  await act(async () => root.render(<RoleDashboardSection farms={farms()} locale="en" />))
  expect(api.ownerDashboard).toHaveBeenCalledTimes(2)
  const close = async () => { await act(async () => root.unmount()); host.remove() }
  return { host, older, newer, close }
}

describe('RoleDashboardSection refresh', () => {
  beforeEach(() => vi.resetAllMocks())

  it('keeps the newer answer when an older one arrives late', async () => {
    const ui = await twoInFlight()
    await act(async () => ui.newer.resolve(answer('Newer farm')))
    await act(async () => ui.older.resolve(answer('Older farm')))
    expect(ui.host.textContent).toContain('Newer farm')
    expect(ui.host.textContent).not.toContain('Older farm')
    await ui.close()
  })

  it('does not show the failure of a superseded request', async () => {
    const ui = await twoInFlight()
    await act(async () => ui.newer.resolve(answer('Newer farm')))
    await act(async () => ui.older.reject(new Error('older request timed out')))
    expect(ui.host.textContent).not.toContain('older request timed out')
    await ui.close()
  })
})
