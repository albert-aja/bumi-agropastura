import { describe, expect, it } from 'vitest'
import type { SpatialLayer } from '../../types/api'
import {
  buildDraftFeatureCollection,
  buildDraftGeometry,
  buildMapStyle,
  estimateAreaM2,
  estimateDistanceM,
  formatArea,
  formatDistance,
  layerStyleProps,
  parseCoordSearch,
} from './mapGeometry'

describe('mapGeometry', () => {
  it('parses valid lat/lon search strings and rejects invalid ones', () => {
    expect(parseCoordSearch('-6.915, 107.606')).toEqual({ lat: -6.915, lon: 107.606 })
    expect(parseCoordSearch('-2.210 113.920')).toEqual({ lat: -2.21, lon: 113.92 })
    expect(parseCoordSearch('95.0, 107.6')).toBeNull()
    expect(parseCoordSearch('-6.9, 200.0')).toBeNull()
    expect(parseCoordSearch('Z-CORN-01')).toBeNull()
  })

  it('builds draft geometries and auto-closes polygons', () => {
    expect(buildDraftGeometry('Point', [])).toBeNull()
    expect(buildDraftGeometry('Point', [[107.6, -6.9]])).toEqual({ type: 'Point', coordinates: [107.6, -6.9] })

    expect(buildDraftGeometry('LineString', [[107.6, -6.9]])).toBeNull()
    expect(buildDraftGeometry('LineString', [[107.6, -6.9], [107.61, -6.9]])).toEqual({
      type: 'LineString',
      coordinates: [[107.6, -6.9], [107.61, -6.9]],
    })

    expect(buildDraftGeometry('Polygon', [[107.6, -6.9], [107.61, -6.9]])).toBeNull()
    const poly = buildDraftGeometry('Polygon', [
      [107.6, -6.9],
      [107.61, -6.9],
      [107.61, -6.91],
    ])
    expect(poly?.type).toBe('Polygon')
    const rings = poly?.coordinates as [number, number][][]
    expect(rings[0]).toHaveLength(4)
    expect(rings[0][0]).toEqual(rings[0][3])

    const fc = buildDraftFeatureCollection('Polygon', [
      [107.6, -6.9],
      [107.61, -6.9],
      [107.61, -6.91],
    ])
    expect(fc.features.filter((f) => f.properties.kind === 'vertex')).toHaveLength(3)
    expect(fc.features.filter((f) => f.properties.kind === 'polygon')).toHaveLength(1)
  })

  it('estimates geodesic distance and polygon area reasonably for Indonesia', () => {
    // ~100 m north-south near Bandung (-6.915)
    const d = estimateDistanceM([
      [107.606, -6.915],
      [107.606, -6.914101],
    ])
    expect(d).toBeGreaterThan(95)
    expect(d).toBeLessThan(105)

    // ~100 m x 100 m square (~10,000 m²)
    const area = estimateAreaM2([
      [107.606, -6.915],
      [107.606905, -6.915],
      [107.606905, -6.914101],
      [107.606, -6.914101],
    ])
    expect(area).toBeGreaterThan(9500)
    expect(area).toBeLessThan(10500)
  })

  it('builds open-source MapLibre styles with zero ArcGIS dependencies', () => {
    for (const bm of ['osm', 'topo', 'blank'] as const) {
      const style = buildMapStyle(bm)
      expect(style.version).toBe(8)
      expect(JSON.stringify(style).toLowerCase()).not.toContain('arcgis')
      expect(style.glyphs).toBeUndefined()
    }
  })

  it('formats areas, distances, and merges layer style defaults', () => {
    expect(formatArea(2500, 'en')).toContain('2,500')
    expect(formatArea(25000, 'en')).toContain('ha')
    expect(formatDistance(850, 'en')).toContain('850 m')
    expect(formatDistance(1500, 'en')).toContain('1.5 km')

    const layer: SpatialLayer = {
      id: 'l1', farmId: 'f1', code: 'zones', nameKey: 'gis.layer.zones',
      layerGroup: 'agronomy', sourceKind: 'mvt_vector',
      styleJson: { fillColor: '#123456', fillOpacity: 0.4 },
      zOrder: 30, defaultVisible: true, minZoom: 0, maxZoom: 22,
    }
    const st = layerStyleProps(layer)
    expect(st.fillColor).toBe('#123456')
    expect(st.fillOpacity).toBe(0.4)
    expect(st.lineColor).toBe('#2e7d32')
  })
})
