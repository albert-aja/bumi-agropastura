import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import WaterUnitChart, { buildLineSegments } from './WaterUnitChart'

describe('WaterUnitChart', () => {
  it('leaves null readings as gaps instead of bridging across them', () => {
    const segs = buildLineSegments([
      { x: 0, y: 5.0 },
      { x: 1, y: 5.2 },
      { x: 2, y: null },
      { x: 3, y: 4.8 },
    ])
    expect(segs).toHaveLength(2)
    expect(segs[0]).toHaveLength(2)
    expect(segs[1]).toHaveLength(1)
  })

  it('renders shaded band and separate SVG segments for gaps', () => {
    const html = renderToStaticMarkup(
      <WaterUnitChart
        locale="en"
        band={{ doMgL: { min: 4, max: null } }}
        readings={[
          { id: '1', waterUnitId: 'u1', readingAt: '2026-12-28T01:00:00Z', tempC: 28, doMgL: 5.0, ph: null, salinityPsu: null, nh3MgL: null, tanMgL: null, computedNh3NMgL: null, nh3Unit: 'mg/L NH3-N', tanUnit: 'mg/L TAN', source: 'iot_sensor', quality: 'measured', revision: 1 },
          { id: '2', waterUnitId: 'u1', readingAt: '2026-12-28T02:00:00Z', tempC: 28.5, doMgL: null, ph: null, salinityPsu: null, nh3MgL: null, tanMgL: null, computedNh3NMgL: null, nh3Unit: 'mg/L NH3-N', tanUnit: 'mg/L TAN', source: 'iot_sensor', quality: 'measured', revision: 1 },
          { id: '3', waterUnitId: 'u1', readingAt: '2026-12-28T03:00:00Z', tempC: 29, doMgL: 4.5, ph: null, salinityPsu: null, nh3MgL: null, tanMgL: null, computedNh3NMgL: null, nh3Unit: 'mg/L NH3-N', tanUnit: 'mg/L TAN', source: 'iot_sensor', quality: 'measured', revision: 1 },
        ]}
      />,
    )
    expect(html).toContain('Dissolved oxygen')
    expect(html).toContain('<rect')
    expect(html).toContain('<circle')
  })
})
