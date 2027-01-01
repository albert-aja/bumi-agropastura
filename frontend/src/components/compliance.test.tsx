import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import { needsReason } from '../lib/compliance'
import { formatEnumLabel } from '../lib/format'
import { buildForm } from '../lib/forms'
import { SETUP } from '../lib/setup'
import type { ZoneSummary } from '../types/api'
import ZoneList from './ZoneList'

const zone = {
  id: 'z1', farmId: 'f1', farmName: 'F', code: 'A', name: 'North', areaM2: 10, soilCode: 'loam',
  fieldCapacityMm: 100, wiltingPointMm: 50, cropCode: null, stage: null, latestSnapshotId: null, latestRunId: null,
  latestSnapshotDate: null, latestClosingMm: null, latestWaterStatus: null, openAlertCount: 0,
} as const

const list = (activePhiUntilDate: string | null, locale: 'en' | 'id' = 'en') => renderToString(
  <ZoneList zones={[{ ...zone, activePhiUntilDate } as ZoneSummary]} selectedId={null} onSelect={() => {}} locale={locale} />)

describe('pre-harvest interval on the web', () => {
  it('shows the hold badge with its last day only while there is one', () => {
    expect(list('2026-04-15')).toContain('2026-04-15')
    expect(list('2026-04-15')).toContain('No harvest until')
    expect(list('2026-04-15', 'id')).toContain('Dilarang panen')
    expect(list(null)).not.toContain('No harvest until')
  })

  it('needs whole days of zero or more; blank is never zero', () => {
    const base = { zoneId: 'z1', productName: 'Spray X', appliedAt: '2026-04-01T08:00' }
    for (const phiDays of ['', '-1', '1.5', 'x']) {
      expect(buildForm(SETUP.treatment.fields, { ...base, phiDays })).toBeNull()
    }
    expect(buildForm(SETUP.treatment.fields, { ...base, phiDays: '0' })?.phiDays).toBe(0)
  })

  it('reads the new codes as words in both languages', () => {
    for (const code of ['PHI_HOLD_ACTIVE', 'PHI_CONFLICT_ON_HARVEST', 'RETROACTIVE_PHI_CONFLICT', 'RETROACTIVE_WITHDRAWAL_CONFLICT']) {
      expect(formatEnumLabel(code, 'en')).not.toBe(formatEnumLabel(code, 'id'))
      expect(formatEnumLabel(code, 'en')).not.toContain('alertCode.')
    }
    expect(formatEnumLabel('RETROACTIVE_PHI_CONFLICT', 'en')).toBe('Spray recorded after harvest')
  })

  it('asks for a reason only when closing a compliance alert', () => {
    expect(needsReason('RETROACTIVE_WITHDRAWAL_CONFLICT', 'resolve')).toBe(true)
    expect(needsReason('RETROACTIVE_WITHDRAWAL_CONFLICT', 'ack')).toBe(false)
    expect(needsReason('WATER_STRESS', 'resolve')).toBe(false)
  })
})

describe('zone list cards', () => {
  it('never puts one button inside another', () => {
    let depth = 0
    let deepest = 0
    for (const [tag] of list(null).matchAll(/<\/?button\b/g)) deepest = Math.max(deepest, depth += tag === '<button' ? 1 : -1)
    expect(deepest).toBe(1)
  })
})
