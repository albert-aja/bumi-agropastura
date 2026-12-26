import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { HorticultureView } from './HorticultureSection'
import type { GrowingMedium, HortCycle, HortSummary, NutrientReading } from '../types/api'

const summary: HortSummary = {
  activeCycles: 1,
  completedCycles: 1,
  activePlants: 400,
  readingsLast30d: 5,
  outOfRangeLast30d: 1,
  totalYieldKg: 64.5,
}

const cycles: HortCycle[] = [{
  id: 'c1',
  farmId: 'f1',
  zoneId: 'z1',
  zoneCode: 'Z1',
  zoneName: 'Hydro Bay',
  cycleCode: 'HYD-001',
  cropName: 'Butterhead Lettuce',
  variety: 'Green Oak',
  systemKind: 'nft',
  growingMediumVersionId: 'mv1',
  mediumName: 'NFT Leafy Solution',
  mediumLabel: null,
  sownOn: '2026-12-01',
  transplantedOn: null,
  expectedHarvestOn: '2026-12-30',
  harvestedOn: null,
  plantCount: 400,
  targetEcMin: 1.2,
  targetEcMax: 1.8,
  targetPhMin: 5.5,
  targetPhMax: 6.5,
  status: 'active',
  yieldKg: null,
  notes: null,
  cycleDays: 25,
  latestEcMsCm: 2.5,
  latestPh: 6.0,
  latestReadingAt: '2026-12-26T08:00:00Z',
  outOfRange: true,
}]

const readings: NutrientReading[] = [{
  id: 'r1',
  farmId: 'f1',
  zoneId: 'z1',
  zoneCode: 'Z1',
  cycleId: 'c1',
  cycleCode: 'HYD-001',
  observedAt: '2026-12-26T08:00:00Z',
  ecMsCm: 2.5,
  ph: 6.0,
  waterTempC: 22.1,
  doMgL: 7.4,
  reservoirAction: 'nutrient_dose',
  solutionVolumeL: 120,
  note: null,
  correctsId: null,
  voided: false,
  ecOutOfRange: true,
  phOutOfRange: false,
}]

const media: GrowingMedium[] = [{
  profileId: 'p1',
  versionId: 'mv1',
  organizationId: null,
  code: 'nft_leafy',
  name: 'NFT Leafy Solution',
  mediumKind: 'nft_solution',
  version: 1,
  targetEcMin: 1.2,
  targetEcMax: 1.8,
  targetPhMin: 5.5,
  targetPhMax: 6.5,
  targetTempMinC: 18,
  targetTempMaxC: 24,
  notes: null,
}]

describe('HorticultureView', () => {
  it('renders cycles with out-of-range advisory badge in English', () => {
    const html = renderToStaticMarkup(
      <HorticultureView locale="en" subTab="cycles" summary={summary} cycles={cycles} readings={readings} media={media} />,
    )
    expect(html).toContain('HYD-001')
    expect(html).toContain('Butterhead Lettuce')
    expect(html).toContain('Out of range')
    expect(html).toContain('Advisory only')
  })

  it('renders readings and media tabs in Indonesian', () => {
    const readingsHtml = renderToStaticMarkup(
      <HorticultureView locale="id" subTab="readings" summary={summary} cycles={cycles} readings={readings} media={media} />,
    )
    expect(readingsHtml).toContain('Penambahan nutrisi')
    expect(readingsHtml).toContain('Di luar rentang')

    const mediaHtml = renderToStaticMarkup(
      <HorticultureView locale="id" subTab="media" summary={summary} cycles={cycles} readings={readings} media={media} />,
    )
    expect(mediaHtml).toContain('NFT Leafy Solution')
    expect(mediaHtml).toContain('Bawaan sistem')
  })

  it('renders empty states cleanly', () => {
    const empty: HortSummary = {
      activeCycles: 0, completedCycles: 0, activePlants: 0, readingsLast30d: 0, outOfRangeLast30d: 0, totalYieldKg: 0,
    }
    const html = renderToStaticMarkup(
      <HorticultureView locale="en" subTab="cycles" summary={empty} cycles={[]} readings={[]} media={[]} />,
    )
    expect(html).toContain('No garden or hydroponic cycles yet')
  })
})
