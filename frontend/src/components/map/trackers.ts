import type { Fix, Tracker } from '../../types/api'

export type TrackerState = 'outside' | 'stale' | 'ok'

export const trackerState = (t: Tracker): TrackerState => (t.outside ? 'outside' : t.stale ? 'stale' : 'ok')

export const mappable = (trackers: Tracker[]) => trackers.filter((t): t is Tracker & { latest: Fix } => t.latest !== null)

/** Today's path of one tracker; a single fix is no line. */
export function trailGeoJson(fixes: Fix[]): GeoJSON.FeatureCollection {
  return {
    type: 'FeatureCollection',
    features: fixes.length < 2 ? [] : [{
      type: 'Feature',
      properties: {},
      geometry: { type: 'LineString', coordinates: fixes.map((f) => [f.lon, f.lat]) },
    }],
  }
}
