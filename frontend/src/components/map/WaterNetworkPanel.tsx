import { useMemo, useRef, useState } from 'react'
import {
  AlertTriangle,
  CheckCircle2,
  CircleDot,
  Droplets,
  Link2,
  MapPin,
  Move,
  Pencil,
  Plus,
  Spline,
  Trash2,
  Unlink,
} from 'lucide-react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { SegmentedTabs, useConfirm } from '../ui'
import { PanelHead, StatTile } from './panelUi'
import type { MapToolMode } from './mapGeometry'
import {
  formatMetric,
  isInUseRetireError,
  unplacedWaterAssets,
} from './waterNetworkGeoJson'
import type {
  WaterNetwork,
  WaterNetworkEdge,
  WaterNetworkNode,
  WaterNetworkValidation,
  WaterSource,
  ZoneSummary,
} from '../../types/api'

export interface WaterNetworkSelection {
  kind: 'source' | 'node' | 'edge'
  id: string
}

interface WaterNetworkPanelProps {
  locale: Locale
  farmId: string
  canEdit: boolean
  network: WaterNetwork | null
  zones: ZoneSummary[]
  loading: boolean
  mode: MapToolMode
  selected: WaterNetworkSelection | null
  pendingCoord: [number, number] | null
  draftCoords: [number, number][]
  movingNodeId: string | null
  onClose: () => void
  onSelect: (sel: WaterNetworkSelection | null) => void
  onModeChange: (mode: MapToolMode) => void
  onStartMoveNode: (nodeId: string) => void
  onClearPending: () => void
  onUndoVertex: () => void
  onClearVertices: () => void
  onFocusCoord: (lon: number, lat: number) => void
  onFocusZone: (zoneId: string) => void
  onMutated: () => void
}

const SOURCE_TYPES = [
  'river_intake', 'reservoir', 'borehole', 'well', 'pond',
  'canal_intake', 'rainwater_tank', 'municipal', 'other',
] as const

const NODE_KINDS = [
  'water_source', 'reservoir', 'storage', 'pump', 'manifold',
  'junction', 'outlet', 'zone_intake', 'drainage_outfall',
] as const

const EDGE_KINDS = [
  'intake_pipe', 'main_line', 'sub_main', 'canal',
  'lateral_line', 'distribution', 'drainage_channel', 'gravity_feed',
] as const

function newIdemKey(prefix: string): string {
  const rand = typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
    ? crypto.randomUUID()
    : `${Date.now()}-${Math.random().toString(16).slice(2)}`
  return `${prefix}-${rand}`
}

