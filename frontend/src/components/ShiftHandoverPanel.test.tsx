import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it, vi } from 'vitest'
import type { ShiftHandover } from '../types/api'
import { ShiftHandoverView } from './ShiftHandoverPanel'

const sample: ShiftHandover[] = [
  {
    id: 'h1',
    farmId: 'f1',
    shiftLabel: 'morning',
    domain: 'livestock',
    note: 'Pen B2 trough checked',
    recordedBy: 'u1',
    recordedByName: 'Budi',
    createdAt: '2026-12-28T06:00:00Z',
    openCriticalAlerts: 2,
    unsettledFeedings: 1,
    pendingIrrigationPlans: 3,
  },
]

describe('ShiftHandoverView', () => {
  it('renders handover notes and server snapshot counts in EN and ID', () => {
    const enHtml = renderToStaticMarkup(<ShiftHandoverView rows={sample} locale="en" onSubmit={vi.fn()} />)
    expect(enHtml).toContain('Pen B2 trough checked')
    expect(enHtml).toContain('Budi')
    expect(enHtml).toContain('Critical alerts: 2')
    expect(enHtml).not.toContain('handover.')

    const idHtml = renderToStaticMarkup(<ShiftHandoverView rows={sample} locale="id" onSubmit={vi.fn()} />)
    expect(idHtml).toContain('Catatan serah terima shift')
    expect(idHtml).toContain('Peringatan kritis: 2')
    expect(idHtml).not.toContain('handover.')
  })

  it('shows a dash, never "null" or 0, for a note saved without counts', () => {
    const rows = [{ ...sample[0], openCriticalAlerts: null, unsettledFeedings: null, pendingIrrigationPlans: null }]
    const html = renderToStaticMarkup(<ShiftHandoverView rows={rows} locale="en" onSubmit={vi.fn()} />)
    expect(html).toContain('Critical alerts: —')
    expect(html).toContain('Unsettled feedings: —')
    expect(html).toContain('Pending plans: —')
    expect(html).not.toContain('null')
  })
})
