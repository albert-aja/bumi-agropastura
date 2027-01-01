import { describe, expect, it, vi } from 'vitest'
import { renderToString } from 'react-dom/server'
import WallboardMode from './WallboardMode'

describe('WallboardMode', () => {
  it('renders KPI summary and missing device counts as em-dash', () => {
    const html = renderToString(
      <WallboardMode
        farmName="Bumi Demo"
        zones={[
          {
            id: 'z1',
            farmId: 'f1',
            farmName: 'Bumi Demo',
            code: 'Z-01',
            name: 'North Block',
            areaM2: 1000,
            cropCode: 'tomato',
            soilCode: 'loam',
            latestWaterStatus: 'CRITICAL',
            latestClosingMm: 10,
            latestSnapshotDate: '2026-12-30',
            latestRunId: 'r1',
            latestSnapshotId: 's1',
            stage: 'vegetative',
            fieldCapacityMm: 40,
            wiltingPointMm: 15,
            openAlertCount: 1,
            activePhiUntilDate: null,
          },
        ]}
        queue={[]}
        devices={null}
        locale="en"
        onRefresh={vi.fn()}
        onClose={vi.fn()}
      />,
    )
    expect(html).toContain('Bumi Demo')
    expect(html).toContain('Z-01')
    expect(html).toContain('—')
  })
})
