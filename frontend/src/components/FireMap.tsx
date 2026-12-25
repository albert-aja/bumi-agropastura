import { useEffect, useRef } from 'react'
import 'maplibre-gl/dist/maplibre-gl.css'
import { buildMapStyle } from './map/mapGeometry'

export interface FirePoint { lat: number; lon: number; label: string; kind: 'farm' | 'hotspot' | 'stop' | 'smoke' }

const COLORS = { farm: 'var(--primary, #1f6f43)', hotspot: '#d9480f', stop: '#1c7ed6', smoke: '#c92a2a' }

/** A small map that fits itself to the given points. */
export default function FireMap({ points, label }: { points: FirePoint[]; label: string }) {
  const box = useRef<HTMLDivElement>(null)

  useEffect(() => {
    if (!box.current || points.length === 0) return
    let cancelled = false
    let remove = () => {}
    void import('maplibre-gl').then((ml) => {
      if (cancelled || !box.current) return
      const map = new ml.Map({ container: box.current, style: buildMapStyle('osm'), center: [points[0].lon, points[0].lat], zoom: 11 })
      remove = () => map.remove()
      const bounds = new ml.LngLatBounds()
      for (const p of points) {
        new ml.Marker({ color: COLORS[p.kind] }).setLngLat([p.lon, p.lat]).setPopup(new ml.Popup().setText(p.label)).addTo(map)
        bounds.extend([p.lon, p.lat])
      }
      if (points.length > 1) map.fitBounds(bounds, { padding: 48, maxZoom: 14, animate: false })
    }).catch(() => { /* no WebGL: the list beside the map still shows everything */ })
    return () => { cancelled = true; remove() }
  }, [points])

  return <div ref={box} role="img" aria-label={label} style={{ height: 320, borderRadius: 12, overflow: 'hidden' }} />
}
