import { describe, expect, it, vi } from 'vitest'
import { renderToString } from 'react-dom/server'
import WatchStationPanel from './WatchStationPanel'
import WatchStationMap from './WatchStationMap'
import { ToastProvider } from './ui'
import type { DeviceHealth, Farm, Tracker, ZoneSummary } from '../types/api'
import type { QueueItem } from './ActionQueue'

const FARM: Farm = {
  id: 'farm-1',
  organizationId: 'org-1',
  code: 'NE',
  name: 'North Estate',
  role: 'supervisor',
  timezone: 'Asia/Jakarta',
  latitude: -6.2,
  longitude: 106.8,
  elevationM: 50,
  utmSrid: 32748,
  provinceCode: null,
}

const NOW = new Date('2027-01-02T03:00:00Z')

const DEVICES: DeviceHealth[] = [
  {
    id: 'dev-ok',
    serial: 'SOIL-01',
    typeCode: 'SOIL_PROBE',
    attachment: { targetType: 'zone', targetId: 'z-1', targetName: 'Zone A' } as DeviceHealth['attachment'],
    lastSeenAt: '2027-01-02T02:55:00Z',
    lastBatteryV: 3.9,
    simulated: false,
    stale: false,
    batteryRunwayDays: 45,
    batterySlopeVPerDay: -0.01,
    evaluatedAt: '2027-01-02T02:55:00Z',
    batteryCurrent: true,
    alertCodes: [],
    batteryServiceDue: false,
    batterySeries: [],
    batteryVMin: 3.2,
  },
  {
    id: 'dev-stale',
    serial: 'COL-01',
    typeCode: 'ANIMAL_COLLAR',
    attachment: { targetType: 'animal', targetId: 'a-1', targetName: 'Cow 12' } as DeviceHealth['attachment'],
    lastSeenAt: '2027-01-01T10:00:00Z',
    lastBatteryV: 3.6,
    simulated: true,
    stale: true,
    batteryRunwayDays: null,
    batterySlopeVPerDay: null,
    evaluatedAt: '2027-01-02T02:50:00Z',
    batteryCurrent: false,
    alertCodes: ['DEVICE_STALE'],
    batteryServiceDue: false,
    batterySeries: [],
    batteryVMin: 3.2,
  },
  {
    id: 'dev-batt',
    serial: 'TRC-01',
    typeCode: 'TRACTOR_TRACKER',
    attachment: { targetType: 'equipment', targetId: 'e-1', targetName: 'Tractor 2' } as DeviceHealth['attachment'],
    lastSeenAt: null,
    lastBatteryV: null,
    simulated: false,
    stale: false,
    batteryRunwayDays: 2,
    batterySlopeVPerDay: -0.1,
    evaluatedAt: '2027-01-02T02:50:00Z',
    batteryCurrent: true,
    alertCodes: ['BATTERY_SERVICE_DUE'],
    batteryServiceDue: true,
    batterySeries: [],
    batteryVMin: 3.2,
  },
]

const TRACKERS: Tracker[] = [
  {
    deviceId: 'dev-stale',
    kind: 'animal',
    subjectId: 'a-1',
    label: 'Cow 12',
    latest: { ts: '2027-01-02T02:40:00Z', lat: -6.201, lon: 106.811, accuracyM: 4 },
    batteryV: 3.6,
    stale: true,
    outside: true,
  },
  {
    deviceId: 'dev-batt',
    kind: 'tractor',
    subjectId: 'e-1',
    label: 'Tractor 2',
    latest: { ts: '2027-01-02T02:50:00Z', lat: -6.205, lon: 106.819, accuracyM: 5 },
    batteryV: null,
    stale: false,
    outside: false,
  },
  {
    deviceId: 'dev-unmapped',
    kind: 'animal',
    subjectId: 'a-2',
    label: 'Cow 15',
    latest: null,
    batteryV: null,
    stale: true,
    outside: false,
  },
]

