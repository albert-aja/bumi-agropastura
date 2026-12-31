import { describe, expect, it, vi } from 'vitest'
import { renderToStaticMarkup } from 'react-dom/server'
import { ApiError } from '../../api/client'
import type { WaterNetwork } from '../../types/api'
import {
  buildWaterNetworkEdgesGeoJson,
  buildWaterNetworkNodesGeoJson,
  formatMetric,
  isInUseRetireError,
  unplacedWaterAssets,
} from './waterNetworkGeoJson'
import WaterNetworkPanel from './WaterNetworkPanel'

const sampleNetwork: WaterNetwork = {
  pumps: [{ id: 'p1', code: 'P-1', name: 'Pump One' }],
  manifolds: [{ id: 'm1', code: 'M-1', name: 'Manifold One' }],
  waterSources: [
    {
      id: 'ws1',
      farmId: 'f1',
      code: 'WS-1',
      name: 'Main Borehole',
      sourceType: 'borehole',
      capacityM3: 500,
      reliableFlowLMin: null,
      status: 'active',
      spatialAssetId: null,
      metadata: {},
      createdAt: '2026-01-01T00:00:00Z',
    },
  ],
  nodes: [
    {
      id: 'n1',
      farmId: 'f1',
      nodeKind: 'pump',
      code: 'P-1',
      name: 'Pump One',
      linkedTable: 'pumps',
      linkedId: 'p1',
      spatialAssetId: 'a1',
      elevationM: null,
      status: 'active',
      operationalStatus: 'active',
      ratedFlowLMin: 100,
      ratedPowerW: null,
      powerSupplyId: null,
      geometry: { type: 'Point', coordinates: [107.6, -6.9] },
      centroidLon: 107.6,
      centroidLat: -6.9,
      metadata: {},
    },
    {
      id: 'n2',
      farmId: 'f1',
      nodeKind: 'manifold',
      code: 'M-1',
      name: 'Manifold One',
      linkedTable: 'manifolds',
      linkedId: 'm1',
      spatialAssetId: null,
      elevationM: null,
      status: 'active',
      operationalStatus: 'active',
      ratedFlowLMin: null,
      ratedPowerW: null,
      powerSupplyId: null,
      geometry: null,
      centroidLon: null,
      centroidLat: null,
      metadata: {},
    },
  ],
  edges: [
    {
      id: 'e1',
      farmId: 'f1',
      code: 'E-1',
      name: 'Main Pipe',
      edgeKind: 'main_line',
      fromNodeId: 'n1',
      toNodeId: 'n2',
      linkedIrrigationLineId: null,
      linkedLineCode: null,
      linkedLineName: null,
      lineFlowRateLMin: null,
      nominalPressureKpa: null,
      spatialAssetId: null,
      diameterMm: null,
      ratedFlowLMin: null,
      allocationFraction: null,
      status: 'active',
      operationalStatus: null,
      geometry: null,
      lengthM: null,
      metadata: {},
    },
  ],
  zoneLinks: [],
}

const noop = () => {}

describe('waterNetworkGeoJson helpers', () => {
  it('formatMetric preserves null/undefined/NaN as em dash', () => {
    expect(formatMetric(null, 1, 'm')).toBe('—')
    expect(formatMetric(undefined, 1, 'L/min')).toBe('—')
    expect(formatMetric(Number.NaN, 1, 'm')).toBe('—')
    expect(formatMetric(125.44, 1, 'm')).toBe('125.4 m')
  })

  it('unplacedWaterAssets lists active nodes and edges without geometry', () => {
    const items = unplacedWaterAssets(sampleNetwork)
    expect(items).toHaveLength(2)
    expect(items.map((x) => x.code)).toEqual(['M-1', 'E-1'])
  })

  it('buildWaterNetworkNodesGeoJson skips unplaced nodes', () => {
    const fc = buildWaterNetworkNodesGeoJson(sampleNetwork.nodes, 'n1')
    expect(fc.features).toHaveLength(1)
    expect(fc.features[0].properties?.selected).toBe(true)
  })

  it('buildWaterNetworkEdgesGeoJson omits edges with unplaced endpoints and no geometry', () => {
    const fc = buildWaterNetworkEdgesGeoJson(sampleNetwork.edges, sampleNetwork.nodes, null)
    expect(fc.features).toHaveLength(0)
  })

  it('isInUseRetireError detects 409 IN_USE_RETIRE_INSTEAD', () => {
    const err = new ApiError(409, 'in use', 'IN_USE_RETIRE_INSTEAD')
    expect(isInUseRetireError(err)).toBe(true)
    expect(isInUseRetireError(new ApiError(400, 'bad', 'BAD_REQUEST'))).toBe(false)
    expect(isInUseRetireError(new Error('IN_USE_RETIRE_INSTEAD'))).toBe(true)
  })
})

describe('WaterNetworkPanel SSR & RBAC gating', () => {
  const baseProps = {
    farmId: 'f1',
    network: sampleNetwork,
    zones: [],
    loading: false,
    mode: 'inspect' as const,
    selected: { kind: 'node' as const, id: 'n2' },
    pendingCoord: null,
    draftCoords: [] as [number, number][],
    movingNodeId: null,
    onClose: noop,
    onSelect: noop,
    onModeChange: noop,
    onStartMoveNode: noop,
    onClearPending: noop,
    onUndoVertex: noop,
    onClearVertices: noop,
    onFocusCoord: noop,
    onFocusZone: noop,
    onMutated: vi.fn(),
  }

  it('shows edit controls for supervisor+ and renders em dash for missing metrics', () => {
    const html = renderToStaticMarkup(<WaterNetworkPanel {...baseProps} locale="en" canEdit={true} />)
    expect(html).toContain('Water network editor')
    expect(html).toContain('Add source')
    expect(html).toContain('Add node')
    expect(html).toContain('Draw pipe')
    expect(html).toContain('Unplaced (2)')
    expect(html).toContain('—')
  })

  it('hides edit controls and shows read-only hint for field_operator', () => {
    const html = renderToStaticMarkup(<WaterNetworkPanel {...baseProps} locale="en" canEdit={false} />)
    expect(html).toContain('Read-only view')
    expect(html).not.toContain('Add source')
    expect(html).not.toContain('Draw pipe')
    expect(html).not.toContain('Retire')
    expect(html).not.toContain('Delete')
  })

  it('renders cleanly in Indonesian locale', () => {
    const html = renderToStaticMarkup(<WaterNetworkPanel {...baseProps} locale="id" canEdit={true} />)
    expect(html).toContain('Editor jaringan air')
    expect(html).toContain('Tambah sumber')
    expect(html).toContain('Gambar pipa')
  })
})
