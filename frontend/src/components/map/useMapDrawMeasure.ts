import { useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import type { MeasureResult } from '../../types/api'
import {
  buildDraftGeometry,
  type DrawGeomType,
  type MapToolMode,
  type SelectedFeatureRef,
} from './mapGeometry'

interface UseMapDrawMeasureParams {
  farmId: string
  locale: Locale
  selected: SelectedFeatureRef | null
  onSaved: () => void
}

export function useMapDrawMeasure({ farmId, locale, selected, onSaved }: UseMapDrawMeasureParams) {
  const [mode, setMode] = useState<MapToolMode>('inspect')
  const [vertices, setVertices] = useState<[number, number][]>([])
  const [measureResult, setMeasureResult] = useState<MeasureResult | null>(null)
  const [measuring, setMeasuring] = useState(false)

  const [drawGeomType, setDrawGeomType] = useState<DrawGeomType>('Polygon')
  const [drawTarget, setDrawTarget] = useState<'new_asset' | 'edit_selected'>('new_asset')
  const [assetCode, setAssetCode] = useState('')
  const [assetName, setAssetName] = useState('')
  const [assetCatInput, setAssetCatInput] = useState('warehouse')
  const [changeReason, setChangeReason] = useState('')
  const [saving, setSaving] = useState(false)
  const [toolErr, setToolErr] = useState('')
  const [toolNotice, setToolNotice] = useState('')

  const handleModeChange = (next: MapToolMode) => {
    setMode(next)
    setVertices([])
    setMeasureResult(null)
    setToolErr('')
    setToolNotice('')
    if (next !== 'draw') setDrawTarget('new_asset')
  }

  const handleRunMeasure = async () => {
    const gt: DrawGeomType = mode === 'measure-distance' ? 'LineString' : 'Polygon'
    const geom = buildDraftGeometry(gt, vertices)
    if (!geom || !farmId) {
      setToolErr(t(locale, 'gis.tool.needVertices'))
      return
    }
    setMeasuring(true)
    setToolErr('')
    try {
      setMeasureResult(await api.gisMeasure(farmId, { geometry: geom, sourceSrid: 4326 }))
    } catch (e) {
      setToolErr(e instanceof Error ? e.message : String(e))
    } finally {
      setMeasuring(false)
    }
  }

  const handleSaveDraw = async () => {
    const geom = buildDraftGeometry(drawGeomType, vertices)
    if (!geom || !farmId) {
      setToolErr(t(locale, 'gis.tool.needVertices'))
      return
    }
    setSaving(true)
    setToolErr('')
    setToolNotice('')
    try {
      if (drawTarget === 'edit_selected' && selected) {
        await api.gisAddFeatureVersion(farmId, selected.subjectType, selected.subjectId, {
          geometry: geom,
          sourceSrid: 4326,
          sourceType: 'manual_draw',
          changeReason: changeReason.trim() || undefined,
        })
        setToolNotice(t(locale, 'gis.tool.savedVersion'))
      } else {
        if (!assetCode.trim() || !assetName.trim()) {
          setToolErr(t(locale, 'gis.tool.needCodeName'))
          setSaving(false)
          return
        }
        await api.gisCreateAsset(farmId, {
          assetCategory: assetCatInput,
          code: assetCode.trim(),
          name: assetName.trim(),
          geometry: geom,
          sourceSrid: 4326,
          sourceType: 'manual_draw',
        })
        setAssetCode('')
        setAssetName('')
        setToolNotice(t(locale, 'gis.tool.savedAsset'))
      }
      setVertices([])
      setChangeReason('')
      onSaved()
    } catch (e) {
      setToolErr(e instanceof Error ? e.message : String(e))
    } finally {
      setSaving(false)
    }
  }

  const handleEditGeometry = (gtHint: string) => {
    const mapped: DrawGeomType =
      gtHint.includes('Point') ? 'Point' : gtHint.includes('Line') ? 'LineString' : 'Polygon'
    setDrawGeomType(mapped)
    setDrawTarget('edit_selected')
    setVertices([])
    setToolErr('')
    setToolNotice('')
    setMode('draw')
  }

  const resetOnFarmChange = () => {
    setVertices([])
    setMeasureResult(null)
    setMode('inspect')
  }

  return {
    mode,
    vertices,
    setVertices,
    measureResult,
    setMeasureResult,
    measuring,
    drawGeomType,
    setDrawGeomType,
    drawTarget,
    setDrawTarget,
    assetCode,
    setAssetCode,
    assetName,
    setAssetName,
    assetCatInput,
    setAssetCatInput,
    changeReason,
    setChangeReason,
    saving,
    toolErr,
    toolNotice,
    handleModeChange,
    handleRunMeasure,
    handleSaveDraw,
    handleEditGeometry,
    resetOnFarmChange,
  }
}
