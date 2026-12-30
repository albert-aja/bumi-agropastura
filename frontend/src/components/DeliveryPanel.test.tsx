import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import { formatGap, reasonText, tripStatus, viewsFor } from '../lib/harvest'
import { canSeePayment, formatRupiah, gradingDifference } from '../lib/delivery'
import type { FruitDelivery, HarvestBlock, HarvestTrip } from '../types/api'
import { BlockTable, TripTable } from './HarvestPanel'
import { DeliveryTable } from './DeliveryPanel'
import { VIEWS } from './shell/AppShell'

const sampleTrip: HarvestTrip = {
  rootId: 'r1',
  load: {
    id: 'l1',
    rootId: 'r1',
    plate: 'BK 1234 AB',
    driverName: 'Budi',
    loadedAt: '2026-04-10T08:00:00Z',
    lines: [{ zoneId: 'z1', bunches: 410 }],
    hasTicket: true,
  },
  ticket: {
    id: 't1',
    millId: 'm1',
    millName: 'PKS Alpha',
    ticketNo: 'T-001',
    grossKg: 8720,
    tareKg: 3000,
    netKg: 5720,
    deductionKg: 150,
    weighedAt: '2026-04-10T12:00:00Z',
    photos: [],
    grading: [{ reason: 'unripe', kg: 100, percent: 2 }, { reason: 'dirt', kg: 50, percent: null }],
  },
  comparison: 'compared',
  expectedKg: 6150,
  gapPct: -6.992,
  beyondLimit: true,
  calculating: false,
  weighedBeforeLoaded: false,
  alerts: [
    {
      id: 'a1',
      zoneId: null,
      code: 'HARVEST_WEIGHT_GAP',
      severity: 'WARNING',
      status: 'OPEN',
      message: 'gap',
      details: {},
      firstSeenDate: '2026-04-10',
      lastSeenDate: '2026-04-10',
      occurrenceCount: 1,
      resolvedAt: null, lastRunId: null,
    },
  ],
}

describe('HarvestPanel & helpers', () => {
  it('computes tripStatus values and formats gaps and reasons', () => {
    expect(tripStatus({ ...sampleTrip, calculating: true })).toBe('calculating')
    expect(tripStatus({ ...sampleTrip, comparison: 'no_ticket' })).toBe('no_ticket')
    expect(tripStatus({ ...sampleTrip, comparison: 'no_bunch_weight' })).toBe('no_bunch_weight')
    expect(tripStatus(sampleTrip)).toBe('check')
    expect(tripStatus({ ...sampleTrip, alerts: [] })).toBe('reviewed')
    expect(tripStatus({ ...sampleTrip, beyondLimit: false, alerts: [] })).toBe('ok')

    expect(formatGap(-6.992, 'en')).toBe('-7.0%')
    expect(formatGap(-6.992, 'id')).toBe('-7,0%')
    expect(formatGap(null, 'en')).toBe('–')
    expect(reasonText('spill', 'fell on road')).toBe('spill: fell on road')
    expect(reasonText('spill', '  ')).toBe('spill')
  })

  it('hides Harvest view from field_operator', () => {
    expect(viewsFor(VIEWS, 'field_operator')).not.toContain('Harvest')
    expect(viewsFor(VIEWS, 'supervisor')).toContain('Harvest')
  })

  it('renders TripTable and BlockTable cleanly', () => {
    const html = renderToString(
      <TripTable
        trips={[
          sampleTrip,
          { ...sampleTrip, rootId: 'r2', ticket: null, comparison: 'no_ticket', expectedKg: null, gapPct: null, alerts: [] },
        ]}
        locale="en"
        onSelect={() => {}}
      />,
    )
    expect(html).toContain('BK 1234 AB')
    expect(html).toContain('410')
    expect(html).toContain('-7.0%')
    expect(html).toContain('No ticket')

    const block: HarvestBlock = {
      zoneId: 'z1',
      zoneCode: 'Z-01',
      harvested: 100,
      loaded: 80,
      writtenOff: 0,
      waiting: 20,
      oldestWaitingDate: '2026-04-08',
      notComparedDays: ['2026-04-09'],
      calculating: false,
      alerts: [],
    }
    const blockHtml = renderToString(<BlockTable blocks={[block]} locale="en" />)
    expect(blockHtml).toContain('Z-01')
    expect(blockHtml).toContain('2026-04-09')
  })
})

describe('DeliveryPanel & helpers', () => {
  it('checks payment scope, formats rupiah, and computes grading difference', () => {
    expect(canSeePayment(['crop'])).toBe(false)
    expect(canSeePayment(['crop', 'commerce'])).toBe(true)
    expect(canSeePayment(['all'])).toBe(true)
    expect(formatRupiah(null, 'en')).toBe('–')
    expect(formatRupiah(13925000, 'en')).toContain('13,925,000')
    expect(gradingDifference('150', [])).toBeNull()
    expect(gradingDifference('150', [{ kg: '100' }, { kg: '50' }])).toBe(0)
    expect(gradingDifference('150', [{ kg: '100' }, { kg: '40' }])).toBe(10)
  })

  it('shows Cut not entered when deduction missing and Ticket changed after pricing flag', () => {
    const d1: FruitDelivery = {
      loadRootId: 'r1',
      loadedAt: '2026-04-10T08:00:00Z',
      plate: 'BK 1234 AB',
      driverName: 'Budi',
      bunches: 410,
      ticket: { ...sampleTrip.ticket!, deductionKg: null },
      price: null,
      status: 'no_deduction',
      payableKg: null,
      amount: null,
      changedSincePriced: false,
    }
    const d2: FruitDelivery = {
      ...d1,
      loadRootId: 'r2',
      ticket: sampleTrip.ticket,
      price: { id: 'p1', pricePerKg: 2500, currency: 'IDR', pricedOn: '2026-04-10', note: null },
      status: 'priced',
      payableKg: 5570,
      amount: 13925000,
      changedSincePriced: true,
    }
    const html = renderToString(<DeliveryTable trips={[d1, d2]} locale="en" onSelect={() => {}} />)
    expect(html).toContain('Cut not entered')
    expect(html).toContain('Ticket changed after pricing')
    expect(html).toContain('13,925,000')
  })
})
