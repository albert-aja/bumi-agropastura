import { ApiError } from '../../api/client'
import { palette } from '../../theme/colors'
import type {
  GeoJsonFeature,
  GeoJsonFeatureCollection,
  WaterNetwork,
  WaterNetworkEdge,
  WaterNetworkNode,
} from '../../types/api'

/** Zero-vs-missing formatter: null/undefined/NaN always renders as em dash. */
export function formatMetric(val: number | null | undefined, digits = 1, unit = ''): string {
  if (val === null || val === undefined || !Number.isFinite(val)) return '—'
  const text = digits === 0 ? Math.round(val).toString() : val.toFixed(digits)
  return unit ? `${text} ${unit}` : text
}

/** Semantic token color for each hydraulic node kind / status (zero raw hex codes). */
export function nodeColor(nodeKind: string, status: string): string {
  if (status === 'retired' || status === 'inactive') return palette.noData
  switch (nodeKind) {
    case 'water_source':
    case 'reservoir':
    case 'storage':
      return palette.sky700
    case 'pump':
      return palette.amber600
    case 'manifold':
      return palette.cyan500
    case 'zone_intake':
      return palette.green800
    case 'drainage_outfall':
      return palette.slateBlue
    default:
      return palette.blue700
  }
}

export function nodeRadius(nodeKind: string, selected: boolean): number {
  const base = nodeKind === 'water_source' || nodeKind === 'pump' ? 8 : nodeKind === 'manifold' ? 7 : 6
  return selected ? base + 3 : base
}

export function edgeColor(status: string, selected: boolean): string {
  if (selected) return palette.amber500
  if (status === 'retired' || status === 'inactive') return palette.noData
  return palette.sky600
}

export function buildWaterNetworkNodesGeoJson(
  nodes: WaterNetworkNode[],
  selectedNodeId: string | null,
): GeoJsonFeatureCollection {
  const features: GeoJsonFeature[] = []
  for (const n of nodes) {
    if (n.centroidLon === null || n.centroidLat === null) continue
    features.push({
      type: 'Feature',
      geometry: { type: 'Point', coordinates: [n.centroidLon, n.centroidLat] },
      properties: {
        wnKind: 'node',
        id: n.id,
        code: n.code,
        name: n.name,
        nodeKind: n.nodeKind,
        status: n.status,
        color: nodeColor(n.nodeKind, n.status),
        radius: nodeRadius(n.nodeKind, n.id === selectedNodeId),
        selected: n.id === selectedNodeId,
      },
    })
  }
  return { type: 'FeatureCollection', features }
}

export function buildWaterNetworkEdgesGeoJson(
  edges: WaterNetworkEdge[],
  nodes: WaterNetworkNode[],
  selectedEdgeId: string | null,
): GeoJsonFeatureCollection {
  const nodeMap = new Map<string, WaterNetworkNode>()
  for (const n of nodes) nodeMap.set(n.id, n)

  const features: GeoJsonFeature[] = []
  for (const e of edges) {
    let geom = e.geometry as { type: string; coordinates: unknown } | null
    if (!geom || geom.type !== 'LineString') {
      const from = nodeMap.get(e.fromNodeId)
      const to = nodeMap.get(e.toNodeId)
      if (
        from && to
        && from.centroidLon !== null && from.centroidLat !== null
        && to.centroidLon !== null && to.centroidLat !== null
      ) {
        geom = {
          type: 'LineString',
          coordinates: [
            [from.centroidLon, from.centroidLat],
            [to.centroidLon, to.centroidLat],
          ],
        }
      } else {
        continue
      }
    }
    const sel = e.id === selectedEdgeId
    features.push({
      type: 'Feature',
      geometry: geom as never,
      properties: {
        wnKind: 'edge',
        id: e.id,
        code: e.code,
        name: e.name,
        edgeKind: e.edgeKind,
        status: e.status,
        color: edgeColor(e.status, sel),
        width: sel ? 5 : e.status === 'retired' ? 2 : 3,
        retired: e.status === 'retired' || e.status === 'inactive',
      },
    })
  }
  return { type: 'FeatureCollection', features }
}

export function buildWaterNetworkDraftGeoJson(
  coords: [number, number][],
  asLine: boolean,
): GeoJsonFeatureCollection {
  const features: GeoJsonFeature[] = []
  if (asLine && coords.length >= 2) {
    features.push({
      type: 'Feature',
      geometry: { type: 'LineString', coordinates: coords },
      properties: { kind: 'draft_line' },
    })
  }
  for (const pt of coords) {
    features.push({
      type: 'Feature',
      geometry: { type: 'Point', coordinates: pt },
      properties: { kind: 'draft_pt' },
    })
  }
  return { type: 'FeatureCollection', features }
}

export interface UnplacedWaterAsset {
  kind: 'node' | 'edge'
  id: string
  code: string
  name: string
  subKind: string
}

export function unplacedWaterAssets(network: WaterNetwork | null): UnplacedWaterAsset[] {
  if (!network) return []
  const out: UnplacedWaterAsset[] = []
  for (const n of network.nodes) {
    if (n.status !== 'retired' && (n.centroidLon === null || n.centroidLat === null)) {
      out.push({ kind: 'node', id: n.id, code: n.code, name: n.name, subKind: n.nodeKind })
    }
  }
  for (const e of network.edges) {
    if (e.status !== 'retired' && !e.geometry) {
      out.push({ kind: 'edge', id: e.id, code: e.code, name: e.name, subKind: e.edgeKind })
    }
  }
  return out
}

export function isInUseRetireError(err: unknown): boolean {
  if (err instanceof ApiError) {
    return err.code === 'IN_USE_RETIRE_INSTEAD' || err.status === 409
  }
  const msg = err instanceof Error ? err.message : String(err)
  return msg.includes('IN_USE_RETIRE_INSTEAD')
}
