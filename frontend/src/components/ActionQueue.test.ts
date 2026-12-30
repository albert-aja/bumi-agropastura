import { describe, expect, it } from 'vitest'
import { buildQueue, sortQueue, type QueueItem } from './ActionQueue'
import type { Alert, Farm, QueueAlert, ZoneSummary } from '../types/api'

const alert = (id: string, severity: Alert['severity'], status: Alert['status'], last: string, zoneId = 'z1'): Alert => ({
  id, zoneId, code: 'C' + id, severity, status, message: 'm', details: {},
  firstSeenDate: '2026-03-01', lastSeenDate: last, occurrenceCount: 1, resolvedAt: null, lastRunId: null,
})
const item = (a: Alert): QueueItem => ({ alert: a, farmId: 'f1', zoneCode: 'Z', zoneName: 'Zone' })

describe('Action queue ordering', () => {
  it('puts CRITICAL before WARNING before INFO', () => {
    const q = sortQueue([item(alert('1', 'INFO', 'OPEN', '2026-03-05')), item(alert('2', 'CRITICAL', 'ACKNOWLEDGED', '2026-03-01')),
      item(alert('3', 'WARNING', 'OPEN', '2026-03-03'))])
    expect(q.map((i) => i.alert.id)).toEqual(['2', '3', '1'])
  })
  it('within a severity, OPEN (untouched) comes before ACKNOWLEDGED, then newest first', () => {
    const q = sortQueue([item(alert('1', 'WARNING', 'ACKNOWLEDGED', '2026-03-09')), item(alert('2', 'WARNING', 'OPEN', '2026-03-01')),
      item(alert('3', 'WARNING', 'OPEN', '2026-03-04'))])
    expect(q.map((i) => i.alert.id)).toEqual(['3', '2', '1'])
  })
  it('drops RESOLVED alerts', () => {
    expect(sortQueue([item(alert('1', 'CRITICAL', 'RESOLVED', '2026-03-01'))])).toEqual([])
  })
  it('ignores alerts for zones the user cannot see', () => {
    const zones = [{ id: 'z1', farmId: 'f1', code: 'Z-1', name: 'One' } as ZoneSummary]
    expect(buildQueue([alert('1', 'INFO', 'OPEN', '2026-03-01', 'z1'), alert('2', 'INFO', 'OPEN', '2026-03-01', 'other')], zones)).toHaveLength(1)
  })
  it('lists a farm-level alert under its farm name', () => {
    const farms = [{ id: 'f1', name: 'Alpha' } as Farm]
    const farmAlert: QueueAlert = { ...alert('1', 'CRITICAL', 'OPEN', '2026-03-01'), zoneId: null, farmId: 'f1' }
    expect(buildQueue([farmAlert], [], farms)).toMatchObject([{ farmId: 'f1', zoneCode: 'Alpha' }])
    expect(buildQueue([{ ...farmAlert, farmId: 'unknown' }], [], farms)).toEqual([])
  })
})
