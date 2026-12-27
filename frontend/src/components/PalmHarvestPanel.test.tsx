import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import { buildPalmHarvestRequest } from '../lib/palmHarvest'
import type { PalmBlockSummary } from '../types/api'
import { PalmBlockTable } from './PalmHarvestPanel'

const block: PalmBlockSummary = {
  blockId: 'b1',
  blockCode: 'B-01',
  blockName: 'North Estate',
  plantingYear: 2016,
  targetRotationDays: 10,
  areaM2: 20000,
  areaHa: 2,
  entryCount: 2,
  bunchCount: 120,
  weighedBunchCount: 100,
  totalWeightKg: 2000,
  avgBunchWeightKg: 20,
  yieldTonPerHa: 1,
  palmCount: 140,
  palmsPerHa: 70,
  kgPerPalm: 7.14,
  unharvestedBunches: 2,
  uncollectedBunches: 3,
  totalBunchLosses: 5,
  looseFruitLossKg: null,
  lossRatePct: 4,
  lastHarvestDate: '2026-04-01',
  latestRotationDays: 9,
  avgRotationDays: 8.5,
  daysSinceLastHarvest: 14,
  rotationOverdue: true,
}

describe('PalmHarvestPanel', () => {
  it('keeps observed 0 bunches and leaves blank optional weight and losses null', () => {
    const req = buildPalmHarvestRequest({
      id: 'e1',
      blockId: 'b1',
      harvestDate: '2026-04-10',
      bunchCount: '0',
      totalWeightKg: '',
      unharvestedBunches: '',
      uncollectedBunches: '0',
      looseFruitLossKg: '',
      harvesterName: '  ',
      note: '',
      observedAt: '2026-04-10T08:00:00Z',
    })
    expect(req).toEqual({
      id: 'e1',
      blockId: 'b1',
      harvestDate: '2026-04-10',
      bunchCount: 0,
      totalWeightKg: null,
      unharvestedBunches: null,
      uncollectedBunches: 0,
      looseFruitLossKg: null,
      harvesterName: null,
      note: null,
      observedAt: '2026-04-10T08:00:00Z',
    })
    expect(
      buildPalmHarvestRequest({
        id: 'e2',
        blockId: 'b1',
        harvestDate: '2026-04-10',
        bunchCount: '',
        totalWeightKg: '',
        unharvestedBunches: '',
        uncollectedBunches: '',
        looseFruitLossKg: '',
        harvesterName: '',
        note: '',
        observedAt: '2026-04-10T08:00:00Z',
      }),
    ).toBeNull()
  })

  it('shows rotation overdue badge and gates edit profile by supervisor role', () => {
    const supervisorHtml = renderToString(
      <PalmBlockTable blocks={[block]} locale="en" canManage={true} onEdit={() => {}} />,
    ).replace(/<!-- -->/g, '')
    expect(supervisorHtml).toContain('B-01')
    expect(supervisorHtml).toContain('2016')
    expect(supervisorHtml).toContain('Overdue')
    expect(supervisorHtml).toContain('Edit profile')

    const operatorHtml = renderToString(
      <PalmBlockTable blocks={[block]} locale="id" canManage={false} onEdit={() => {}} />,
    ).replace(/<!-- -->/g, '')
    expect(operatorHtml).toContain('Terlambat')
    expect(operatorHtml).not.toContain('Ubah profil')
  })

  it('renders em dash for missing yield and rotation target', () => {
    const emptyBlock: PalmBlockSummary = {
      ...block,
      plantingYear: null,
      targetRotationDays: null,
      yieldTonPerHa: null,
      palmCount: null,
      palmsPerHa: null,
      kgPerPalm: null,
      avgBunchWeightKg: null,
      avgRotationDays: null,
      latestRotationDays: null,
      lastHarvestDate: null,
      daysSinceLastHarvest: null,
      rotationOverdue: false,
    }
    const html = renderToString(
      <PalmBlockTable blocks={[emptyBlock]} locale="en" canManage={false} onEdit={() => {}} />,
    )
    expect(html).toContain('—')
    expect(html).not.toContain('Overdue')
  })

  it('auto-fills single-zone block and requires zone for multi-zone block', () => {
    const single = buildPalmHarvestRequest({
      id: 'e3',
      blockId: 'b1',
      harvestDate: '2026-04-10',
      bunchCount: '20',
      totalWeightKg: '',
      unharvestedBunches: '',
      uncollectedBunches: '',
      looseFruitLossKg: '',
      harvesterName: '',
      note: '',
      observedAt: '2026-04-10T08:00:00Z',
      blockZones: [{ id: 'z1' }],
    })
    expect(single?.zoneId).toBe('z1')

    expect(
      buildPalmHarvestRequest({
        id: 'e4',
        blockId: 'b1',
        harvestDate: '2026-04-10',
        bunchCount: '20',
        totalWeightKg: '',
        unharvestedBunches: '',
        uncollectedBunches: '',
        looseFruitLossKg: '',
        harvesterName: '',
        note: '',
        observedAt: '2026-04-10T08:00:00Z',
        blockZones: [{ id: 'z1' }, { id: 'z2' }],
      }),
    ).toBeNull()

    const chosen = buildPalmHarvestRequest({
      id: 'e5',
      blockId: 'b1',
      zoneId: 'z2',
      harvestDate: '2026-04-10',
      bunchCount: '20',
      totalWeightKg: '',
      unharvestedBunches: '',
      uncollectedBunches: '',
      looseFruitLossKg: '',
      harvesterName: '',
      note: '',
      observedAt: '2026-04-10T08:00:00Z',
      blockZones: [{ id: 'z1' }, { id: 'z2' }],
    })
    expect(chosen?.zoneId).toBe('z2')
  })
})
