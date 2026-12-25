import { useEffect, useRef, useState } from 'react'
import type { GeoJSONSource, Map as MapLibreMap, Marker } from 'maplibre-gl'
import { api } from '../../api/client'
import type { Fix, Tracker } from '../../types/api'
import { palette } from '../../theme/colors'
import { mappable, trackerState, trailGeoJson } from './trackers'

const POLL_MS = 15_000
const TRAIL = 'bumi-tracker-trail'

/**
 * Cows and tractors on the farm map: markers, and today's trail of the one that is picked.
 * Polls while the page is visible; a failed poll keeps what is on screen.
 */
export function useTrackerLayer(map: MapLibreMap | null, farmId: string, styleSeq: number, clickable: boolean) {
  const [data, setData] = useState<{ farmId: string; list: Tracker[] }>({ farmId: '', list: [] })
  const [visible, setVisible] = useState(true)
  const [picked, setPicked] = useState<string | null>(null)
  const [trail, setTrail] = useState<{ deviceId: string; fixes: Fix[] } | null>(null)
  const markers = useRef(new Map<string, Marker>())

  const trackers = data.farmId === farmId ? data.list : []
  const selected = trackers.find((x) => x.deviceId === picked) ?? null

  useEffect(() => {
    if (!farmId) return
    let stopped = false
    const load = () => {
      if (document.hidden) return
      api.positions(farmId).then((list) => { if (!stopped) setData({ farmId, list }) }).catch(() => {})
      if (picked) {
        api.track(farmId, picked).then((fixes) => { if (!stopped) setTrail({ deviceId: picked, fixes }) }).catch(() => {})
      }
    }
    load()
    const timer = setInterval(load, POLL_MS)
    document.addEventListener('visibilitychange', load)
    return () => {
      stopped = true
      clearInterval(timer)
      document.removeEventListener('visibilitychange', load)
    }
  }, [farmId, picked])

  useEffect(() => setPicked(null), [farmId])

  useEffect(() => {
    if (!map) return
    let stopped = false
    void import('maplibre-gl').then((ml) => {
      if (stopped) return
      const shown = visible ? mappable(trackers) : []
      const keep = new Set(shown.map((x) => x.deviceId))
      markers.current.forEach((marker, id) => {
        if (keep.has(id)) return
        marker.remove()
        markers.current.delete(id)
      })
      for (const x of shown) {
        let marker = markers.current.get(x.deviceId)
        if (!marker) {
          const el = document.createElement('button')
          el.type = 'button'
          el.textContent = x.kind === 'animal' ? '\u{1F404}' : '\u{1F69C}'
          el.addEventListener('click', (ev) => { ev.stopPropagation(); setPicked(x.deviceId) })
          marker = new ml.Marker({ element: el }).setLngLat([x.latest.lon, x.latest.lat]).addTo(map)
          markers.current.set(x.deviceId, marker)
        }
        const el = marker.getElement()
        el.className = `maplibregl-marker maplibregl-marker-anchor-center tracker-marker ${trackerState(x)}`
        el.setAttribute('aria-label', x.label)
        el.title = x.label
        el.style.pointerEvents = clickable ? 'auto' : 'none'   // measuring and drawing clicks pass through
        marker.setLngLat([x.latest.lon, x.latest.lat])
      }
    })
    return () => { stopped = true }
  }, [map, trackers, visible, clickable]) // eslint-disable-line react-hooks/exhaustive-deps

  // markers belong to one map instance
  useEffect(() => () => {
    markers.current.forEach((m) => m.remove())
    markers.current.clear()
  }, [map])

  useEffect(() => {
    if (!map) return
    const draw = () => {
      const data = trailGeoJson(visible && selected && trail?.deviceId === selected.deviceId ? trail.fixes : [])
      const source = map.getSource(TRAIL) as GeoJSONSource | undefined
      if (source) return source.setData(data)
      map.addSource(TRAIL, { type: 'geojson', data })
      map.addLayer({ id: TRAIL, type: 'line', source: TRAIL, paint: { 'line-color': palette.cyan500, 'line-width': 3 } })
    }
    // a basemap switch drops every source: styleSeq brings us back, and a style still loading is retried
    if (map.isStyleLoaded()) draw()
    else map.once('idle', draw)
    return () => { map.off('idle', draw) }
  }, [map, styleSeq, trail, selected, visible])

  return { trackers, visible, setVisible, selected, clear: () => setPicked(null) }
}
