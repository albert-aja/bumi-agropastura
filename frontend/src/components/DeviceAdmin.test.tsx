import { describe, expect, it, vi } from 'vitest'
import { renderToString } from 'react-dom/server'
import { buildForm } from '../lib/forms'
import { ATTACH_FIELDS, REGISTER_FIELDS } from '../lib/deviceAdmin'

vi.mock('../api/client', () => ({ api: {} }))
const { ApiKeyNotice } = await import('./DeviceAdmin')

describe('device management', () => {
  it('always says whether a new device is simulated', () => {
    const v = { serial: 'S-1', name: 'Rain', deviceTypeCode: 'WEATHER_STATION' }
    expect(buildForm(REGISTER_FIELDS, v)).toEqual({ ...v, simulated: false })
  })
  it('sends the attach time as an ISO instant and omits a blank meter role', () => {
    const body = buildForm(ATTACH_FIELDS, { targetType: 'zone', targetId: 'z', from: '2026-04-01T08:00' })
    expect(body?.from).toBe(new Date('2026-04-01T08:00').toISOString())
    expect(body).not.toHaveProperty('meterRole')
  })
  it('warns that the API key is shown only once', () => {
    const h = renderToString(<ApiKeyNotice serial="S-1" apiKey="secret-key" locale="en" onClose={() => {}} />)
    expect(h).toContain('secret-key')
    expect(h).toContain('only once')
  })
})
