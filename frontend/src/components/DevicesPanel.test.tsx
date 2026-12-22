import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import DevicesPanel from './DevicesPanel'
import type { Device } from '../types/api'

const now = new Date('2026-12-18T12:00:00Z')
const base: Device = {
  id: 'd1', serial: 'SIM-RAIN-001', name: 'Rain gauge', typeCode: 'rain_gauge', status: 'active', simulated: true,
  attachment: { targetType: 'zone', targetId: 'z1', targetName: 'Zone A1', meterRole: 'rain', from: '2026-12-01T00:00:00Z' },
  lastSeenAt: '2026-12-18T11:50:00Z', lastBatteryV: 3.7,
}
const html = (d: Device) => renderToString(<DevicesPanel devices={[d]} now={now} />)

describe('DevicesPanel', () => {
  it('shows a simulated badge and the attachment', () => {
    const h = html(base)
    expect(h).toContain('simulated')
    expect(h).toContain('Zone A1')
    expect(h).toContain('SIM-RAIN-001')
    expect(h).toContain('10 min ago')
    expect(h).not.toContain('stale')
  })
  it('marks a device stale when last seen > 30 min ago or never', () => {
    expect(html({ ...base, lastSeenAt: '2026-12-18T11:00:00Z' })).toContain('stale')
    const never = html({ ...base, lastSeenAt: null })
    expect(never).toContain('stale')
    expect(never).toContain('never')
  })
  it('shows — for unknown battery, never 0 or NaN', () => {
    const h = html({ ...base, lastBatteryV: null })
    expect(h).toContain('—')
    expect(h).not.toContain('NaN')
    expect(h).not.toMatch(/>0 V|>0</)
    expect(html(base)).toContain('3.7 V')
  })
  it('shows only the target name when the attachment has no meter role', () => {
    const h = html({ ...base, attachment: { ...base.attachment!, meterRole: null } })
    expect(h).toContain('Zone A1')
    expect(h).not.toContain('(null)')
    expect(h).not.toContain('null')
    expect(h).not.toContain('()')
  })
  it('shows the meter role when present', () => {
    const h = html({ ...base, attachment: { ...base.attachment!, targetName: 'Line A', meterRole: 'line_meter' } })
    expect(h).toContain('Line A')
    expect(h).toContain('line_meter')
  })
  it('renders Bahasa Indonesia labels when locale=id', () => {
    const h = renderToString(<DevicesPanel devices={[base]} now={now} locale="id" />)
    expect(h).toContain('simulasi')
    expect(h).toContain('10 mnt lalu')
    expect(h).toContain('Terakhir aktif')
  })
})
