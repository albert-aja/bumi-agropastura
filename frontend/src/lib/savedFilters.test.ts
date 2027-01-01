import { describe, expect, it } from 'vitest'
import { buildZoneFilterShareUrl, decodeZoneFilter, encodeZoneFilter, readZoneFilterFromUrl } from './savedFilters'

describe('savedFilters', () => {
  it('round-trips valid zone filter state', () => {
    const filter = { query: 'north', status: 'STRESS' as const, alertsOnly: true }
    const encoded = encodeZoneFilter(filter)
    expect(decodeZoneFilter(encoded)).toEqual(filter)
  })

  it('drops invalid status values and empty payloads', () => {
    expect(decodeZoneFilter('')).toBeNull()
    expect(decodeZoneFilter('s=BOGUS')).toBeNull()
    expect(decodeZoneFilter('s=BOGUS&q=block')).toEqual({
      query: 'block',
      status: '',
      alertsOnly: false,
    })
  })

  it('builds and parses share URL query params', () => {
    const filter = { query: 'A1', status: 'CRITICAL' as const, alertsOnly: false }
    const url = buildZoneFilterShareUrl(filter, 'https://app.bumi.local/zones?tab=1')
    expect(url).toContain('tab=1')
    expect(url).toContain('zf=')
    expect(readZoneFilterFromUrl(new URL(url).search)).toEqual(filter)
  })

  it('removes zf param when filter is empty', () => {
    const url = buildZoneFilterShareUrl(
      { query: '', status: '', alertsOnly: false },
      'https://app.bumi.local/zones?zf=q%3DA1&tab=1',
    )
    expect(url).not.toContain('zf=')
    expect(url).toContain('tab=1')
  })
})
