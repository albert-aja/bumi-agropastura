import { describe, expect, it } from 'vitest'
import type { ZoneSummary } from '../types/api'
import { filterZones, pageOf } from './zoneFilter'

const zone = (n: number, status: ZoneSummary['latestWaterStatus'], alerts = 0): ZoneSummary => ({
  id: `z-${n}`,
  farmId: 'f1',
  farmName: 'Alpha',
  code: `Z${n}`,
  name: `Zone ${n}`,
  areaM2: 1000,
  soilCode: 'loam',
  fieldCapacityMm: 150,
  wiltingPointMm: 60,
  cropCode: 'CORN',
  stage: 'growing',
  latestSnapshotId: null,
  latestRunId: null,
  latestSnapshotDate: null,
  latestClosingMm: null,
  latestWaterStatus: status,
  openAlertCount: alerts,
  activePhiUntilDate: null,
})

describe('zoneFilter', () => {
  it('filters none status, alertsOnly, and combines filters', () => {
    const zs = [
      zone(1, 'OK', 0),
      zone(2, 'STRESS', 1),
      zone(3, null, 2),
      zone(4, null, 0),
    ]
    expect(filterZones(zs, { query: '', status: 'none', alertsOnly: false }).map((z) => z.id)).toEqual(['z-3', 'z-4'])
    expect(filterZones(zs, { query: '', status: '', alertsOnly: true }).map((z) => z.id)).toEqual(['z-2', 'z-3'])
    expect(filterZones(zs, { query: 'zone 3', status: 'none', alertsOnly: true }).map((z) => z.id)).toEqual(['z-3'])
  })

  it('computes 1-based page for selected zone', () => {
    const zs = Array.from({ length: 15 }, (_, i) => zone(i + 1, 'OK'))
    expect(pageOf(zs, 'z-13', 12)).toBe(2)
    expect(pageOf(zs, 'missing', 12)).toBe(1)
    expect(pageOf(zs, null, 12)).toBe(1)
  })
})
