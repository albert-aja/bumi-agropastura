import { useEffect, useRef } from 'react'
import 'maplibre-gl/dist/maplibre-gl.css'
import type { GeoJSONSource, Map as MlMap, Marker } from 'maplibre-gl'
import { t, type Locale } from '../../i18n'
import { palette } from '../../theme/colors'
import { buildDraftGeometry, buildMapStyle, estimateAreaM2, formatArea } from '../map/mapGeometry'
import { Button } from '../ui'

const DRAFT_SOURCE = 'wizard-draft'
const DEFAULT_CENTER: [number, number] = [113.9, -0.8]

/** Small MapLibre picker supporting either one point (farm location) or a polygon (zone border). Degrades gracefully without WebGL. */
export default function MapPicker({ mode, center, value, onChange, locale }: {
  mode: 'point' | 'polygon'
  center: [number, number] | null
  value: [number, number][]
  onChange: (coords: [number, number][]) => void
  locale: Locale
}) {
  const box = useRef<HTMLDivElement>(null)
  const mapRef = useRef<MlMap | null>(null)
  const markerRef = useRef<Marker | null>(null)
  const mlRef = useRef<typeof import('maplibre-gl') | null>(null)
  const valueRef = useRef(value)
  valueRef.current = value
  const onChangeRef = useRef(onChange)
  onChangeRef.current = onChange
  const modeRef = useRef(mode)
  modeRef.current = mode

  useEffect(() => {
    if (!box.current) return
    let cancelled = false
    let remove = () => {}
    void import('maplibre-gl').then((ml) => {
      if (cancelled || !box.current) return
      mlRef.current = ml
      const initialCenter = valueRef.current[0] ?? center ?? DEFAULT_CENTER
      const initialZoom = valueRef.current.length > 0 ? 13 : center ? 12 : 5
      const map = new ml.Map({
        container: box.current,
        style: buildMapStyle('osm'),
        center: initialCenter,
        zoom: initialZoom,
      })
      mapRef.current = map
      map.getCanvas().style.cursor = 'crosshair'
      remove = () => {
        markerRef.current?.remove()
        markerRef.current = null
        mapRef.current = null
        map.remove()
      }

      map.on('load', () => {
        map.addSource(DRAFT_SOURCE, {
          type: 'geojson',
          data: { type: 'FeatureCollection', features: [] },
        })
        map.addLayer({
          id: 'wizard-draft-fill',
          type: 'fill',
          source: DRAFT_SOURCE,
          paint: { 'fill-color': palette.fireFarm, 'fill-opacity': 0.25 },
        })
        map.addLayer({
          id: 'wizard-draft-line',
          type: 'line',
          source: DRAFT_SOURCE,
          paint: { 'line-color': palette.fireFarm, 'line-width': 2 },
        })
        map.addLayer({
          id: 'wizard-draft-pts',
          type: 'circle',
          source: DRAFT_SOURCE,
          filter: ['==', ['geometry-type'], 'Point'],
          paint: { 'circle-color': palette.fireFarm, 'circle-radius': 5 },
        })
        syncOverlays(map, ml, modeRef.current, valueRef.current, markerRef)
      })

      map.on('click', (e) => {
        const pt: [number, number] = [Number(e.lngLat.lng.toFixed(6)), Number(e.lngLat.lat.toFixed(6))]
        if (modeRef.current === 'point') {
          onChangeRef.current([pt])
        } else {
          onChangeRef.current([...valueRef.current, pt])
        }
      })
    }).catch(() => { /* no WebGL: manual coordinate/area fields still work */ })
    return () => { cancelled = true; remove() }
  }, [center?.[0], center?.[1]]) // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    const map = mapRef.current
    const ml = mlRef.current
    if (!map || !ml) return
    syncOverlays(map, ml, mode, value, markerRef)
  }, [mode, value])

  const areaM2 = mode === 'polygon' && value.length >= 3 ? estimateAreaM2(value) : null

  return (
    <div className="space-y-2">
      <div
        ref={box}
        role="img"
        aria-label={t(locale, mode === 'point' ? 'wizard.map.pointLabel' : 'wizard.map.polygonLabel')}
        style={{ height: 260, borderRadius: 10, overflow: 'hidden' }}
        className="border"
      />
      <div className="flex flex-wrap items-center gap-2 text-sm">
        <span className="muted">
          {t(locale, mode === 'point' ? 'wizard.map.pointHint' : 'wizard.map.polygonHint')}
        </span>
        {mode === 'polygon' && areaM2 !== null && (
          <strong>{t(locale, 'wizard.map.areaEstimate', { area: formatArea(areaM2, locale) })}</strong>
        )}
        {value.length > 0 && (
          <div className="ml-auto flex gap-2">
            {mode === 'polygon' && (
              <Button variant="secondary" type="button" onClick={() => onChange(value.slice(0, -1))}>
                {t(locale, 'wizard.map.undo')}
              </Button>
            )}
            <Button variant="secondary" type="button" onClick={() => onChange([])}>
              {t(locale, 'wizard.map.clear')}
            </Button>
          </div>
        )}
      </div>
    </div>
  )
}

function syncOverlays(
  map: MlMap,
  ml: typeof import('maplibre-gl'),
  mode: 'point' | 'polygon',
  coords: [number, number][],
  markerRef: React.MutableRefObject<Marker | null>,
) {
  if (mode === 'point') {
    if (coords.length > 0) {
      if (!markerRef.current) {
        markerRef.current = new ml.Marker({ color: palette.fireFarm }).setLngLat(coords[0]).addTo(map)
      } else {
        markerRef.current.setLngLat(coords[0])
      }
    } else {
      markerRef.current?.remove()
      markerRef.current = null
    }
    return
  }

  markerRef.current?.remove()
  markerRef.current = null
  const src = map.getSource(DRAFT_SOURCE) as GeoJSONSource | undefined
  if (!src) return
  const features: GeoJSON.Feature[] = coords.map((pt) => ({
    type: 'Feature',
    properties: {},
    geometry: { type: 'Point', coordinates: pt },
  }))
  if (coords.length >= 2) {
    const geom = coords.length >= 3
      ? buildDraftGeometry('Polygon', coords)
      : buildDraftGeometry('LineString', coords)
    if (geom) {
      features.push({ type: 'Feature', properties: {}, geometry: geom as GeoJSON.Geometry })
    }
  }
  src.setData({ type: 'FeatureCollection', features })
}
