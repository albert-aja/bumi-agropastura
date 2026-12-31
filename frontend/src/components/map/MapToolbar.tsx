import {
  Boxes, Download, Droplets, Layers, Maximize, MousePointer2, Mountain, Network, PenLine, Ruler,
  Satellite, Square, Upload, type LucideIcon,
} from 'lucide-react'
import { t, type Locale } from '../../i18n'
import type { Farm, SpatialSearchResult } from '../../types/api'
import MapSearchBar from './MapSearchBar'
import type { MapToolMode } from './mapGeometry'

interface MapToolbarProps {
  locale: Locale
  farms: Farm[]
  farmId: string
  onFarmChange: (farmId: string) => void
  mode: MapToolMode
  onModeChange: (mode: MapToolMode) => void
  canManage: boolean
  canExport: boolean
  exporting: boolean
  onImport: () => void
  onExport: (format: 'geojson' | 'csv' | 'gpkg' | 'kml') => void
  onFitFarm: () => void
  hasTrackers: boolean
  trackersVisible: boolean
  onToggleTrackers: (visible: boolean) => void
  showLayers: boolean
  onToggleLayers: () => void
  showHydraulics: boolean
  onToggleHydraulics: () => void
  showWaterNetwork: boolean
  onToggleWaterNetwork: () => void
  showTerrain: boolean
  onToggleTerrain: () => void
  showSatellite: boolean
  onToggleSatellite: () => void
  showTwin: boolean
  onToggleTwin: () => void
  searchQuery: string
  searchResults: SpatialSearchResult[]
  searching: boolean
  hasSearched: boolean
  onSearchQueryChange: (q: string) => void
  onSearchSubmit: () => void
  onSelectSearch: (r: SpatialSearchResult) => void
  onClearSearch: () => void
}

export default function MapToolbar({
  locale,
  farms,
  farmId,
  onFarmChange,
  mode,
  onModeChange,
  canManage,
  canExport,
  exporting,
  onImport,
  onExport,
  onFitFarm,
  hasTrackers,
  trackersVisible,
  onToggleTrackers,
  showLayers,
  onToggleLayers,
  showHydraulics,
  onToggleHydraulics,
  showWaterNetwork,
  onToggleWaterNetwork,
  showTerrain,
  onToggleTerrain,
  showSatellite,
  onToggleSatellite,
  showTwin,
  onToggleTwin,
  searchQuery,
  searchResults,
  searching,
  hasSearched,
  onSearchQueryChange,
  onSearchSubmit,
  onSelectSearch,
  onClearSearch,
}: MapToolbarProps) {
  const tool = (active: boolean, icon: LucideIcon, key: string, onClick: () => void, pressed = true) => {
    const Icon = icon
    return (
      <button type="button" className={`map-tool${active ? ' on' : ''}`} aria-pressed={pressed ? active : undefined} onClick={onClick}>
        <Icon size={15} aria-hidden />
        <span>{t(locale, key)}</span>
      </button>
    )
  }

  return (
    <div className="map-toolbar" role="toolbar" aria-label={t(locale, 'gis.toolbar.label')}>
      {farms.length > 1 && (
        <label className="map-farm-select">
          <span className="muted">{t(locale, 'gis.farm')}</span>
          <select value={farmId} onChange={(e) => onFarmChange(e.target.value)}>
            {farms.map((f) => (
              <option key={f.id} value={f.id}>{f.code} — {f.name}</option>
            ))}
          </select>
        </label>
      )}

      <div className="map-toolbar-group">
        {tool(mode === 'inspect', MousePointer2, 'gis.mode.inspect', () => onModeChange('inspect'))}
        {tool(mode === 'measure-distance', Ruler, 'gis.mode.measureDistance', () => onModeChange('measure-distance'))}
        {tool(mode === 'measure-area', Square, 'gis.mode.measureArea', () => onModeChange('measure-area'))}
        {canManage && tool(mode === 'draw', PenLine, 'gis.mode.draw', () => onModeChange('draw'))}
      </div>

      <div className="map-toolbar-group">
        {canManage && tool(false, Upload, 'gis.import', onImport, false)}
        {canExport && (
          <label className="map-export">
            <Download size={15} aria-hidden />
            <select
              className="map-export-select"
              disabled={exporting}
              defaultValue=""
              aria-label={t(locale, 'gis.export')}
              onChange={(e) => {
                const v = e.target.value as 'geojson' | 'csv' | 'gpkg' | 'kml' | ''
                if (v) onExport(v)
                e.target.value = ''
              }}
            >
              <option value="">{exporting ? t(locale, 'gis.exporting') : t(locale, 'gis.export')}</option>
              <option value="geojson">{t(locale, 'gis.export.geojson')}</option>
              <option value="csv">{t(locale, 'gis.export.csv')}</option>
              <option value="gpkg">{t(locale, 'gis.export.gpkg')}</option>
              <option value="kml">{t(locale, 'gis.export.kml')}</option>
            </select>
          </label>
        )}
        {tool(false, Maximize, 'gis.fitFarm', onFitFarm, false)}
      </div>

      {hasTrackers && (
        <label className="map-trackers-toggle">
          <input type="checkbox" checked={trackersVisible} onChange={(e) => onToggleTrackers(e.target.checked)} />
          {t(locale, 'map.trackers.toggle')}
        </label>
      )}

      <div className="map-toolbar-group">
        {tool(showLayers, Layers, 'gis.toggleLayers', onToggleLayers)}
        {tool(showHydraulics, Droplets, 'gis.hydraulics.toggle', onToggleHydraulics)}
        {tool(showWaterNetwork, Network, 'gis.waterNet.toggle', onToggleWaterNetwork)}
        {tool(showTerrain, Mountain, 'gis.terrain.toggle', onToggleTerrain)}
        {tool(showSatellite, Satellite, 'gis.sat.toggle', onToggleSatellite)}
        {tool(showTwin, Boxes, 'gis.twin.toggle', onToggleTwin)}
      </div>

      <MapSearchBar
        locale={locale}
        query={searchQuery}
        results={searchResults}
        searching={searching}
        hasSearched={hasSearched}
        onQueryChange={onSearchQueryChange}
        onSubmit={onSearchSubmit}
        onSelect={onSelectSearch}
        onClear={onClearSearch}
      />
    </div>
  )
}
