import { afterEach, describe, expect, it, vi } from 'vitest'
import { api } from '../api/client'
import type { Farm, ZoneSummary } from '../types/api'
import { loadBriefingExtras } from './briefingData'

const farm = { id: 'f-1', name: 'Kebun', timezone: 'Asia/Jakarta', role: 'supervisor' } as Farm
const zones = [{ id: 'z-1', code: 'A1' }] as ZoneSummary[]
const access = {
  modulesByFarm: { 'f-1': { field_ops: true, crop_plantation: true, livestock: true } },
  scopesByFarm: { 'f-1': ['all'] },
}

const stub = () => {
  vi.spyOn(api, 'listShiftHandovers').mockResolvedValue([])
  vi.spyOn(api, 'workOrders').mockResolvedValue([
    { title: 'Late', zoneId: 'z-1', dueDate: '2000-01-01', status: 'assigned', priority: 'high' },
    { title: 'Done', zoneId: null, dueDate: '2000-01-01', status: 'completed', priority: 'low' },
  ] as never)
  vi.spyOn(api, 'irrigationPlans').mockResolvedValue([
    { zoneId: 'z-1', planDate: '2026-12-29', plannedDepthMm: 5, status: 'suggested' },
    { zoneId: 'z-1', planDate: '2026-12-29', plannedDepthMm: 5, status: 'planned' },
  ] as never)
  vi.spyOn(api, 'unsettledFeedings').mockResolvedValue({ feedings: [], unlinkedIssues: [] })
}

afterEach(() => vi.restoreAllMocks())

describe('loadBriefingExtras', () => {
  it('keeps only overdue open work and plans waiting for action', async () => {
    stub()
    const out = await loadBriefingExtras([farm], zones, access)
    expect(out.overdueWorkOrders).toEqual([{ title: 'Late', zoneCode: 'A1', dueDate: '2000-01-01', priority: 'high' }])
    expect(out.pendingIrrigationPlans?.map((p) => p.status)).toEqual(['suggested'])
    expect(out.unsettledFeedShortfalls).toEqual([])
  })

  it('returns null, not empty, for a failed or out-of-scope source', async () => {
    stub()
    vi.spyOn(api, 'listShiftHandovers').mockRejectedValue(new Error('offline'))
    const out = await loadBriefingExtras([{ ...farm, role: 'field_operator' }], zones,
      { ...access, scopesByFarm: { 'f-1': ['field_ops'] } })
    expect(out.shiftHandovers).toBeNull()
    expect(out.pendingIrrigationPlans).toBeNull()
    expect(out.unsettledFeedShortfalls).toBeNull()
  })

  it('leaves a section out when no farm has the module', async () => {
    stub()
    const out = await loadBriefingExtras([farm], zones, { modulesByFarm: { 'f-1': {} } })
    expect(out.overdueWorkOrders).toBeUndefined()
    expect(out.pendingIrrigationPlans).toBeUndefined()
    expect(out.unsettledFeedShortfalls).toBeUndefined()
  })
})
