import { describe, expect, it } from 'vitest'
import type { QueueItem } from '../components/ActionQueue'
import type { DeviceHealth, ZoneSummary } from '../types/api'
import { formatMorningBriefing } from './morningBriefing'

const makeZone = (overrides: Partial<ZoneSummary> = {}): ZoneSummary => ({
  id: 'z-1',
  farmId: 'f-1',
  farmName: 'Kebun Harapan',
  code: 'A1',
  name: 'North Corn',
  areaM2: 5000,
  soilCode: 'loam',
  fieldCapacityMm: 120,
  wiltingPointMm: 40,
  cropCode: 'corn',
  stage: 'growing',
  latestSnapshotId: 's-1',
  latestRunId: 'r-1',
  latestSnapshotDate: '2026-12-29',
  latestClosingMm: 85,
  latestWaterStatus: 'OK',
  openAlertCount: 0,
  activePhiUntilDate: null,
  ...overrides,
})

const makeItem = (overrides: Partial<QueueItem['alert']> = {}, zoneCode = 'A1', zoneName = 'North Corn'): QueueItem => ({
  farmId: 'f-1',
  zoneCode,
  zoneName,
  alert: {
    id: 'a-1',
    zoneId: 'z-1',
    code: 'LOW_MOISTURE_WARN',
    severity: 'WARNING',
    status: 'OPEN',
    message: 'Moisture dropped below trigger',
    details: { closingMm: 48, triggerMm: 55 },
    firstSeenDate: '2026-12-28',
    lastSeenDate: '2026-12-29',
    occurrenceCount: 2,
    resolvedAt: null,
    ...overrides,
  },
})

const makeDevice = (overrides: Partial<DeviceHealth> = {}): DeviceHealth => ({
  id: 'd-1',
  serial: 'DEV-01',
  typeCode: 'soil_probe',
  attachment: null,
  lastSeenAt: '2026-12-29T03:00:00Z',
  lastBatteryV: 3.9,
  simulated: false,
  stale: false,
  batteryRunwayDays: 45,
  batterySlopeVPerDay: -0.01,
  evaluatedAt: '2026-12-29T03:00:00Z',
  batteryCurrent: true,
  alertCodes: null,
  batteryServiceDue: false,
  batterySeries: [],
  batteryVMin: null,
  ...overrides,
})

