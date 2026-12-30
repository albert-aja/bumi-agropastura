import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import DevicesPanel, { daysLeft, seenBetween, sortDevices, sparkline } from './DevicesPanel'
import type { DeviceHealth } from '../types/api'

const now = new Date('2026-12-18T12:00:00Z')
const base: DeviceHealth = {
  id: 'd1', serial: 'SIM-RAIN-001', typeCode: 'rain_gauge', simulated: true,
  attachment: { targetType: 'zone', targetId: 'z1', targetName: 'Zone A1', meterRole: 'rain', from: '2026-12-01T00:00:00Z' },
  lastSeenAt: '2026-12-18T11:50:00Z', lastBatteryV: 3.7,
  stale: false, batteryRunwayDays: null, batterySlopeVPerDay: null, evaluatedAt: null, batteryCurrent: false,
  alertCodes: null, batteryServiceDue: false, batterySeries: [], batteryVMin: null,
}
const dev = (over: Partial<DeviceHealth>): DeviceHealth => ({ ...base, ...over })
// React separates adjacent text nodes with <!-- --> in server output
const clean = (s: string) => s.replace(/<!-- -->/g, '')
const html = (d: DeviceHealth, locale: 'en' | 'id' = 'en') =>
  clean(renderToString(<DevicesPanel devices={[d]} now={now} locale={locale} />))
const sparkSvg = (h: string) => h.match(/<svg[^>]*role="img"[\s\S]*?<\/svg>/)?.[0] ?? ''
const series = (...volts: number[]) =>
  volts.map((v, i) => ({ at: `2026-12-18T0${i}:00:00Z`, volts: v }))

describe('DevicesPanel', () => {
  it('shows a simulated badge, the attachment and the meter role', () => {
    const h = html(base)
    expect(h).toContain('simulated')
    expect(h).toContain('Zone A1 (rain)')
    expect(h).toContain('SIM-RAIN-001')
    expect(h).toContain('10 min ago')
    expect(h).toContain('3.7 V')
    expect(h).not.toContain('stale')
  })

  it('shows only the target name when the attachment has no meter role', () => {
    const h = html(dev({ attachment: { ...base.attachment!, meterRole: null } }))
    expect(h).toContain('Zone A1')
    expect(h).not.toContain('null')
    expect(h).not.toContain('()')
  })

  it('shows the stale badge exactly when the server says so', () => {
    // the server applies the device type's own limit, so the age on screen does not decide
    expect(html(dev({ lastSeenAt: '2026-12-18T11:00:00Z', stale: false }))).not.toContain('stale')
    expect(html(dev({ stale: true }))).toContain('stale')
    expect(html(dev({ lastSeenAt: null, stale: true }))).toContain('never')
  })

  it('marks an old battery check, keeping the service warning', () => {
    const old = dev({ evaluatedAt: '2026-12-10T08:00:00Z', batteryServiceDue: true })
    expect(html(old)).toContain('not checked since 10 Dec 2026')
    expect(html(old)).toContain('needs battery service')
    expect(html(old, 'id')).toContain('belum diperiksa sejak 10 Des 2026')
    expect(html(dev({ evaluatedAt: '2026-12-18T11:55:00Z', batteryCurrent: true }))).not.toContain('not checked')
    expect(html(base)).not.toContain('not checked') // never checked: just —
  })

  it('keeps the previous rows under the error when a reload fails', () => {
    const h = clean(renderToString(<DevicesPanel devices={[base]} error="boom" now={now} />))
    expect(h).toContain('boom')
    expect(h).toContain('SIM-RAIN-001')
  })

  it('shows the battery service badge only when due', () => {
    expect(html(base)).not.toContain('needs battery service')
    expect(html(dev({ batteryServiceDue: true }))).toContain('needs battery service')
  })

  it('shows — for unknown values, never 0 or NaN', () => {
    const h = html(dev({ lastBatteryV: null, attachment: null }))
    // attached to, battery, days left, trend
    expect(h.match(/—/g)).toHaveLength(4)
    expect(h).not.toContain('NaN')
    expect(h).not.toMatch(/>0 V<|>0</)
  })

  it('renders Bahasa Indonesia labels when locale=id', () => {
    const h = html(dev({ batteryServiceDue: true, batterySeries: series(3.9, 3.8) }), 'id')
    expect(h).toContain('simulasi')
    expect(h).toContain('10 mnt lalu')
    expect(h).toContain('Terakhir aktif')
    expect(h).toContain('Sisa hari')
    expect(h).toContain('perlu servis baterai')
    expect(h).toContain('Baterai 7 hari terakhir')
  })

  it('shows loading before data, and the error instead of a table when the request failed', () => {
    const loading = clean(renderToString(<DevicesPanel now={now} />))
    expect(loading).toContain('Loading...')
    expect(loading).not.toContain('No devices')
    const failed = clean(renderToString(<DevicesPanel error="boom" now={now} />))
    expect(failed).toContain('boom')
    expect(failed).not.toContain('Loading')
    expect(failed).not.toContain('No devices')
    expect(renderToString(<DevicesPanel devices={[]} now={now} />)).toContain('No devices')
  })
})

