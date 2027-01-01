import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it, vi } from 'vitest'
import { toCsv } from '../lib/csv'
import type { GateLog } from '../types/api'
import { EMPTY_GATE_FORM, gateCheckInBody, gateCsvRows, GateLogTable } from './GateLogPanel'

const row: GateLog = {
  id: 'g1', gateCode: 'GATE-N', gateName: null, visitorCategory: 'feed_truck', visitorName: null,
  organizationName: null, vehiclePlate: 'BK 1234 XY', wheelDipVerified: false, disinfectionMethod: null,
  notes: '=HYPERLINK("x")', priorFarmVisited: null, riskFocus: ['ASF'], qrPayloadRef: null,
  checkedInAt: '2026-12-31T02:00:00Z', checkedOutAt: null, checkOutNotes: null, recordedBy: 'u1', sourceClient: 'web',
}
const render = (r: GateLog, locale: 'en' | 'id' = 'en') =>
  renderToStaticMarkup(<GateLogTable rows={[r]} locale={locale} timeZone="Asia/Jakarta" onCheckOut={vi.fn()} />)

describe('GateLogTable', () => {
  it('shows missing values as a dash and offers check-out while on site', () => {
    const html = render(row)
    expect(html).toContain('BK 1234 XY')
    expect(html).toContain('—')
    expect(html).toContain('Feed truck')
    expect(html).toContain('Not verified')
    expect(html).toContain('Check out</button>')
  })

  it('shows the departure time instead of the button once checked out', () => {
    expect(render({ ...row, checkedOutAt: '2026-12-31T03:00:00Z' })).not.toContain('</button>')
  })

  it('is translated', () => {
    expect(render(row, 'id')).toContain('Truk pakan')
    expect(render(row, 'id')).toContain('Belum diperiksa')
  })
})

describe('gate log data', () => {
  it('sends blank fields as null and never assumes the wheel dip', () => {
    const body = gateCheckInBody('i1', { ...EMPTY_GATE_FORM, vehiclePlate: ' bk 1 ', visitorName: '  ' })
    expect(body.vehiclePlate).toBe('bk 1')
    expect(body.visitorName).toBeNull()
    expect(body.priorFarmVisited).toBeNull()
    expect(body.riskFocus).toBeNull()
    expect(body.wheelDipVerified).toBe(false)
  })

  it('exports formula text safely and keeps missing values empty', () => {
    const csv = toCsv(gateCsvRows([row]))
    expect(csv).toContain('"\'=HYPERLINK(""x"")"')
    expect(csv.split('\r\n')[1]).toContain('""')
    expect(csv).not.toContain(',0,')
  })
})