describe('formatMorningBriefing', () => {
  it('formats EN briefing with severity ordering (CRITICAL -> WARNING -> INFO) and no raw enum codes', () => {
    const output = formatMorningBriefing({
      farmName: 'Kebun Harapan',
      date: '2026-12-29',
      locale: 'en',
      zones: [
        makeZone({ id: 'z-1', code: 'A1', latestWaterStatus: 'STRESS', latestClosingMm: 48 }),
        makeZone({ id: 'z-2', code: 'B2', latestWaterStatus: 'CRITICAL', latestClosingMm: 32, cropCode: 'oil_palm' }),
      ],
      queue: [
        makeItem({ id: 'a-info', severity: 'INFO', code: 'ET0_HARGREAVES', message: 'ET0 estimated', details: {} }, 'C3', 'East'),
        makeItem({ id: 'a-warn', severity: 'WARNING', code: 'LOW_MOISTURE_WARN' }, 'A1', 'North Corn'),
        makeItem({ id: 'a-crit', severity: 'CRITICAL', code: 'CRITICAL_DEFICIT', message: 'Critical deficit', details: {} }, 'B2', 'Palm'),
        makeItem({ id: 'a-res', severity: 'CRITICAL', status: 'RESOLVED', code: 'PIPE_BURST_LEAK', message: 'Old leak', details: {} }, 'B2', 'Palm'),
      ],
      devices: [makeDevice({ serial: 'DEV-01', stale: false })],
    })

    expect(output).toContain('*Morning Briefing* — Kebun Harapan')
    expect(output).toContain('29 Dec 2026')
    expect(output).toContain('Zones: 2')
    expect(output).toContain('Zones needing water/attention: 2')
    expect(output).toContain('Open alerts: 3')
    expect(output).toContain('Devices reporting: 1 / 1')

    // Strict severity order
    const critIdx = output.indexOf('*Critical* (1)')
    const warnIdx = output.indexOf('*Warning* (1)')
    const infoIdx = output.indexOf('*Info* (1)')
    expect(critIdx).toBeGreaterThan(-1)
    expect(warnIdx).toBeGreaterThan(critIdx)
    expect(infoIdx).toBeGreaterThan(warnIdx)

    // Resolved alert excluded
    expect(output).not.toContain('Old leak')

    // Critical zone listed before stress zone
    const zCritIdx = output.indexOf('- B2 (Oil Palm): Critical, 32 mm')
    const zStressIdx = output.indexOf('- A1 (Corn): Stress, 48 mm')
    expect(zCritIdx).toBeGreaterThan(-1)
    expect(zStressIdx).toBeGreaterThan(zCritIdx)

    // Zero raw enum codes
    expect(output).not.toMatch(/\b(CRITICAL|WARNING|INFO|STRESS|LOW_MOISTURE_WARN|CRITICAL_DEFICIT|ET0_HARGREAVES|PIPE_BURST_LEAK|OPEN|RESOLVED)\b/)
  })

  it('formats ID briefing cleanly with localized labels and number/date formatting', () => {
    const output = formatMorningBriefing({
      farmName: 'Kebun Harapan',
      date: '2026-12-29',
      locale: 'id',
      zones: [makeZone({ code: 'A1', latestWaterStatus: 'STRESS', latestClosingMm: 48.5 })],
      queue: [makeItem({ id: 'a-1', severity: 'CRITICAL', code: 'CRITICAL_DEFICIT', message: 'Defisit kritis', details: {} })],
      devices: [makeDevice({ serial: 'DEV-01', stale: false })],
    })

    expect(output).toContain('*Ringkasan Pagi* — Kebun Harapan')
    expect(output).toContain('29 Des 2026')
    expect(output).toContain('Zona: 1')
    expect(output).toContain('Zona perlu air/perhatian: 1')
    expect(output).toContain('Peringatan terbuka: 1')
    expect(output).toContain('*Kritis* (1)')
    expect(output).toContain('- A1 (Jagung): Cekaman, 48,5 mm')
    expect(output).toContain('Bumi Agropastura')
    expect(output).not.toMatch(/\b(CRITICAL|STRESS|CRITICAL_DEFICIT)\b/)
  })

  it('produces an all-clear summary when there are no alerts, no stressed zones, and no missing data', () => {
    const output = formatMorningBriefing({
      farmName: 'Kebun Aman',
      date: '2026-12-29',
      locale: 'en',
      zones: [makeZone()],
      queue: [],
      devices: [makeDevice()],
    })

    expect(output).toContain('All clear — no open alerts or stressed zones.')
    expect(output).not.toContain('*Missing Data*')
    expect(output).not.toContain('*Open Alerts*')
  })

  it('renders — and missing-data flags rather than coercing unknown values to 0', () => {
    const output = formatMorningBriefing({
      farmName: 'Kebun Baru',
      date: '2026-12-29',
      locale: 'en',
      zones: [
        makeZone({ code: 'Z1', latestClosingMm: null, latestWaterStatus: null }),
        makeZone({ id: 'z-2', code: 'Z2', latestClosingMm: null, latestWaterStatus: 'STRESS' }),
      ],
      queue: [],
      devices: null,
      alertsUnknown: true,
    })

    expect(output).toContain('Zones needing water/attention: 1')
    expect(output).toContain('Open alerts: —')
    expect(output).toContain('Devices reporting: —')
    expect(output).not.toContain('Open alerts: 0')
    expect(output).not.toContain('Devices reporting: 0')
    expect(output).toContain('Alert list unavailable for this account scope.')
    expect(output).toContain('- Z2 (Corn): Stress, —')
    expect(output).toContain('*Missing Data*')
    expect(output).toContain('Alerts could not be loaded')
    expect(output).toContain('Device reporting status not yet loaded.')
    expect(output).toContain('Zones missing soil-water reading (2): Z1, Z2')
  })

  it('reports — for water stress when zero zones have a recorded water status', () => {
    const output = formatMorningBriefing({
      farmName: 'Kebun Kosong',
      date: '2026-12-29',
      locale: 'en',
      zones: [makeZone({ code: 'Z1', latestClosingMm: null, latestWaterStatus: null })],
      queue: [],
      devices: [makeDevice({ serial: 'SNS-9', stale: true })],
    })

    expect(output).toContain('Zones needing water/attention: —')
    expect(output).not.toContain('Zones needing water/attention: 0')
    expect(output).toContain('Stale or offline devices (1): SNS-9')
  })
})
