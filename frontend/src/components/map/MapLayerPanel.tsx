import { t, type Locale } from '../../i18n'
import type { SpatialLayer } from '../../types/api'
import { ASSET_CATEGORIES, BASEMAPS, layerStyleProps, type BasemapId } from './mapGeometry'

interface MapLayerPanelProps {
  locale: Locale
  layers: SpatialLayer[]
  visibility: Record<string, boolean>
  opacity: Record<string, number>
  basemap: BasemapId
  featureCounts: Record<string, number>
  assetCategory: string
  onToggleLayer: (code: string) => void
  onOpacityChange: (code: string, value: number) => void
  onBasemapChange: (basemap: BasemapId) => void
  onAssetCategoryChange: (category: string) => void
}

const LAYER_TO_COUNT_KEY: Record<string, string> = {
  farms: 'farm',
  blocks: 'block',
  zones: 'zone',
  assets: 'spatial_asset',
}

export default function MapLayerPanel({
  locale,
  layers,
  visibility,
  opacity,
  basemap,
  featureCounts,
  assetCategory,
  onToggleLayer,
  onOpacityChange,
  onBasemapChange,
  onAssetCategoryChange,
}: MapLayerPanelProps) {
  const grouped = new Map<string, SpatialLayer[]>()
  for (const l of [...layers].sort((a, b) => a.zOrder - b.zOrder)) {
    const arr = grouped.get(l.layerGroup) ?? []
    arr.push(l)
    grouped.set(l.layerGroup, arr)
  }

  return (
    <aside className="map-sidebar" aria-label={t(locale, 'gis.toggleLayers')}>
      <div className="map-panel-section">
        <div className="map-section-title">{t(locale, 'gis.basemap.label')}</div>
        <div className="segmented" role="group" aria-label={t(locale, 'gis.basemap.label')}>
          {BASEMAPS.map((bm) => (
            <button
              key={bm}
              type="button"
              aria-pressed={basemap === bm}
              className={basemap === bm ? 'on' : ''}
              onClick={() => onBasemapChange(bm)}
            >
              {t(locale, `gis.basemap.${bm}`)}
            </button>
          ))}
        </div>
      </div>

      <div className="map-panel-section">
        <div className="map-section-title">{t(locale, 'gis.layer.legend')}</div>
        {layers.length === 0 ? (
          <p className="muted">{t(locale, 'gis.layer.noLayers')}</p>
        ) : (
          Array.from(grouped.entries()).map(([group, groupLayers]) => (
            <div key={group} className="map-layer-group">
              <div className="map-group-label">{t(locale, `gis.group.${group}`)}</div>
              {groupLayers.map((layer) => {
                const vis = visibility[layer.code] ?? layer.defaultVisible
                const op = opacity[layer.code] ?? 1
                const st = layerStyleProps(layer)
                const countKey = LAYER_TO_COUNT_KEY[layer.code]
                const count = countKey ? featureCounts[countKey] : undefined
                const round = layer.code === 'assets'
                return (
                  <div key={layer.code} className="map-layer-item">
                    <label className="map-layer-row">
                      {/* data colours from the layer definition */}
                      <span
                        className={`legend-swatch ${round ? 'rounded-full' : 'rounded-[3px]'}`}
                        style={{
                          background: round ? st.circleColor : st.fillColor,
                          borderColor: round ? 'var(--c-card)' : st.lineColor,
                        }}
                      />
                      <span className="map-layer-name">{t(locale, layer.nameKey)}</span>
                      {count !== undefined && <span className="map-count-badge">{count}</span>}
                      <input
                        type="checkbox"
                        role="switch"
                        className="map-switch"
                        checked={vis}
                        onChange={() => onToggleLayer(layer.code)}
                      />
                    </label>
                    {vis && (
                      <div className="map-opacity-row">
                        <span>{t(locale, 'gis.layer.opacity')}</span>
                        <input
                          type="range"
                          min={0.1}
                          max={1}
                          step={0.05}
                          value={op}
                          aria-label={`${t(locale, layer.nameKey)} ${t(locale, 'gis.layer.opacity')}`}
                          onChange={(e) => onOpacityChange(layer.code, Number(e.target.value))}
                        />
                        <span className="map-opacity-value">{Math.round(op * 100)}%</span>
                      </div>
                    )}
                  </div>
                )
              })}
            </div>
          ))
        )}
      </div>

      <div className="map-panel-section">
        <label>
          <span className="map-section-title">{t(locale, 'gis.assetFilter')}</span>
          <select value={assetCategory} onChange={(e) => onAssetCategoryChange(e.target.value)}>
            <option value="">{t(locale, 'common.all')}</option>
            {ASSET_CATEGORIES.map((cat) => (
              <option key={cat} value={cat}>{t(locale, `gis.category.${cat}`)}</option>
            ))}
          </select>
        </label>
      </div>
    </aside>
  )
}