describe('daysLeft', () => {
  it('floors to whole days, shows <1 below a day, — when unknown', () => {
    expect(daysLeft(12.9)).toBe('12')
    expect(daysLeft(1)).toBe('1')
    expect(daysLeft(0.99)).toBe('<1')
    expect(daysLeft(0)).toBe('<1')
    expect(daysLeft(null)).toBe('—')
  })
})

describe('seenBetween', () => {
  it('uses the farm time zone when filtering lastSeenAt', () => {
    // 2026-03-04T17:30:00Z = 2026-03-05 00:30 in Asia/Jakarta
    expect(seenBetween('2026-03-04T17:30:00Z', '2026-03-05', '2026-03-05', 'Asia/Jakarta')).toBe(true)
    expect(seenBetween('2026-03-04T17:30:00Z', '', '2026-03-04', 'Asia/Jakarta')).toBe(false)
    expect(seenBetween(null, '2026-03-05', '2026-03-05', 'Asia/Jakarta')).toBe(false)
  })
})

describe('sortDevices', () => {
  it('orders battery service, then stale, then fewest days left, unknown last, ties by serial', () => {
    const list = [
      dev({ serial: 'unknown-b', stale: false }),
      dev({ serial: 'unknown-a', stale: false }),
      dev({ serial: 'days-30', stale: false, batteryRunwayDays: 30 }),
      dev({ serial: 'stale', stale: true }),
      dev({ serial: 'days-20', stale: false, batteryRunwayDays: 20 }),
      dev({ serial: 'service', stale: true, batteryServiceDue: true, batteryRunwayDays: 2 }),
    ]
    expect(sortDevices(list).map((d) => d.serial))
      .toEqual(['service', 'stale', 'days-20', 'days-30', 'unknown-a', 'unknown-b'])
    expect(list[0].serial).toBe('unknown-b') // input untouched
  })

})

describe('sparkline', () => {
  it('does not stretch a tiny wobble to the full height', () => {
    const [a, b] = sparkline(series(3.80, 3.81), now)
    expect(a.y - b.y).toBeCloseTo(1, 5) // 0.01 V of a 0.2 V minimum range, over 20 units
  })

  it('draws nothing for no points', () => {
    expect(sparkSvg(html(base))).toBe('') // device-type icons are svg too
  })

  it('draws a dot for one point', () => {
    const h = sparkSvg(html(dev({ batterySeries: series(3.8) })))
    expect(h).toContain('<circle')
    expect(h).not.toContain('<path')
    expect(h).not.toContain('NaN')
  })

  it('draws an accessible line for many points, including a flat series', () => {
    for (const s of [series(3.9, 3.8, 3.7), series(3.8, 3.8)]) {
      const h = html(dev({ batterySeries: s }))
      expect(h).toMatch(/<path d="M[\d. L]+"/)
      expect(h).toContain('role="img"')
      expect(h).toContain('aria-label="Battery over the last 7 days')
      expect(h).not.toContain('NaN')
    }
  })

  it('places later points to the right and higher volts higher, inside the box', () => {
    const pts = sparkline(series(3.0, 4.0), now)
    expect(pts[1].x).toBeGreaterThan(pts[0].x)
    expect(pts[1].y).toBeLessThan(pts[0].y)
    for (const p of pts) {
      expect(p.x).toBeGreaterThanOrEqual(0)
      expect(p.x).toBeLessThanOrEqual(100)
      expect(p.y).toBeGreaterThanOrEqual(0)
      expect(p.y).toBeLessThanOrEqual(24)
    }
  })
})
