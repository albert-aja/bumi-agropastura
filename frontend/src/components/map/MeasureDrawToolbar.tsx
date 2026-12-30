import { t, type Locale } from '../../i18n'
import { PenLine, Ruler } from 'lucide-react'
import { PanelHead } from './panelUi'
import type { MeasureResult } from '../../types/api'
import {
  ASSET_CATEGORIES,
  estimateAreaM2,
  estimateDistanceM,
  formatArea,
  formatDistance,
  type DrawGeomType,
  type MapToolMode,
} from './mapGeometry'

interface MeasureDrawToolbarProps {
  locale: Locale
  mode: Exclude<MapToolMode, 'inspect'>
  vertices: [number, number][]
  canManage: boolean
  measuring: boolean
  measureResult: MeasureResult | null
  drawGeomType: DrawGeomType
  drawTarget: 'new_asset' | 'edit_selected'
  editTargetLabel: string | null
  assetCode: string
  assetName: string
  assetCategory: string
  changeReason: string
  saving: boolean
  error: string
  notice: string
  onUndo: () => void
  onClear: () => void
  onRunPostGisMeasure: () => void
  onChangeGeomType: (gt: DrawGeomType) => void
  onChangeDrawTarget: (target: 'new_asset' | 'edit_selected') => void
  onAssetCodeChange: (v: string) => void
  onAssetNameChange: (v: string) => void
  onAssetCategoryChange: (v: string) => void
  onChangeReasonChange: (v: string) => void
  onSave: () => void
  onCancel: () => void
}

