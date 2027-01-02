import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { HarvestWriteOff } from '../../types/api'
import { HarvestWriteOffList } from './HarvestWriteOffsCard'

const rows: HarvestWriteOff[] = [
  {
    id: 'w1',
    zoneId: 'z1',
    zoneCode: 'Z-01',
    zoneName: 'Block A',
    bunches: 14,
    reason: 'rotten',
    note: 'Left in rain',
    alertId: 'a1',
    recordedBy: 'u1',
    recordedByName: null,
    createdAt: '2027-01-01T08:00:00Z',
    lossStatus: null,
    photos: [],
  },
  {
    id: 'w2',
    zoneId: 'z2',
    zoneCode: 'Z-02',
    zoneName: 'Block B',
    bunches: 5,
    reason: 'spill',
    note: null,
    alertId: null,
    recordedBy: 'u2',
    recordedByName: 'Budi',
    createdAt: '2027-01-01T09:00:00Z',
    lossStatus: 'pending',
    photos: [],
  },
]

describe('HarvestWriteOffList', () => {
  it('lists unflagged and flagged write-offs with photo upload and — for missing recorder', () => {
    const html = renderToStaticMarkup(
      <HarvestWriteOffList farmId="f1" rows={rows} locale="en" onChanged={() => {}} />,
    )
    expect(html).toContain('Z-01 · Block A')
    expect(html).toContain('Unflagged')
    expect(html).toContain('Not final')
    expect(html).toContain('Recorded by —')
    expect(html).toContain('Add photo')
  })

  it('renders empty state in Indonesian when no write-offs exist', () => {
    const html = renderToStaticMarkup(
      <HarvestWriteOffList farmId="f1" rows={[]} locale="id" onChanged={() => {}} />,
    )
    expect(html).toContain('Belum ada penghapusan panen yang dicatat.')
  })
})
