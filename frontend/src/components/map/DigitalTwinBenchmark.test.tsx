import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import type { DigitalTwinBenchmark } from '../../types/api'
import DigitalTwinPanel from './DigitalTwinPanel'
import DigitalTwinBenchmarkTable, { formatBenchmarkCell } from './DigitalTwinBenchmarkTable'

const noop = () => {}

const order = [
  'zones', 'mappedAreaHa', 'attentionShare', 'watchShare', 'optimalShare', 'noDataShare',
  'waterStressShare', 'meanNdvi', 'alertsPer100Ha', 'hydraulicCoverage', 'floraCoverage',
]

const bench: DigitalTwinBenchmark = {
  referenceFarmId: 'f-alpha',
  asOfDate: '2026-03-01',
  totalPeerFarms: 2,
  truncated: false,
  kpiOrder: order,
  kpiDirection: {
    zones: 'info', mappedAreaHa: 'info', attentionShare: 'lower', watchShare: 'lower', optimalShare: 'higher',
    noDataShare: 'lower', waterStressShare: 'lower', meanNdvi: 'higher', alertsPer100Ha: 'lower',
    hydraulicCoverage: 'higher', floraCoverage: 'higher',
  },
  medians: {
    zones: 2.5, mappedAreaHa: 1.5, attentionShare: 0.125, watchShare: 0.25, optimalShare: 0.5,
    noDataShare: 0, waterStressShare: null, meanNdvi: 0.715, alertsPer100Ha: 0, hydraulicCoverage: 1,
    floraCoverage: 0.1667,
  },
  farms: [
    {
      farmId: 'f-alpha', farmCode: 'ALPHA', farmName: 'Farm Alpha', reference: true,
      kpis: {
        zones: 3, mappedAreaHa: 0.43, attentionShare: 0.25, watchShare: 0.25, optimalShare: 0.5, noDataShare: 0,
        waterStressShare: null, meanNdvi: 0.715, alertsPer100Ha: 0, hydraulicCoverage: 1, floraCoverage: 0.3333,
      },
      ranks: {
        zones: null, mappedAreaHa: null, attentionShare: 2, watchShare: 1, optimalShare: 1, noDataShare: 1,
        waterStressShare: null, meanNdvi: 1, alertsPer100Ha: 1, hydraulicCoverage: 1, floraCoverage: 1,
      },
    },
    {
      farmId: 'f-bravo', farmCode: 'BRAVO', farmName: 'Farm Bravo', reference: false,
      kpis: {
        zones: 2, mappedAreaHa: 2.57, attentionShare: 0, watchShare: 0.25, optimalShare: 0.5, noDataShare: 0,
        waterStressShare: null, meanNdvi: null, alertsPer100Ha: 0, hydraulicCoverage: 1, floraCoverage: 0,
      },
      ranks: {
        zones: null, mappedAreaHa: null, attentionShare: 1, watchShare: 1, optimalShare: 1, noDataShare: 1,
        waterStressShare: null, meanNdvi: null, alertsPer100Ha: 1, hydraulicCoverage: 1, floraCoverage: 2,
      },
    },
  ],
}

describe('Digital twin benchmark', () => {
  it('formats values with rank, and unknown values as an em dash', () => {
    expect(formatBenchmarkCell('attentionShare', 0.25, 2)).toBe('25.00% (#2)')
    expect(formatBenchmarkCell('attentionShare', 0.2501, 1)).toBe('25.01% (#1)')
    expect(formatBenchmarkCell('floraCoverage', 0.3333, null)).toBe('33.33%')
    expect(formatBenchmarkCell('zones', 3, null)).toBe('3')
    expect(formatBenchmarkCell('meanNdvi', 0.715, 1)).toBe('0.715 (#1)')
    expect(formatBenchmarkCell('mappedAreaHa', 2.57, null)).toBe('2.57')
    expect(formatBenchmarkCell('noDataShare', 0, 1)).toBe('0.00% (#1)')
    expect(formatBenchmarkCell('meanNdvi', null, null)).toBe('—')
    expect(formatBenchmarkCell('meanNdvi', undefined, undefined)).toBe('—')
    expect(formatBenchmarkCell('meanNdvi', Number.NaN, null)).toBe('—')
  })

  it('renders one row per farm, a medians row, highlights the reference farm and never prints null/NaN', () => {
    const html = renderToString(<DigitalTwinBenchmarkTable locale="en" benchmark={bench} />)
    expect(html).toContain('Farm Alpha')
    expect(html).toContain('Farm Bravo')
    expect(html).toContain('Org median')
    expect(html).toContain('Mean NDVI')
    expect(html).toContain('0.715 (#1)')
    expect(html).toContain('25.00% (#2)')
    expect(html).not.toContain('Showing')
    expect(html).toContain('—')
    // reference farm row is highlighted, the peer row is not
    expect(html).toMatch(/<tr[^>]*data-reference="true"[^>]*>(?:(?!<\/tr>).)*Farm Alpha/)
    expect(html).toMatch(/<tr[^>]*data-reference="false"[^>]*>(?:(?!<\/tr>).)*Farm Bravo/)
    expect(html).toContain('bench-ref')
    expect(html).not.toMatch(/\bnull\b/)
    expect(html).not.toContain('NaN')
    expect(html).not.toContain('undefined')
  })

  it('shows the benchmark tab in the digital twin panel in EN and ID', () => {
    const props = {
      state: null, timeline: null, comparison: null, asOfDate: '2026-03-01', overlayActive: false,
      loading: false, benchmark: bench,
      onClose: noop, onChangeAsOf: noop, onToggleOverlay: noop, onCompare: noop, onFocusZone: noop,
      onOpenFlora: noop, onLoadBenchmark: noop,
    }
    const en = renderToString(<DigitalTwinPanel locale="en" initialTab="benchmark" {...props} />)
    expect(en).toContain('Benchmark')
    expect(en).toContain('Org median')
    expect(en).toContain('Farm Bravo')

    const id = renderToString(<DigitalTwinPanel locale="id" initialTab="benchmark" {...props} />)
    expect(id).toContain('Tolok ukur')
    expect(id).toContain('Median organisasi')
    expect(id).toContain('Rerata NDVI')
  })

  it('notes truncation when the organization has more farms than the cap', () => {
    const capped = { ...bench, totalPeerFarms: 40, truncated: true }
    expect(renderToString(<DigitalTwinBenchmarkTable locale="en" benchmark={capped} />)).toContain('Showing 2 of 40 farms')
    expect(renderToString(<DigitalTwinBenchmarkTable locale="id" benchmark={capped} />)).toContain('Menampilkan 2 dari 40 kebun')
  })
})
