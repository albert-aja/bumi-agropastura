import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { ZoneSummary } from '../types/api'
import { ZoneHeader } from './ZoneWorkspace'

const zone: ZoneSummary = {
  id: 'z1',
  farmId: 'f1',
  farmName: 'Alpha',
  code: 'Z1',
  name: 'North',
  areaM2: 1000,
  soilCode: 'loam',
  fieldCapacityMm: 150,
  wiltingPointMm: 60,
  cropCode: 'CORN',
  stage: 'growing',
  latestSnapshotId: 's1',
  latestRunId: null,
  latestSnapshotDate: '2026-03-05',
  latestClosingMm: 120,
  latestWaterStatus: 'OK',
  openAlertCount: 1,
  activePhiUntilDate: null,
}

describe('ZoneHeader staleness', () => {
  it('shows Possibly stale when the latest snapshot date is stale', () => {
    const html = renderToStaticMarkup(<ZoneHeader zone={zone} history={[]} locale="en" staleFrom="2026-03-04" />)
    expect(html).toContain('Possibly stale')
  })

  it('hides Possibly stale when the latest snapshot date is fresh', () => {
    const html = renderToStaticMarkup(<ZoneHeader zone={zone} history={[]} locale="en" staleFrom="2026-03-06" />)
    expect(html).not.toContain('Possibly stale')
  })
})