export default function MeasureDrawToolbar(props: MeasureDrawToolbarProps) {
  const { locale, mode, vertices, canManage, measuring, measureResult, drawGeomType, drawTarget } = props
  const isMeasure = mode === 'measure-distance' || mode === 'measure-area'
  const effectiveGeom: DrawGeomType =
    mode === 'measure-distance' ? 'LineString' : mode === 'measure-area' ? 'Polygon' : drawGeomType
  const minVerts = effectiveGeom === 'Point' ? 1 : effectiveGeom === 'LineString' ? 2 : 3
  const hasEnough = vertices.length >= minVerts

  const title =
    mode === 'measure-distance'
      ? t(locale, 'gis.tool.measureDistance')
      : mode === 'measure-area'
      ? t(locale, 'gis.tool.measureArea')
      : drawTarget === 'edit_selected'
      ? t(locale, 'gis.tool.drawEdit', { label: props.editTargetLabel ?? '' })
      : t(locale, 'gis.tool.drawNew')

  const hintKey =
    effectiveGeom === 'Point'
      ? 'gis.tool.clickHint.point'
      : effectiveGeom === 'LineString'
      ? 'gis.tool.clickHint.line'
      : 'gis.tool.clickHint.poly'

  const previewDist = effectiveGeom === 'LineString' && vertices.length >= 2 ? estimateDistanceM(vertices) : null
  const previewArea = effectiveGeom === 'Polygon' && vertices.length >= 3 ? estimateAreaM2(vertices) : null

  return (
    <div className="map-drawer-card">
      <PanelHead icon={isMeasure ? Ruler : PenLine} title={title} locale={locale} onClose={props.onCancel} />

      <p className="muted [margin:4px_0_8px] text-[0.75rem]">{t(locale, hintKey)}</p>

      {mode === 'draw' && canManage && (
        <div className="map-form-grid">
          {props.editTargetLabel && (
            <div className="map-basemap-row">
              <button
                type="button"
                className={`map-chip${drawTarget === 'new_asset' ? ' on' : ''}`}
                onClick={() => props.onChangeDrawTarget('new_asset')}
              >
                {t(locale, 'gis.tool.targetNewAsset')}
              </button>
              <button
                type="button"
                className={`map-chip${drawTarget === 'edit_selected' ? ' on' : ''}`}
                onClick={() => props.onChangeDrawTarget('edit_selected')}
              >
                {t(locale, 'gis.tool.targetEditSelected')}
              </button>
            </div>
          )}
          <label>
            {t(locale, 'gis.tool.geomType')}
            <select value={drawGeomType} onChange={(e) => props.onChangeGeomType(e.target.value as DrawGeomType)}>
              {(['Point', 'LineString', 'Polygon'] as DrawGeomType[]).map((gt) => (
                <option key={gt} value={gt}>{t(locale, `gis.tool.geom.${gt}`)}</option>
              ))}
            </select>
          </label>
        </div>
      )}

      <div className="map-vertex-bar">
        <span className="muted">{t(locale, 'gis.tool.vertices', { count: vertices.length })}</span>
        <div className="map-basemap-row">
          <button type="button" className="map-btn" disabled={vertices.length === 0} onClick={props.onUndo}>
            {t(locale, 'gis.tool.undo')}
          </button>
          <button type="button" className="map-btn" disabled={vertices.length === 0} onClick={props.onClear}>
            {t(locale, 'common.clear')}
          </button>
        </div>
      </div>

      {(previewDist !== null || previewArea !== null) && (
        <div className="metric mt-[8px]">
          <div className="muted text-[0.75rem]">{t(locale, 'gis.tool.previewMetric')}</div>
          <strong>
            {previewDist !== null ? formatDistance(previewDist, locale) : formatArea(previewArea, locale)}
          </strong>
        </div>
      )}

      {measureResult && (
        <div className="metric mt-[8px] [background:var(--c-brandSoft)]">
          <div className="muted text-[0.75rem]">
            {t(locale, 'gis.tool.postgisMetric')} · {t(locale, 'gis.tool.calcMethod', { method: measureResult.method })}
            {measureResult.calcSrid ? ` (EPSG:${measureResult.calcSrid})` : ''}
          </div>
          {measureResult.areaM2 !== null && <div><strong>{formatArea(measureResult.areaM2, locale)}</strong></div>}
          {measureResult.perimeterM !== null && (
            <div className="muted">{t(locale, 'gis.inspector.perimeter')}: {formatDistance(measureResult.perimeterM, locale)}</div>
          )}
          {measureResult.lengthM !== null && <div><strong>{formatDistance(measureResult.lengthM, locale)}</strong></div>}
        </div>
      )}

      {isMeasure && (
        <button
          type="button"
          className="primary w-[100%] mt-[10px]"
          disabled={!hasEnough || measuring}
          onClick={props.onRunPostGisMeasure}
        >
          {measuring ? t(locale, 'gis.tool.measuring') : t(locale, 'gis.tool.verifyPostgis')}
        </button>
      )}

      {mode === 'draw' && canManage && (
        <div className="map-form-grid mt-[10px]">
          {drawTarget === 'new_asset' && (
            <>
              <label>
                {t(locale, 'gis.tool.assetCode')}
                <input value={props.assetCode} onChange={(e) => props.onAssetCodeChange(e.target.value)} placeholder="WH-01" />
              </label>
              <label>
                {t(locale, 'gis.tool.assetName')}
                <input value={props.assetName} onChange={(e) => props.onAssetNameChange(e.target.value)} placeholder="North Warehouse" />
              </label>
              <label>
                {t(locale, 'gis.tool.assetCategory')}
                <select value={props.assetCategory} onChange={(e) => props.onAssetCategoryChange(e.target.value)}>
                  {ASSET_CATEGORIES.map((c) => (
                    <option key={c} value={c}>{t(locale, `gis.category.${c}`)}</option>
                  ))}
                </select>
              </label>
            </>
          )}
          <label>
            {t(locale, 'gis.tool.changeReason')} ({t(locale, 'common.optional')})
            <input value={props.changeReason} onChange={(e) => props.onChangeReasonChange(e.target.value)} />
          </label>
          <button
            type="button"
            className="primary"
            disabled={props.saving || !hasEnough}
            onClick={props.onSave}
          >
            {props.saving
              ? t(locale, 'common.saving')
              : drawTarget === 'edit_selected'
              ? t(locale, 'gis.tool.saveVersion')
              : t(locale, 'gis.tool.saveAsset')}
          </button>
        </div>
      )}

      {props.error && <div className="error">{props.error}</div>}
      {props.notice && <div className="map-notice">{props.notice}</div>}
    </div>
  )
}
