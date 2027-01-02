import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { ZoneLayer } from '../types/api'
import { ZoneLayersBody } from './ZoneLayers'

describe('ZoneLayersBody', () => {
  const layers: ZoneLayer[] = [
    { batchId: 'b1', stratum: null, mainCrop: true, cropCode: 'COCONUT', startDate: '2026-01-01', status: 'active' },
    { batchId: 'b2', stratum: 'middle', mainCrop: false, cropCode: 'COCOA', startDate: '2026-06-01', status: 'active' },
  ]

  it('shows both layers and the main-crop-only note in English', () => {
    const html = renderToStaticMarkup(<ZoneLayersBody layers={layers} locale="en" canManage={false} />)
    expect(html).toContain('Main crop')
    expect(html).toContain('Middle')
    expect(html).toContain('Water, fertilizer, and stage calculations cover the main crop only.')
  })

  it('renders Indonesian labels without English text', () => {
    const html = renderToStaticMarkup(<ZoneLayersBody layers={layers} locale="id" canManage={false} />)
    expect(html).toContain('Tanaman utama')
    expect(html).toContain('Tengah')
    expect(html).toContain('Perhitungan air, pupuk, dan fase hanya mencakup tanaman utama.')
    expect(html).not.toContain('Main crop')
    expect(html).not.toContain('Water, fertilizer')
  })
})
