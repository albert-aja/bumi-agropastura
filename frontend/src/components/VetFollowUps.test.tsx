import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { VetFollowUp } from '../types/api'
import { canCloseFollowUps, VetFollowUpsView } from './VetFollowUps'

const row = (visitId: string, daysOverdue: number): VetFollowUp => ({
  visitId, groupId: 'g1', groupCode: 'H1', animalId: null, animalTag: null, visitDate: '2026-12-01',
  followUpDate: '2026-12-20', daysOverdue, vetName: 'drh. Sari', reason: 'Lameness', advisoryNote: null,
})
const render = (locale: 'en' | 'id', rows: VetFollowUp[], canManage = true) =>
  renderToStaticMarkup(<VetFollowUpsView locale={locale} rows={rows} canManage={canManage} onClose={() => {}} />)

describe('VetFollowUpsView', () => {
  it('shows overdue, today, and upcoming badges in both languages', () => {
    const rows = [row('a', 3), row('b', 0), row('c', -5)]
    const en = render('en', rows)
    expect(en).toContain('Overdue by 3 days')
    expect(en).toContain('Due today')
    expect(en).toContain('Due in 5 days')
    const id = render('id', rows)
    expect(id).toContain('Terlambat 3 hari')
    expect(id).toContain('Jatuh tempo hari ini')
    expect(id).toContain('Jatuh tempo dalam 5 hari')
  })

  it('hides "Mark as done" from people who cannot manage', () => {
    expect(render('en', [row('a', 1)])).toContain('Mark as done')
    expect(render('en', [row('a', 1)], false)).not.toContain('Mark as done')
  })

  it('does not claim nothing is due while loading or after a failed load', () => {
    const loading = renderToStaticMarkup(<VetFollowUpsView locale="en" rows={null} canManage />)
    expect(loading).not.toContain('No follow-ups are due')
    expect(loading).toContain('Loading')
    const failed = renderToStaticMarkup(<VetFollowUpsView locale="en" rows={null} failed canManage />)
    expect(failed).not.toContain('No follow-ups are due')
    expect(failed).toContain('Could not load follow-ups')
  })

  it('lets a vet close, but not a field operator', () => {
    expect(canCloseFollowUps('vet')).toBe(true)
    expect(canCloseFollowUps('supervisor')).toBe(true)
    expect(canCloseFollowUps('field_operator')).toBe(false)
  })

  it('shows an empty text when nothing is due', () => {
    expect(render('en', [])).toContain('No follow-ups are due')
  })
})
