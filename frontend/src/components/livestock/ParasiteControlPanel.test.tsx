import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { ParasiteCueRow } from '../../types/api'
import { ParasiteCueTable } from './ParasiteControlPanel'

const cues: ParasiteCueRow[] = [
  {
    cueKey: 'farm-1:PARASITE_CONTROL_DUE:g1',
    cueType: 'INTERVAL',
    triggerSource: 'INTERVAL',
    state: 'OVERDUE',
    groupId: 'g1',
    groupCode: 'HERD-A',
    groupName: 'Goats A',
    visitId: null,
    intervalDays: 60,
    dueSoonDays: 7,
    lastTreatmentDate: '2026-10-01',
    triggerDate: null,
    nextDueDate: '2026-11-30',
    daysUntilDue: -32,
    paddockLabel: null,
    seasonLabel: null,
    seasonStartDate: null,
    seasonEndDate: null,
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
    cueKey: 'farm-1:PARASITE_CONTROL_DUE:g2:move:none',
    cueType: 'PADDOCK_MOVE',
    triggerSource: 'PADDOCK_MOVE',
    state: 'UNSCHEDULED',
    groupId: 'g2',
    groupCode: 'HERD-B',
    groupName: 'Cattle B',
    visitId: null,
    intervalDays: null,
    dueSoonDays: 7,
    lastTreatmentDate: null,
    triggerDate: null,
    nextDueDate: null,
    daysUntilDue: null,
    paddockLabel: null,
    seasonLabel: null,
    seasonStartDate: null,
    seasonEndDate: null,
    deferred: false,
    deferredUntil: null,
    acknowledged: false,
    latestAction: null,
    latestReason: null,
    rotationHint: null,
    targetNote: null,
  },
  {
    cueKey: 'farm-1:PARASITE_CONTROL_DUE:g1:season:2026',
    cueType: 'SEASONAL',
    triggerSource: 'SEASONAL',
    state: 'DUE_SOON',
    groupId: 'g1',
    groupCode: 'HERD-A',
    groupName: 'Goats A',
    visitId: null,
    intervalDays: null,
    dueSoonDays: 7,
    lastTreatmentDate: null,
    triggerDate: '2026-11-01',
    nextDueDate: '2027-03-31',
    daysUntilDue: 89,
    paddockLabel: null,
    seasonLabel: 'Wet season',
    seasonStartDate: '2026-11-01',
    seasonEndDate: '2027-03-31',
    deferred: false,
    deferredUntil: null,
    acknowledged: false,
    latestAction: null,
    latestReason: null,
    rotationHint: null,
    targetNote: null,
  },
  {
    cueKey: 'farm-1:PARASITE_CONTROL_DUE:g1:move:m1',
    cueType: 'PADDOCK_MOVE',
    triggerSource: 'PADDOCK_MOVE',
    state: 'DUE_SOON',
    groupId: 'g1',
    groupCode: 'HERD-A',
    groupName: 'Goats A',
    visitId: null,
    intervalDays: null,
    dueSoonDays: 7,
    lastTreatmentDate: null,
    triggerDate: '2026-12-28',
    nextDueDate: '2027-01-04',
    daysUntilDue: 3,
    paddockLabel: 'BLK-P1 · North Pasture',
    seasonLabel: null,
    seasonStartDate: null,
    seasonEndDate: null,
    deferred: false,
    deferredUntil: null,
    acknowledged: false,
    latestAction: null,
    latestReason: null,
    rotationHint: null,
    targetNote: null,
  },
]

describe('ParasiteCueTable V2', () => {
  it('renders trigger badges, paddock/season details, MoA warning, and dashes for missing history in EN', () => {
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
    expect(html).toContain('Post-paddock move')
    expect(html).toContain('Paddock: BLK-P1 · North Pasture')
    expect(html).toContain('Seasonal window')
    expect(html).toContain('Season: Wet season')
    expect(html).toContain('ML ×3 (consider rotating MoA)')
    expect(html).toContain('Unscheduled')
    expect(html).toContain('—')
  })

  it('renders Indonesian localized V2 trigger labels', () => {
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
    expect(html).toContain('Pascapindah padang')
    expect(html).toContain('Padang: BLK-P1 · North Pasture')
    expect(html).toContain('Jendela musiman')
    expect(html).toContain('Musim: Wet season')
    expect(html).toContain('Belum dijadwalkan')
  })
})