const ZONES: ZoneSummary[] = [
  {
    id: 'z-1',
    farmId: 'farm-1',
    farmName: 'North Estate',
    code: 'Z1',
    name: 'Block A',
    areaM2: 10000,
    soilCode: null,
    fieldCapacityMm: null,
    wiltingPointMm: null,
    cropCode: 'MAIZE',
    stage: 'VEG',
    latestSnapshotId: null,
    latestRunId: null,
    latestSnapshotDate: null,
    latestClosingMm: 18,
    latestWaterStatus: 'STRESS',
    openAlertCount: 1,
    activePhiUntilDate: null,
  },
]

const QUEUE: QueueItem[] = [
  {
    farmId: 'farm-1',
    zoneCode: 'Z1',
    zoneName: 'Block A',
    alert: {
      id: 'alert-1',
      zoneId: 'z-1',
      code: 'HIGH_TEMP_STRESS',
      severity: 'CRITICAL',
      status: 'OPEN',
      message: 'Canopy temperature high',
      details: { deviceId: 'dev-stale' },
      firstSeenDate: '2027-01-02',
      lastSeenDate: '2027-01-02',
      occurrenceCount: 1,
      resolvedAt: null,
      lastRunId: null,
    },
  },
]

function renderPanel(overrides: Partial<Parameters<typeof WatchStationPanel>[0]> = {}) {
  return renderToString(
    <ToastProvider>
      <WatchStationPanel
        farm={FARM}
        devices={DEVICES}
        zones={ZONES}
        queue={QUEUE}
        scopes={['all']}
        modules={{ water_iot: true, field_ops: true }}
        now={NOW}
        locale="en"
        onRefreshDevices={vi.fn()}
        {...overrides}
      />
    </ToastProvider>,
  )
}

describe('WatchStationPanel', () => {
  it('renders advisory-only disclosure, KPIs, and simulated provenance badge', () => {
    const html = renderPanel()
    expect(html).toContain('no pump, valve, sprinkler, or fan commands')
    expect(html).toContain('Low battery')
    expect(html).toContain('Simulated')
    expect(html).toContain('North Estate')
  })

  it('shows em dashes (—) instead of zeros when devices are unloaded', () => {
    const html = renderPanel({ devices: undefined })
    expect(html).toContain('—')
    const dashMatches = html.match(/—/g) ?? []
    expect(dashMatches.length).toBeGreaterThanOrEqual(5)
  })

  it('orders battery service due before stale devices and hides healthy devices in attention-only mode', () => {
    const html = renderPanel()
    const trcIdx = html.indexOf('TRC-01')
    const colIdx = html.indexOf('COL-01')
    expect(trcIdx).toBeGreaterThan(-1)
    expect(colIdx).toBeGreaterThan(-1)
    expect(trcIdx).toBeLessThan(colIdx)
    expect(html).not.toContain('SOIL-01')
  })

  it('shows Dispatch Crew button for supervisor+ and hides it for field_operator', () => {
    const supHtml = renderPanel()
    expect(supHtml).toContain('Dispatch Crew')

    const opHtml = renderPanel({ farm: { ...FARM, role: 'field_operator' } })
    expect(opHtml).not.toContain('Dispatch Crew')
    expect(opHtml).toContain('Supervisor role required')
  })

  it('renders bilingual Indonesian labels cleanly', () => {
    const html = renderPanel({ locale: 'id' })
    expect(html).toContain('Stasiun Pantau IoT')
    expect(html).toContain('Perlu Perhatian')
    expect(html).toContain('Saran Kontekstual')
  })
})

describe('WatchStationMap', () => {
  it('renders mapped collar/tracker pins and reports unmapped count', () => {
    const byId = new Map(DEVICES.map((d) => [d.id, d]))
    const html = renderToString(
      <WatchStationMap
        trackers={TRACKERS}
        devicesById={byId}
        now={NOW}
        locale="en"
        onOpenFullMap={vi.fn()}
      />,
    )
    expect(html).toContain('Cow 12')
    expect(html).toContain('Tractor 2')
    expect(html).toContain('2 mapped')
    expect(html).toContain('1 without a fix')
    expect(html).toContain('Full map')
  })

  it('renders empty state when no GPS fixes exist', () => {
    const html = renderToString(
      <WatchStationMap
        trackers={[]}
        devicesById={new Map()}
        now={NOW}
        locale="en"
      />,
    )
    expect(html).toContain('No GPS fixes reported yet')
  })
})
