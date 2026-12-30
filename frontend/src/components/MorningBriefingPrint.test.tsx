import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { MorningBriefingInput } from '../lib/morningBriefing'
import MorningBriefingPrint from './MorningBriefingPrint'

const input: MorningBriefingInput = {
  farmName: 'Kebun Harapan', date: '2026-12-29', locale: 'en', zones: [], queue: [], devices: null,
  overdueWorkOrders: [{ title: 'Fix pump', zoneCode: null, dueDate: '2026-12-27', priority: 'high' }],
  unsettledFeedShortfalls: null, pendingIrrigationPlans: [], shiftHandovers: null,
}

describe('MorningBriefingPrint', () => {
  it('renders header, sections and the advisory footer', () => {
    const html = renderToStaticMarkup(<MorningBriefingPrint input={input} />)
    expect(html).toContain('Kebun Harapan')
    expect(html).toContain('29 Dec 2026')
    expect(html).toContain('Fix pump: due 27 Dec 2026, priority High')
    expect(html).toContain('Unavailable')
    expect(html).toContain('None')
    expect(html).toContain('Missing Data')
    expect(html).toContain('Advisory summary')
  })

  it('renders in Indonesian without claiming zero for unknown data', () => {
    const html = renderToStaticMarkup(<MorningBriefingPrint input={{ ...input, locale: 'id' }} />)
    expect(html).toContain('Perintah Kerja Terlambat')
    expect(html).toContain('Tidak tersedia')
    expect(html).not.toContain('Perangkat melapor: 0')
  })
})