export default function WaterNetworkPanel(props: WaterNetworkPanelProps) {
  const {
    locale, farmId, canEdit, network, zones, loading, mode, selected,
    pendingCoord, draftCoords, movingNodeId,
  } = props
  const [confirm, dialog] = useConfirm(locale)

  const [tab, setTab] = useState<'network' | 'unplaced' | 'validate'>('network')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [inUseTarget, setInUseTarget] = useState<WaterNetworkSelection | null>(null)
  const [validation, setValidation] = useState<WaterNetworkValidation | null>(null)
  const [validating, setValidating] = useState(false)

  // Stable per-entry Idempotency-Key held until save succeeds or form resets
  const idemRef = useRef<string>(newIdemKey('wn'))
  const resetKey = () => { idemRef.current = newIdemKey('wn') }

  // Create source/node/edge form state
  const [code, setCode] = useState('')
  const [name, setName] = useState('')
  const [sourceType, setSourceType] = useState<string>('borehole')
  const [nodeKind, setNodeKind] = useState<string>('pump')
  const [edgeKind, setEdgeKind] = useState<string>('main_line')
  const [fromNodeId, setFromNodeId] = useState('')
  const [toNodeId, setToNodeId] = useState('')
  const [flowLMin, setFlowLMin] = useState('')
  const [diameterMm, setDiameterMm] = useState('')
  const [elevationM, setElevationM] = useState('')
  const [createLine, setCreateLine] = useState(false)
  const [allocShare, setAllocShare] = useState('1')

  // Inline edit state for selected item
  const [editing, setEditing] = useState(false)
  const [editCode, setEditCode] = useState('')
  const [editName, setEditName] = useState('')
  const [editFlow, setEditFlow] = useState('')
  const [editDiameter, setEditDiameter] = useState('')

  // Searchable zone linker for irrigation-line edges
  const [zoneQuery, setZoneQuery] = useState('')
  const [linkZoneId, setLinkZoneId] = useState('')
  const [linkShare, setLinkShare] = useState('1')

  const unplaced = useMemo(() => unplacedWaterAssets(network), [network])
  const filteredZones = useMemo(() => {
    const q = zoneQuery.trim().toLowerCase()
    if (!q) return zones
    return zones.filter((z) => z.code.toLowerCase().includes(q) || z.name.toLowerCase().includes(q))
  }, [zones, zoneQuery])

  const selectedSource: WaterSource | null = selected?.kind === 'source'
    ? (network?.waterSources.find((s) => s.id === selected.id) ?? null)
    : null
  const selectedNode: WaterNetworkNode | null = selected?.kind === 'node'
    ? (network?.nodes.find((n) => n.id === selected.id) ?? null)
    : null
  const selectedEdge: WaterNetworkEdge | null = selected?.kind === 'edge'
    ? (network?.edges.find((e) => e.id === selected.id) ?? null)
    : null
  const movingNode = movingNodeId ? (network?.nodes.find((n) => n.id === movingNodeId) ?? null) : null

  const statusLabel = (s: string) => t(locale, `gis.waterNet.status.${s}`)

  const clearFeedback = () => { setError(''); setNotice(''); setInUseTarget(null) }

  const startEdit = () => {
    clearFeedback()
    resetKey()
    if (selectedSource) {
      setEditCode(selectedSource.code)
      setEditName(selectedSource.name)
      setEditFlow(selectedSource.reliableFlowLMin !== null ? String(selectedSource.reliableFlowLMin) : '')
      setEditing(true)
    } else if (selectedNode) {
      setEditCode(selectedNode.code)
      setEditName(selectedNode.name)
      setEditFlow(selectedNode.ratedFlowLMin !== null ? String(selectedNode.ratedFlowLMin) : '')
      setEditing(true)
    } else if (selectedEdge) {
      setEditCode(selectedEdge.code)
      setEditName(selectedEdge.name)
      setEditFlow(selectedEdge.ratedFlowLMin !== null ? String(selectedEdge.ratedFlowLMin) : '')
      setEditDiameter(selectedEdge.diameterMm !== null ? String(selectedEdge.diameterMm) : '')
      setEditing(true)
    }
  }

  const handleCreateSource = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!code.trim() || !name.trim()) return
    setBusy(true); clearFeedback()
    try {
      const created = await api.createWaterNetworkSource(farmId, {
        code: code.trim(),
        name: name.trim(),
        sourceType,
        reliableFlowLMin: flowLMin.trim() ? Number(flowLMin) : null,
        geometry: pendingCoord ? { type: 'Point', coordinates: pendingCoord } : null,
      }, idemRef.current)
      resetKey()
      setCode(''); setName(''); setFlowLMin('')
      props.onClearPending()
      props.onModeChange('inspect')
      props.onSelect({ kind: 'source', id: created.id })
      setNotice(t(locale, 'gis.waterNet.saved'))
      props.onMutated()
    } catch (ex) {
      setError(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setBusy(false)
    }
  }

  const handleCreateNode = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!code.trim() || !name.trim()) return
    setBusy(true); clearFeedback()
    try {
      const created = await api.createWaterNetworkNode(farmId, {
        nodeKind,
        code: code.trim(),
        name: name.trim(),
        elevationM: elevationM.trim() ? Number(elevationM) : null,
        ratedFlowLMin: flowLMin.trim() ? Number(flowLMin) : null,
        geometry: pendingCoord ? { type: 'Point', coordinates: pendingCoord } : null,
      }, idemRef.current)
      resetKey()
      setCode(''); setName(''); setFlowLMin(''); setElevationM('')
      props.onClearPending()
      props.onModeChange('inspect')
      props.onSelect({ kind: 'node', id: created.id })
      setNotice(t(locale, 'gis.waterNet.saved'))
      props.onMutated()
    } catch (ex) {
      setError(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setBusy(false)
    }
  }

  const handleCreateEdge = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!code.trim() || !name.trim() || !fromNodeId || !toNodeId) return
    setBusy(true); clearFeedback()
    try {
      const created = await api.createWaterNetworkEdge(farmId, {
        code: code.trim(),
        name: name.trim(),
        edgeKind,
        fromNodeId,
        toNodeId,
        createIrrigationLine: createLine,
        ratedFlowLMin: flowLMin.trim() ? Number(flowLMin) : null,
        diameterMm: diameterMm.trim() ? Number(diameterMm) : null,
        allocationFraction: allocShare.trim() ? Number(allocShare) : null,
        geometry: draftCoords.length >= 2 ? { type: 'LineString', coordinates: draftCoords } : null,
      }, idemRef.current)
      resetKey()
      setCode(''); setName(''); setFlowLMin(''); setDiameterMm(''); setCreateLine(false)
      props.onClearVertices()
      props.onModeChange('inspect')
      props.onSelect({ kind: 'edge', id: created.id })
      setNotice(t(locale, 'gis.waterNet.saved'))
      props.onMutated()
    } catch (ex) {
      setError(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setBusy(false)
    }
  }

  const handleSaveEdit = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!selected || !editCode.trim() || !editName.trim()) return
    setBusy(true); clearFeedback()
    try {
      if (selectedSource) {
        await api.updateWaterNetworkSource(farmId, selectedSource.id, {
          code: editCode.trim(),
          name: editName.trim(),
          sourceType: selectedSource.sourceType,
          capacityM3: selectedSource.capacityM3,
          reliableFlowLMin: editFlow.trim() ? Number(editFlow) : null,
          status: selectedSource.status,
        }, idemRef.current)
      } else if (selectedNode) {
        await api.updateWaterNetworkNode(farmId, selectedNode.id, {
          nodeKind: selectedNode.nodeKind,
          code: editCode.trim(),
          name: editName.trim(),
          elevationM: selectedNode.elevationM,
          ratedFlowLMin: editFlow.trim() ? Number(editFlow) : null,
          status: selectedNode.status,
        }, idemRef.current)
      } else if (selectedEdge) {
        await api.updateWaterNetworkEdge(farmId, selectedEdge.id, {
          code: editCode.trim(),
          name: editName.trim(),
          edgeKind: selectedEdge.edgeKind,
          fromNodeId: selectedEdge.fromNodeId,
          toNodeId: selectedEdge.toNodeId,
          linkedIrrigationLineId: selectedEdge.linkedIrrigationLineId,
          diameterMm: editDiameter.trim() ? Number(editDiameter) : null,
          ratedFlowLMin: editFlow.trim() ? Number(editFlow) : null,
          allocationFraction: selectedEdge.allocationFraction,
          status: selectedEdge.status,
        }, idemRef.current)
      }
      resetKey()
      setEditing(false)
      setNotice(t(locale, 'gis.waterNet.saved'))
      props.onMutated()
    } catch (ex) {
      setError(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setBusy(false)
    }
  }

  const executeRetire = async (target: WaterNetworkSelection, itemCode: string) => {
    const ok = await confirm(t(locale, 'gis.waterNet.confirmRetireMsg', { code: itemCode }))
    if (!ok) return
    setBusy(true); clearFeedback()
    try {
      if (target.kind === 'source') await api.deleteWaterNetworkSource(farmId, target.id, true)
      else if (target.kind === 'node') await api.deleteWaterNetworkNode(farmId, target.id, true)
      else await api.deleteWaterNetworkEdge(farmId, target.id, true)
      setNotice(t(locale, 'gis.waterNet.retired'))
      setInUseTarget(null)
      props.onMutated()
    } catch (ex) {
      setError(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setBusy(false)
    }
  }

  const executeDelete = async (target: WaterNetworkSelection, itemCode: string) => {
    const ok = await confirm(t(locale, 'gis.waterNet.confirmDeleteMsg', { code: itemCode }))
    if (!ok) return
    setBusy(true); clearFeedback()
    try {
      if (target.kind === 'source') await api.deleteWaterNetworkSource(farmId, target.id, false)
      else if (target.kind === 'node') await api.deleteWaterNetworkNode(farmId, target.id, false)
      else await api.deleteWaterNetworkEdge(farmId, target.id, false)
      props.onSelect(null)
      setNotice(t(locale, 'gis.waterNet.deleted'))
      props.onMutated()
    } catch (ex) {
      if (isInUseRetireError(ex)) {
        setInUseTarget(target)
        setError(t(locale, 'gis.waterNet.inUseRetirePrompt'))
      } else {
        setError(ex instanceof Error ? ex.message : String(ex))
      }
    } finally {
      setBusy(false)
    }
  }

  const handleLinkZone = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!selectedEdge?.linkedIrrigationLineId || !linkZoneId) return
    setBusy(true); clearFeedback()
    try {
      await api.upsertWaterNetworkZoneLink(farmId, {
        zoneId: linkZoneId,
        irrigationLineId: selectedEdge.linkedIrrigationLineId,
        allocationFraction: Number(linkShare || '1'),
      }, newIdemKey('wn-zl'))
      setLinkZoneId(''); setZoneQuery('')
      setNotice(t(locale, 'gis.waterNet.saved'))
      props.onMutated()
    } catch (ex) {
      setError(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setBusy(false)
    }
  }

  const handleUnlinkZone = async (linkId: string) => {
    setBusy(true); clearFeedback()
    try {
      await api.deleteWaterNetworkZoneLink(farmId, linkId)
      setNotice(t(locale, 'gis.waterNet.saved'))
      props.onMutated()
    } catch (ex) {
      setError(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setBusy(false)
    }
  }

  const handleValidate = async () => {
    setValidating(true); clearFeedback()
    try {
      setValidation(await api.validateWaterNetwork(farmId))
      setTab('validate')
    } catch (ex) {
      setError(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setValidating(false)
    }
  }

  const selectedItemCode = selectedSource?.code ?? selectedNode?.code ?? selectedEdge?.code ?? ''
  const selectedLineLinks = selectedEdge?.linkedIrrigationLineId
    ? (network?.zoneLinks.filter((zl) => zl.irrigationLineId === selectedEdge.linkedIrrigationLineId) ?? [])
    : []

  const focusEntity = (entityType: string, entityId: string) => {
    if (entityType === 'node') {
      const n = network?.nodes.find((x) => x.id === entityId)
      props.onSelect({ kind: 'node', id: entityId })
      setTab('network')
      if (n && n.centroidLon !== null && n.centroidLat !== null) props.onFocusCoord(n.centroidLon, n.centroidLat)
    } else if (entityType === 'edge') {
      props.onSelect({ kind: 'edge', id: entityId })
      setTab('network')
    } else if (entityType === 'zone') {
      props.onFocusZone(entityId)
    }
  }

  return (
    <div className="map-drawer-card">
      <PanelHead icon={Droplets} title={t(locale, 'gis.waterNet.title')} locale={locale} onClose={props.onClose} />
      <p className="muted [margin:0_0_8px] text-[0.74rem]">{t(locale, 'gis.waterNet.advisoryNote')}</p>
      {!canEdit && <p className="muted [margin:0_0_8px] text-[0.74rem]">{t(locale, 'gis.waterNet.readOnlyHint')}</p>}

      <SegmentedTabs
        label={t(locale, 'gis.waterNet.title')}
        value={tab}
        onChange={setTab}
        tabs={[
          { id: 'network', label: t(locale, 'gis.waterNet.tabNetwork') },
          { id: 'unplaced', label: `${t(locale, 'gis.waterNet.tabUnplaced')} (${unplaced.length})` },
          { id: 'validate', label: t(locale, 'gis.waterNet.tabValidate') },
        ]}
      />

      {loading && <p className="muted">{t(locale, 'common.loading')}</p>}
      {error && <div className="error">{error}</div>}
      {inUseTarget && canEdit && (
        <button
          type="button"
          className="btn-secondary mt-[6px]"
          disabled={busy}
          onClick={() => { void executeRetire(inUseTarget, selectedItemCode) }}
        >
          {t(locale, 'gis.waterNet.retireInstead')}
        </button>
      )}
      {notice && <div className="map-notice">{notice}</div>}

      <div className="map-stat-grid mt-[8px]">
        <StatTile icon={Droplets} tone="water" label={t(locale, 'gis.waterNet.sources')} value={network ? network.waterSources.length : '—'} />
        <StatTile icon={CircleDot} label={t(locale, 'gis.waterNet.nodes')} value={network ? network.nodes.length : '—'} />
        <StatTile icon={Spline} label={t(locale, 'gis.waterNet.edges')} value={network ? network.edges.length : '—'} />
        <StatTile icon={Link2} label={t(locale, 'gis.waterNet.zoneLinks')} value={network ? network.zoneLinks.length : '—'} />
        <StatTile icon={MapPin} tone={unplaced.length ? 'warn' : undefined} label={t(locale, 'gis.waterNet.unplaced')} value={network ? unplaced.length : '—'} />
      </div>

      {canEdit && tab === 'network' && (
        <div className="flex flex-wrap gap-[6px] mt-[8px]">
          <button
            type="button"
            className={`map-tool${mode === 'wn-place-source' ? ' on' : ''}`}
            onClick={() => { clearFeedback(); resetKey(); props.onClearPending(); props.onModeChange(mode === 'wn-place-source' ? 'inspect' : 'wn-place-source') }}
          >
            <Plus size={14} aria-hidden /> {t(locale, 'gis.waterNet.mode.addSource')}
          </button>
          <button
            type="button"
            className={`map-tool${mode === 'wn-place-node' ? ' on' : ''}`}
            onClick={() => { clearFeedback(); resetKey(); props.onClearPending(); props.onModeChange(mode === 'wn-place-node' ? 'inspect' : 'wn-place-node') }}
          >
            <Plus size={14} aria-hidden /> {t(locale, 'gis.waterNet.mode.addNode')}
          </button>
          <button
            type="button"
            className={`map-tool${mode === 'wn-draw-edge' ? ' on' : ''}`}
            onClick={() => { clearFeedback(); resetKey(); props.onClearVertices(); props.onModeChange(mode === 'wn-draw-edge' ? 'inspect' : 'wn-draw-edge') }}
          >
            <Spline size={14} aria-hidden /> {t(locale, 'gis.waterNet.mode.drawEdge')}
          </button>
        </div>
      )}

      {canEdit && mode === 'wn-move-node' && movingNode && (
        <div className="map-notice mt-[8px]">
          {t(locale, 'gis.waterNet.mode.hintMove', { code: movingNode.code })}
          {' '}
          <button type="button" className="btn-link" onClick={() => props.onModeChange('inspect')}>
            {t(locale, 'gis.waterNet.cancel')}
          </button>
        </div>
      )}

      {canEdit && mode === 'wn-place-source' && (
        <form onSubmit={handleCreateSource} className="map-form-grid mt-[8px]">
          <p className="muted [grid-column:1/-1] text-[0.74rem]">{t(locale, 'gis.waterNet.mode.hintSource')}</p>
          <label>{t(locale, 'gis.waterNet.code')}<input value={code} onChange={(e) => setCode(e.target.value)} required /></label>
          <label>{t(locale, 'gis.waterNet.name')}<input value={name} onChange={(e) => setName(e.target.value)} required /></label>
          <label>{t(locale, 'gis.waterNet.sourceType')}
            <select value={sourceType} onChange={(e) => setSourceType(e.target.value)}>
              {SOURCE_TYPES.map((st) => <option key={st} value={st}>{st}</option>)}
            </select>
          </label>
          <label>{t(locale, 'gis.waterNet.reliableFlowLMin')}<input type="number" step="0.01" value={flowLMin} onChange={(e) => setFlowLMin(e.target.value)} /></label>
          <div className="muted [grid-column:1/-1] text-[0.72rem]">
            {t(locale, 'gis.waterNet.coords')}: {pendingCoord ? `${pendingCoord[1].toFixed(5)}, ${pendingCoord[0].toFixed(5)}` : '—'}
          </div>
          <div className="[grid-column:1/-1] flex gap-[6px]">
            <button type="submit" disabled={busy}>{busy ? t(locale, 'gis.waterNet.saving') : t(locale, 'gis.waterNet.save')}</button>
            <button type="button" className="btn-secondary" onClick={() => props.onModeChange('inspect')}>{t(locale, 'gis.waterNet.cancel')}</button>
          </div>
        </form>
      )}

      {canEdit && mode === 'wn-place-node' && (
        <form onSubmit={handleCreateNode} className="map-form-grid mt-[8px]">
          <p className="muted [grid-column:1/-1] text-[0.74rem]">{t(locale, 'gis.waterNet.mode.hintNode')}</p>
          <label>{t(locale, 'gis.waterNet.code')}<input value={code} onChange={(e) => setCode(e.target.value)} required /></label>
          <label>{t(locale, 'gis.waterNet.name')}<input value={name} onChange={(e) => setName(e.target.value)} required /></label>
          <label>{t(locale, 'gis.waterNet.kind')}
            <select value={nodeKind} onChange={(e) => setNodeKind(e.target.value)}>
              {NODE_KINDS.map((nk) => <option key={nk} value={nk}>{nk}</option>)}
            </select>
          </label>
          <label>{t(locale, 'gis.waterNet.elevationM')}<input type="number" step="0.1" value={elevationM} onChange={(e) => setElevationM(e.target.value)} /></label>
          {nodeKind === 'pump' && (
            <label>{t(locale, 'gis.waterNet.ratedFlowLMin')}<input type="number" step="0.01" value={flowLMin} onChange={(e) => setFlowLMin(e.target.value)} /></label>
          )}
          <div className="muted [grid-column:1/-1] text-[0.72rem]">
            {t(locale, 'gis.waterNet.coords')}: {pendingCoord ? `${pendingCoord[1].toFixed(5)}, ${pendingCoord[0].toFixed(5)}` : '—'}
          </div>
          <div className="[grid-column:1/-1] flex gap-[6px]">
            <button type="submit" disabled={busy}>{busy ? t(locale, 'gis.waterNet.saving') : t(locale, 'gis.waterNet.save')}</button>
            <button type="button" className="btn-secondary" onClick={() => props.onModeChange('inspect')}>{t(locale, 'gis.waterNet.cancel')}</button>
          </div>
        </form>
      )}

      {canEdit && mode === 'wn-draw-edge' && (
        <form onSubmit={handleCreateEdge} className="map-form-grid mt-[8px]">
          <p className="muted [grid-column:1/-1] text-[0.74rem]">{t(locale, 'gis.waterNet.mode.hintEdge')}</p>
          <label>{t(locale, 'gis.waterNet.code')}<input value={code} onChange={(e) => setCode(e.target.value)} required /></label>
          <label>{t(locale, 'gis.waterNet.name')}<input value={name} onChange={(e) => setName(e.target.value)} required /></label>
          <label>{t(locale, 'gis.waterNet.edgeKind')}
            <select value={edgeKind} onChange={(e) => setEdgeKind(e.target.value)}>
              {EDGE_KINDS.map((ek) => <option key={ek} value={ek}>{ek}</option>)}
            </select>
          </label>
          <label>{t(locale, 'gis.waterNet.fromNode')}
            <select value={fromNodeId} onChange={(e) => setFromNodeId(e.target.value)} required>
              <option value="">—</option>
              {(network?.nodes ?? []).map((n) => <option key={n.id} value={n.id}>{n.code} — {n.name}</option>)}
            </select>
          </label>
          <label>{t(locale, 'gis.waterNet.toNode')}
            <select value={toNodeId} onChange={(e) => setToNodeId(e.target.value)} required>
              <option value="">—</option>
              {(network?.nodes ?? []).map((n) => <option key={n.id} value={n.id}>{n.code} — {n.name}</option>)}
            </select>
          </label>
          <label>{t(locale, 'gis.waterNet.diameterMm')}<input type="number" step="0.1" value={diameterMm} onChange={(e) => setDiameterMm(e.target.value)} /></label>
          <label>{t(locale, 'gis.waterNet.ratedFlowLMin')}<input type="number" step="0.01" value={flowLMin} onChange={(e) => setFlowLMin(e.target.value)} /></label>
          <label className="flex items-center gap-[6px] [grid-column:1/-1]">
            <input type="checkbox" checked={createLine} onChange={(e) => setCreateLine(e.target.checked)} />
            {t(locale, 'gis.waterNet.createLine')}
          </label>
          {createLine && (
            <label>{t(locale, 'gis.waterNet.allocationShare')}<input type="number" min="0.01" max="1" step="0.01" value={allocShare} onChange={(e) => setAllocShare(e.target.value)} /></label>
          )}
          <div className="[grid-column:1/-1] flex items-center gap-[6px] text-[0.72rem]">
            <span className="muted">{t(locale, 'gis.waterNet.vertices', { count: draftCoords.length })}</span>
            <button type="button" className="btn-link" onClick={props.onUndoVertex}>{t(locale, 'gis.waterNet.undoVertex')}</button>
            <button type="button" className="btn-link" onClick={props.onClearVertices}>{t(locale, 'gis.waterNet.clearVertices')}</button>
          </div>
          <div className="[grid-column:1/-1] flex gap-[6px]">
            <button type="submit" disabled={busy}>{busy ? t(locale, 'gis.waterNet.saving') : t(locale, 'gis.waterNet.save')}</button>
            <button type="button" className="btn-secondary" onClick={() => props.onModeChange('inspect')}>{t(locale, 'gis.waterNet.cancel')}</button>
          </div>
        </form>
      )}

      {tab === 'network' && (
        <div className="mt-[10px] space-y-[8px]">
          {(selectedSource || selectedNode || selectedEdge) && (
            <section className="map-inspector-box">
              <div className="flex items-center justify-between gap-[6px]">
                <strong>{t(locale, 'gis.waterNet.inspector')}: {selectedItemCode}</strong>
                {canEdit && !editing && (
                  <div className="flex gap-[4px]">
                    {selectedNode && (
                      <button type="button" className="btn-link" onClick={() => props.onStartMoveNode(selectedNode.id)}>
                        <Move size={13} aria-hidden /> {t(locale, 'gis.waterNet.moveOnMap')}
                      </button>
                    )}
                    <button type="button" className="btn-link" onClick={startEdit}>
                      <Pencil size={13} aria-hidden /> {t(locale, 'gis.waterNet.edit')}
                    </button>
                    <button type="button" className="btn-link" disabled={busy} onClick={() => { if (selected) void executeRetire(selected, selectedItemCode) }}>
                      {t(locale, 'gis.waterNet.retire')}
                    </button>
                    <button type="button" className="btn-link" disabled={busy} onClick={() => { if (selected) void executeDelete(selected, selectedItemCode) }}>
                      <Trash2 size={13} aria-hidden /> {t(locale, 'gis.waterNet.delete')}
                    </button>
                  </div>
                )}
              </div>

              {editing && canEdit ? (
                <form onSubmit={handleSaveEdit} className="map-form-grid mt-[6px]">
                  <label>{t(locale, 'gis.waterNet.code')}<input value={editCode} onChange={(e) => setEditCode(e.target.value)} required /></label>
                  <label>{t(locale, 'gis.waterNet.name')}<input value={editName} onChange={(e) => setEditName(e.target.value)} required /></label>
                  <label>{t(locale, 'gis.waterNet.ratedFlowLMin')}<input type="number" step="0.01" value={editFlow} onChange={(e) => setEditFlow(e.target.value)} /></label>
                  {selectedEdge && (
                    <label>{t(locale, 'gis.waterNet.diameterMm')}<input type="number" step="0.1" value={editDiameter} onChange={(e) => setEditDiameter(e.target.value)} /></label>
                  )}
                  <div className="[grid-column:1/-1] flex gap-[6px]">
                    <button type="submit" disabled={busy}>{busy ? t(locale, 'gis.waterNet.saving') : t(locale, 'gis.waterNet.save')}</button>
                    <button type="button" className="btn-secondary" onClick={() => setEditing(false)}>{t(locale, 'gis.waterNet.cancel')}</button>
                  </div>
                </form>
              ) : (
                <dl className="map-kv mt-[6px]">
                  {selectedSource && (
                    <>
                      <dt>{t(locale, 'gis.waterNet.sourceType')}</dt><dd>{selectedSource.sourceType}</dd>
                      <dt>{t(locale, 'gis.waterNet.status')}</dt><dd>{statusLabel(selectedSource.status)}</dd>
                      <dt>{t(locale, 'gis.waterNet.capacityM3')}</dt><dd>{formatMetric(selectedSource.capacityM3, 1, 'm³')}</dd>
                      <dt>{t(locale, 'gis.waterNet.reliableFlowLMin')}</dt><dd>{formatMetric(selectedSource.reliableFlowLMin, 1, 'L/min')}</dd>
                    </>
                  )}
                  {selectedNode && (
                    <>
                      <dt>{t(locale, 'gis.waterNet.kind')}</dt><dd>{selectedNode.nodeKind}</dd>
                      <dt>{t(locale, 'gis.waterNet.status')}</dt><dd>{statusLabel(selectedNode.status)}</dd>
                      <dt>{t(locale, 'gis.waterNet.elevationM')}</dt><dd>{formatMetric(selectedNode.elevationM, 1, 'm')}</dd>
                      <dt>{t(locale, 'gis.waterNet.ratedFlowLMin')}</dt><dd>{formatMetric(selectedNode.ratedFlowLMin, 1, 'L/min')}</dd>
                      <dt>{t(locale, 'gis.waterNet.ratedPowerW')}</dt><dd>{formatMetric(selectedNode.ratedPowerW, 0, 'W')}</dd>
                      <dt>{t(locale, 'gis.waterNet.coords')}</dt>
                      <dd>{selectedNode.centroidLat !== null && selectedNode.centroidLon !== null
                        ? `${selectedNode.centroidLat.toFixed(5)}, ${selectedNode.centroidLon.toFixed(5)}`
                        : '—'}</dd>
                    </>
                  )}
                  {selectedEdge && (
                    <>
                      <dt>{t(locale, 'gis.waterNet.kind')}</dt><dd>{selectedEdge.edgeKind}</dd>
                      <dt>{t(locale, 'gis.waterNet.status')}</dt><dd>{statusLabel(selectedEdge.status)}</dd>
                      <dt>{t(locale, 'gis.waterNet.lengthM')}</dt><dd>{formatMetric(selectedEdge.lengthM, 1, 'm')}</dd>
                      <dt>{t(locale, 'gis.waterNet.diameterMm')}</dt><dd>{formatMetric(selectedEdge.diameterMm, 1, 'mm')}</dd>
                      <dt>{t(locale, 'gis.waterNet.ratedFlowLMin')}</dt><dd>{formatMetric(selectedEdge.ratedFlowLMin ?? selectedEdge.lineFlowRateLMin, 1, 'L/min')}</dd>
                      <dt>{t(locale, 'gis.waterNet.nominalPressureKpa')}</dt><dd>{formatMetric(selectedEdge.nominalPressureKpa, 1, 'kPa')}</dd>
                    </>
                  )}
                </dl>
              )}

              {selectedEdge?.linkedIrrigationLineId && (
                <div className="mt-[8px]">
                  <strong className="text-[0.78rem]">{t(locale, 'gis.waterNet.zoneLinks')}</strong>
                  {selectedLineLinks.length === 0 ? (
                    <p className="muted text-[0.74rem]">{t(locale, 'gis.waterNet.noLinkedZones')}</p>
                  ) : (
                    <ul className="mt-[4px] space-y-[4px]">
                      {selectedLineLinks.map((zl) => (
                        <li key={zl.id} className="flex items-center justify-between text-[0.76rem]">
                          <span>{zl.zoneCode} — {zl.zoneName} ({zl.allocationFraction})</span>
                          {canEdit && (
                            <button type="button" className="btn-link" disabled={busy} onClick={() => { void handleUnlinkZone(zl.id) }}>
                              <Unlink size={12} aria-hidden /> {t(locale, 'gis.waterNet.unlinkZone')}
                            </button>
                          )}
                        </li>
                      ))}
                    </ul>
                  )}
                  {canEdit && (
                    <form onSubmit={handleLinkZone} className="map-form-grid mt-[6px]">
                      <label>{t(locale, 'gis.waterNet.filterZones')}
                        <input value={zoneQuery} onChange={(e) => setZoneQuery(e.target.value)} />
                      </label>
                      <label>{t(locale, 'gis.waterNet.selectZone')}
                        <select value={linkZoneId} onChange={(e) => setLinkZoneId(e.target.value)} required>
                          <option value="">—</option>
                          {filteredZones.map((z) => <option key={z.id} value={z.id}>{z.code} — {z.name}</option>)}
                        </select>
                      </label>
                      <label>{t(locale, 'gis.waterNet.allocationShare')}
                        <input type="number" min="0.01" max="1" step="0.01" value={linkShare} onChange={(e) => setLinkShare(e.target.value)} />
                      </label>
                      <button type="submit" disabled={busy}>{t(locale, 'gis.waterNet.linkZone')}</button>
                    </form>
                  )}
                </div>
              )}
            </section>
          )}

          <div>
            <strong className="text-[0.78rem]">{t(locale, 'gis.waterNet.nodes')}</strong>
            {(!network || network.nodes.length === 0) ? (
              <p className="muted text-[0.74rem]">{t(locale, 'gis.waterNet.noNodes')}</p>
            ) : (
              <ul className="mt-[4px] space-y-[3px]">
                {network.nodes.map((n) => (
                  <li key={n.id} className="flex items-center justify-between gap-[6px] text-[0.76rem]">
                    <button
                      type="button"
                      className="btn-link text-left"
                      onClick={() => {
                        setEditing(false)
                        props.onSelect({ kind: 'node', id: n.id })
                        if (n.centroidLon !== null && n.centroidLat !== null) props.onFocusCoord(n.centroidLon, n.centroidLat)
                      }}
                    >
                      {n.code} · {n.nodeKind} ({statusLabel(n.status)})
                    </button>
                    <span className="muted">{formatMetric(n.ratedFlowLMin, 0, 'L/min')}</span>
                  </li>
                ))}
              </ul>
            )}
          </div>

          <div>
            <strong className="text-[0.78rem]">{t(locale, 'gis.waterNet.edges')}</strong>
            {(!network || network.edges.length === 0) ? (
              <p className="muted text-[0.74rem]">{t(locale, 'gis.waterNet.noEdges')}</p>
            ) : (
              <ul className="mt-[4px] space-y-[3px]">
                {network.edges.map((e) => (
                  <li key={e.id} className="flex items-center justify-between gap-[6px] text-[0.76rem]">
                    <button
                      type="button"
                      className="btn-link text-left"
                      onClick={() => { setEditing(false); props.onSelect({ kind: 'edge', id: e.id }) }}
                    >
                      {e.code} · {e.edgeKind} ({statusLabel(e.status)})
                    </button>
                    <span className="muted">{formatMetric(e.lengthM, 1, 'm')}</span>
                  </li>
                ))}
              </ul>
            )}
          </div>
        </div>
      )}

      {tab === 'unplaced' && (
        <div className="mt-[10px]">
          {unplaced.length === 0 ? (
            <p className="muted text-[0.76rem]">{t(locale, 'gis.waterNet.noUnplaced')}</p>
          ) : (
            <ul className="space-y-[6px]">
              {unplaced.map((item) => (
                <li key={`${item.kind}-${item.id}`} className="flex items-center justify-between gap-[6px] text-[0.78rem]">
                  <span>{item.code} — {item.name} <span className="muted">({item.subKind})</span></span>
                  {canEdit && item.kind === 'node' && (
                    <button type="button" className="btn-secondary" onClick={() => props.onStartMoveNode(item.id)}>
                      <MapPin size={13} aria-hidden /> {t(locale, 'gis.waterNet.placeOnMap')}
                    </button>
                  )}
                </li>
              ))}
            </ul>
          )}
        </div>
      )}

      {tab === 'validate' && (
        <div className="mt-[10px] space-y-[8px]">
          <button type="button" disabled={validating} onClick={() => { void handleValidate() }}>
            {validating ? t(locale, 'gis.waterNet.validating') : t(locale, 'gis.waterNet.validateAction')}
          </button>
          {validation && (
            validation.issues.length === 0 ? (
              <div className="map-notice flex items-center gap-[6px]">
                <CheckCircle2 size={15} aria-hidden /> {t(locale, 'gis.waterNet.noIssues')}
              </div>
            ) : (
              <ul className="space-y-[6px]">
                {validation.issues.map((issue, idx) => (
                  <li key={`${issue.code}-${issue.entityId}-${idx}`} className="text-[0.76rem] flex items-start justify-between gap-[6px]">
                    <div className="flex items-start gap-[6px]">
                      <AlertTriangle size={14} aria-hidden />
                      <span>
                        <strong>{t(locale, `gis.waterNet.issue.${issue.code}`)}</strong>: {issue.message}
                      </span>
                    </div>
                    <div className="flex gap-[4px] shrink-0">
                      <button type="button" className="btn-link" onClick={() => focusEntity(issue.entityType, issue.entityId)}>
                        {t(locale, 'gis.waterNet.focus')}
                      </button>
                      {canEdit && issue.code === 'UNPLACED_ASSET' && issue.entityType === 'node' && (
                        <button type="button" className="btn-link" onClick={() => props.onStartMoveNode(issue.entityId)}>
                          {t(locale, 'gis.waterNet.placeOnMap')}
                        </button>
                      )}
                    </div>
                  </li>
                ))}
              </ul>
            )
          )}
        </div>
      )}

      {dialog}
    </div>
  )
}
