import { useEffect, useRef } from 'react'
import 'maplibre-gl/dist/maplibre-gl.css'
import { palette } from '../theme/colors'
import { buildMapStyle } from './map/mapGeometry'

export interface FirePoint {
  lat: number
  lon: number
  label: string
  kind: 'farm' | 'hotspot' | 'stop' | 'smoke' | 'pointUnvisited' | 'pointVisited'
}

const COLORS: Record<FirePoint['kind'], string> = {
  farm: palette.fireFarm,
  hotspot: palette.fireHotspot,
  stop: palette.fireStop,
  smoke: palette.fireSmoke,
  pointUnvisited: palette.firePointUnvisited,
  pointVisited: palette.firePointVisited,
}

/** A small map that fits itself to the given points. Optionally reports clicks for placing patrol points. */
export default function FireMap({ points, label, onPick, center }: {
  points: FirePoint[]
  label: string
  onPick?: (lat: number, lon: number) => void
  center?: [number, number]
}) {
  const box = useRef<HTMLDivElement>(null)
  const onPickRef = useRef(onPick)
  onPickRef.current = onPick
  const interactive = Boolean(onPick)
  const fallbackLon = center?.[0] ?? 113.9
  const fallbackLat = center?.[1] ?? -0.8

  useEffect(() => {
    if (!box.current || (points.length === 0 && !interactive)) return
    let cancelled = false
    let remove = () => {}
    void import('maplibre-gl').then((ml) => {
      if (cancelled || !box.current) return
      const initialCenter: [number, number] = points.length > 0 ? [points[0].lon, points[0].lat] : [fallbackLon, fallbackLat]
      const initialZoom = points.length > 0 ? 11 : center ? 12 : 5
      const map = new ml.Map({ container: box.current, style: buildMapStyle('osm'), center: initialCenter, zoom: initialZoom })
      remove = () => map.remove()
      const bounds = new ml.LngLatBounds()
      for (const p of points) {
        new ml.Marker({ color: COLORS[p.kind] }).setLngLat([p.lon, p.lat]).setPopup(new ml.Popup().setText(p.label)).addTo(map)
        bounds.extend([p.lon, p.lat])
      }
      if (points.length > 1) map.fitBounds(bounds, { padding: 48, maxZoom: 14, animate: false })
      if (interactive) {
        map.getCanvas().style.cursor = 'crosshair'
        map.on('click', (e) => {
          onPickRef.current?.(e.lngLat.lat, e.lngLat.lng)
        })
      }
    }).catch(() => { /* no WebGL: the list beside the map still shows everything */ })
    return () => { cancelled = true; remove() }
  }, [points, interactive, fallbackLon, fallbackLat])

  return <div ref={box} role="img" aria-label={label} style={{ height: 320, borderRadius: 12, overflow: 'hidden' }} />
}
