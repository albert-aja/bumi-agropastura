import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { ParasiteCueRow } from '../../types/api'
import { ParasiteCueTable } from './ParasiteControlPanel'

const cues: ParasiteCueRow[] = [
  {
    cueKey: 'farm-1:PARASITE_CONTROL_DUE:g1',
    cueType: 'INTERVAL',
    state: 'OVERDUE',
    groupId: 'g1',
    groupCode: 'HERD-A',
    groupName: 'Goats A',
    visitId: null,
    intervalDays: 60,
    dueSoonDays: 7,
    lastTreatmentDate: '2026-10-01',
    nextDueDate: '2026-11-30',
    daysUntilDue: -32,
    deferred: false,
    deferredUntil: null,
    acknowledged: false,
    latestAction: null,
    latestReason: null,
    rotationHint: {
      lastModeOfActionGroup: 'ML',
      consecutiveCount: 3,
      warning: true,
      alertCode: 'RESISTANCE_ROTATION_WARNING',
    },
    targetNote: 'Routine review',
  },
  {
    cueKey: 'farm-1:PARASITE_CONTROL_DUE:g2',
    cueType: 'INTERVAL',
    state: 'UNSCHEDULED',
    groupId: 'g2',
    groupCode: 'HERD-B',
    groupName: 'Cattle B',
    visitId: null,
    intervalDays: null,
    dueSoonDays: null,
    lastTreatmentDate: null,
    nextDueDate: null,
    daysUntilDue: null,
    deferred: false,
    deferredUntil: null,
    acknowledged: false,
    latestAction: null,
    latestReason: null,
    rotationHint: null,
    targetNote: null,
  },
  {
    cueKey: 'farm-1:VET_FOLLOW_UP_DUE:v1',
    cueType: 'FOLLOW_UP',
    state: 'FOLLOW_UP_DUE',
    groupId: 'g1',
    groupCode: 'HERD-A',
    groupName: 'HERD-A',
    visitId: 'v1',
    intervalDays: null,
    dueSoonDays: null,
    lastTreatmentDate: null,
    nextDueDate: '2027-01-03',
    daysUntilDue: 2,
    deferred: false,
    deferredUntil: null,
    acknowledged: false,
    latestAction: null,
    latestReason: null,
    rotationHint: null,
    targetNote: 'Check fecal egg count',
  },
]

describe('ParasiteCueTable', () => {
  it('renders overdue MoA warning, follow-up due, and dashes for unscheduled herd in EN', () => {
    const html = renderToStaticMarkup(
      <ParasiteCueTable
        cues={cues}
        locale="en"
        canAck
        canDefer
        saving={false}
        asOf="2027-01-01"
        onSelectAction={() => {}}
      />,
    )
    expect(html).toContain('HERD-A')
    expect(html).toContain('Overdue')
    expect(html).toContain('ML ×3 (consider rotating MoA)')
    expect(html).toContain('HERD-B')
    expect(html).toContain('Unscheduled')
    expect(html).toContain('Follow-up due')
    expect(html).toContain('—')
  })

  it('renders Indonesian localized labels', () => {
    const html = renderToStaticMarkup(
      <ParasiteCueTable
        cues={cues}
        locale="id"
        canAck
        canDefer={false}
        saving={false}
        asOf="2027-01-01"
        onSelectAction={() => {}}
      />,
    )
    expect(html).toContain('Terlambat')
    expect(html).toContain('Belum dijadwalkan')
    expect(html).toContain('Tindak lanjut jatuh tempo')
    expect(html).toContain('Konfirmasi')
    expect(html).not.toContain('>Tunda<')
  })
})
