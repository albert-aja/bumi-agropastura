import { useEffect, useRef, useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import {
  hectaresToM2,
  makeIdempotencyKey,
  setupErrorKey,
  sharesOk,
  TIME_ZONES,
  todayInTimeZone,
} from '../../lib/wizard'
import type { Farm, SetupOptions, WaterNetwork, ZoneSummary } from '../../types/api'
import { buildDraftGeometry } from '../map/mapGeometry'
import ImportWizardModal from '../map/ImportWizardModal'
import { Button, Notice } from '../ui'
import MapPicker from './MapPicker'

function formatSetupErr(locale: Locale, err: unknown): string {
  const key = setupErrorKey(err)
  return key ? t(locale, key) : (err instanceof Error ? err.message : String(err))
}

/** Tracks an idempotency key per distinct payload so a retry after a lost reply reuses the same key. */
function useSubmitKey() {
  const ref = useRef<{ sig: string; key: string } | null>(null)
  return {
    forPayload(payload: unknown): string {
      const sig = JSON.stringify(payload)
      if (!ref.current || ref.current.sig !== sig) {
        ref.current = { sig, key: makeIdempotencyKey() }
      }
      return ref.current.key
    },
    clear() {
      ref.current = null
    },
  }
}

export function FarmStep({ organizationId, locale, onCreated }: {
  organizationId: string
  locale: Locale
  onCreated: (farmId: string) => void
}) {
  const [code, setCode] = useState('')
  const [name, setName] = useState('')
  const [timezone, setTimezone] = useState<string>(TIME_ZONES[0])
  const [lat, setLat] = useState('')
  const [lon, setLon] = useState('')
  const [elevation, setElevation] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  const latNum = lat.trim() ? Number(lat) : undefined
  const lonNum = lon.trim() ? Number(lon) : undefined
  const elevNum = elevation.trim() ? Number(elevation) : undefined
  const coordsOk = (latNum === undefined) === (lonNum === undefined)
    && (latNum === undefined || (Number.isFinite(latNum) && latNum >= -90 && latNum <= 90))
    && (lonNum === undefined || (Number.isFinite(lonNum) && lonNum >= -180 && lonNum <= 180))
    && (elevNum === undefined || Number.isFinite(elevNum))
  const ready = code.trim().length > 0 && name.trim().length > 0 && coordsOk

  const mapPoint: [number, number][] = latNum !== undefined && lonNum !== undefined && Number.isFinite(latNum) && Number.isFinite(lonNum)
    ? [[lonNum, latNum]]
    : []

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!ready || busy) return
    setBusy(true)
    setError('')
    try {
      const res = await api.createFarm(organizationId, {
        code: code.trim(),
        name: name.trim(),
        timezone,
        latitude: latNum,
        longitude: lonNum,
        elevationM: elevNum,
      })
      onCreated(res.id)
    } catch (err) {
      setError(formatSetupErr(locale, err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <form className="space-y-4" onSubmit={(e) => void submit(e)}>
      <p className="muted m-0">{t(locale, 'wizard.help.farm')}</p>
      {error && <Notice tone="error">{error}</Notice>}
      <div className="grid gap-3 md:grid-cols-3">
        <label className="block space-y-1">
          <span>{t(locale, 'wizard.field.farmCode')}</span>
          <input value={code} maxLength={40} onChange={(e) => setCode(e.target.value)} />
        </label>
        <label className="block space-y-1">
          <span>{t(locale, 'wizard.field.name')}</span>
          <input value={name} maxLength={120} onChange={(e) => setName(e.target.value)} />
        </label>
        <label className="block space-y-1">
          <span>{t(locale, 'wizard.field.timezone')}</span>
          <select value={timezone} onChange={(e) => setTimezone(e.target.value)}>
            {TIME_ZONES.map((tz) => <option key={tz} value={tz}>{tz}</option>)}
          </select>
        </label>
        <label className="block space-y-1">
          <span>{t(locale, 'wizard.field.latitude')}</span>
          <input type="number" step="any" value={lat} onChange={(e) => setLat(e.target.value)} />
        </label>
        <label className="block space-y-1">
          <span>{t(locale, 'wizard.field.longitude')}</span>
          <input type="number" step="any" value={lon} onChange={(e) => setLon(e.target.value)} />
        </label>
        <label className="block space-y-1">
          <span>{t(locale, 'wizard.field.elevationM')}</span>
          <input type="number" step="any" value={elevation} onChange={(e) => setElevation(e.target.value)} />
        </label>
      </div>
      <MapPicker
        mode="point"
        center={null}
        value={mapPoint}
        locale={locale}
        onChange={(coords) => {
          if (coords.length === 0) { setLat(''); setLon('') }
          else { setLon(String(coords[0][0])); setLat(String(coords[0][1])) }
        }}
      />
      {!coordsOk && <Notice tone="warn">{t(locale, 'wizard.err.halfLocation')}</Notice>}
      <div className="flex justify-end">
        <Button type="submit" variant="primary" disabled={!ready || busy}>
          {busy ? t(locale, 'wizard.saving') : t(locale, 'wizard.saveFarm')}
        </Button>
      </div>
    </form>
  )
}

export function BlocksStep({ farmId, locale, options, onSaved, onNext }: {
  farmId: string
  locale: Locale
  options: SetupOptions
  onSaved: () => void
  onNext: () => void
}) {
  const [code, setCode] = useState('')
  const [name, setName] = useState('')
  const [areaHa, setAreaHa] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const key = useSubmitKey()

  const haNum = areaHa.trim() ? Number(areaHa) : undefined
  const ready = code.trim().length > 0 && name.trim().length > 0 && (haNum === undefined || (Number.isFinite(haNum) && haNum > 0))

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!ready || busy) return
    setBusy(true)
    setError('')
    setNotice('')
    const payload = {
      code: code.trim(),
      name: name.trim(),
      areaM2: haNum !== undefined ? hectaresToM2(haNum) : undefined,
    }
    try {
      await api.createBlock(farmId, payload, key.forPayload(payload))
      key.clear()
      setNotice(t(locale, 'wizard.added', { label: `${payload.code} ${payload.name}` }))
      setCode(''); setName(''); setAreaHa('')
      onSaved()
    } catch (err) {
      setError(formatSetupErr(locale, err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <form className="space-y-4" onSubmit={(e) => void submit(e)}>
      <p className="muted m-0">{t(locale, 'wizard.help.blocks')}</p>
      {error && <Notice tone="error">{error}</Notice>}
      {notice && <p className="m-0 rounded border border-emerald-600/30 bg-emerald-500/10 px-3 py-2 text-sm text-emerald-800 dark:text-emerald-200">{notice}</p>}
      <div className="grid gap-3 md:grid-cols-3">
        <label className="block space-y-1">
          <span>{t(locale, 'wizard.field.farmCode')}</span>
          <input value={code} maxLength={40} onChange={(e) => setCode(e.target.value)} />
        </label>
        <label className="block space-y-1">
          <span>{t(locale, 'wizard.field.name')}</span>
          <input value={name} maxLength={120} onChange={(e) => setName(e.target.value)} />
        </label>
        <label className="block space-y-1">
          <span>{t(locale, 'wizard.field.areaHaOptional')}</span>
          <input type="number" step="any" min="0" value={areaHa} onChange={(e) => setAreaHa(e.target.value)} />
        </label>
      </div>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <Button type="submit" variant="primary" disabled={!ready || busy}>
          {busy ? t(locale, 'wizard.saving') : t(locale, 'wizard.saveBlock')}
        </Button>
        <Button type="button" variant="secondary" onClick={onNext}>
          {options.blocks.length > 0 ? t(locale, 'wizard.nextZones') : t(locale, 'wizard.skipZones')}
        </Button>
      </div>
      {options.blocks.length > 0 && (
        <p className="muted m-0 text-sm">
          {t(locale, 'wizard.addedList', { items: options.blocks.map((b) => `${b.code} ${b.name}`).join(' · ') })}
        </p>
      )}
    </form>
  )
}

export function ZonesStep({ farm, locale, options, zones, onSaved, onNext }: {
  farm: Farm
  locale: Locale
  options: SetupOptions
  zones: ZoneSummary[]
  onSaved: () => void
  onNext: () => void
}) {
  const [code, setCode] = useState('')
  const [name, setName] = useState('')
  const [blockId, setBlockId] = useState('')
  const [soilId, setSoilId] = useState(options.soils[0]?.versionId ?? '')
  const [areaMode, setAreaMode] = useState<'area' | 'map'>('area')
  const [areaHa, setAreaHa] = useState('')
  const [coords, setCoords] = useState<[number, number][]>([])
  const [importOpen, setImportOpen] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const key = useSubmitKey()

  useEffect(() => {
    if (!soilId && options.soils.length > 0) setSoilId(options.soils[0].versionId)
  }, [options.soils, soilId])

  const haNum = areaHa.trim() ? Number(areaHa) : undefined
  const boundary = areaMode === 'map' && coords.length >= 3 ? buildDraftGeometry('Polygon', coords) : null
  const hasArea = areaMode === 'area'
    ? haNum !== undefined && Number.isFinite(haNum) && haNum > 0
    : boundary !== null
  const ready = code.trim().length > 0 && name.trim().length > 0 && soilId.length > 0 && hasArea
  const center: [number, number] | null = farm.longitude != null && farm.latitude != null
    ? [farm.longitude, farm.latitude] : null
  const zoneSoils = options.soils.map((s): [string, string] => [s.versionId, `${s.code} · ${s.name}`])

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!ready || busy) return
    setBusy(true)
    setError('')
    setNotice('')
    const payload = {
      code: code.trim(),
      name: name.trim(),
      blockId: blockId || undefined,
      soilProfileVersionId: soilId,
      areaM2: areaMode === 'area' && haNum !== undefined ? hectaresToM2(haNum) : undefined,
      boundary: areaMode === 'map' && boundary ? boundary : undefined,
    }
    try {
      await api.createZone(farm.id, payload, key.forPayload(payload))
      key.clear()
      setNotice(t(locale, 'wizard.added', { label: `${payload.code} ${payload.name}` }))
      setCode(''); setName(''); setAreaHa(''); setCoords([])
      onSaved()
    } catch (err) {
      setError(formatSetupErr(locale, err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="space-y-4">
      <form className="space-y-4" onSubmit={(e) => void submit(e)}>
        <p className="muted m-0">{t(locale, 'wizard.help.zones')}</p>
        <p className="muted m-0 text-xs">{t(locale, 'wizard.placeholderNote')}</p>
        {error && <Notice tone="error">{error}</Notice>}
        {notice && <p className="m-0 rounded border border-emerald-600/30 bg-emerald-500/10 px-3 py-2 text-sm text-emerald-800 dark:text-emerald-200">{notice}</p>}
        <div className="grid gap-3 md:grid-cols-2 lg:grid-cols-4">
          <label className="block space-y-1">
            <span>{t(locale, 'wizard.field.farmCode')}</span>
            <input value={code} maxLength={40} onChange={(e) => setCode(e.target.value)} />
          </label>
          <label className="block space-y-1">
            <span>{t(locale, 'wizard.field.name')}</span>
            <input value={name} maxLength={120} onChange={(e) => setName(e.target.value)} />
          </label>
          <label className="block space-y-1">
            <span>{t(locale, 'wizard.field.blockId')}</span>
            <select value={blockId} onChange={(e) => setBlockId(e.target.value)}>
              <option value="">{t(locale, 'wizard.none')}</option>
              {options.blocks.map((b) => <option key={b.id} value={b.id}>{b.code} · {b.name}</option>)}
            </select>
          </label>
          <label className="block space-y-1">
            <span>{t(locale, 'wizard.field.soilProfileVersionId')}</span>
            <select value={soilId} onChange={(e) => setSoilId(e.target.value)}>
              {options.soils.map((s) => <option key={s.versionId} value={s.versionId}>{s.code} · {s.name}</option>)}
            </select>
          </label>
        </div>
        <div className="flex flex-wrap gap-4 text-sm">
          <label className="flex items-center gap-2">
            <input type="radio" checked={areaMode === 'area'} onChange={() => setAreaMode('area')} />
            <span>{t(locale, 'wizard.zone.typeArea')}</span>
          </label>
          <label className="flex items-center gap-2">
            <input type="radio" checked={areaMode === 'map'} onChange={() => setAreaMode('map')} />
            <span>{t(locale, 'wizard.zone.drawBorder')}</span>
          </label>
        </div>
        {areaMode === 'area' ? (
          <label className="block max-w-xs space-y-1">
            <span>{t(locale, 'wizard.field.areaHa')}</span>
            <input type="number" step="any" min="0" value={areaHa} onChange={(e) => setAreaHa(e.target.value)} />
          </label>
        ) : (
          <MapPicker mode="polygon" center={center} value={coords} onChange={setCoords} locale={locale} />
        )}
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap gap-2">
            <Button type="submit" variant="primary" disabled={!ready || busy}>
              {busy ? t(locale, 'wizard.saving') : t(locale, 'wizard.saveZone')}
            </Button>
            <Button type="button" variant="secondary" onClick={() => setImportOpen(true)}>
              {t(locale, 'wizard.zone.importBtn')}
            </Button>
          </div>
          {zones.length > 0 && (
            <Button type="button" variant="secondary" onClick={onNext}>{t(locale, 'wizard.nextCrops')}</Button>
          )}
        </div>
      </form>
      {zones.length > 0 && (
        <p className="muted m-0 text-sm">
          {t(locale, 'wizard.addedList', { items: zones.map((z) => `${z.code} ${z.name}`).join(' · ') })}
        </p>
      )}
      <ImportWizardModal
        locale={locale}
        farmId={farm.id}
        canManage
        open={importOpen}
        zoneSoils={zoneSoils}
        onClose={() => setImportOpen(false)}
        onCommittedOrReverted={onSaved}
      />
    </div>
  )
}

export function CropsStep({ farm, locale, options, zones, onSaved, onNext }: {
  farm: Farm
  locale: Locale
  options: SetupOptions
  zones: ZoneSummary[]
  onSaved: () => void
  onNext: () => void
}) {
  const [zoneId, setZoneId] = useState(zones[0]?.id ?? '')
  const [cropId, setCropId] = useState(options.crops[0]?.versionId ?? '')
  const selectedCrop = options.crops.find((c) => c.versionId === cropId) ?? options.crops[0]
  const [stage, setStage] = useState(selectedCrop?.stages[0] ?? '')
  const [startDate, setStartDate] = useState(() => todayInTimeZone(farm.timezone))
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const key = useSubmitKey()

  useEffect(() => {
    if (!zoneId && zones.length > 0) setZoneId(zones[0].id)
  }, [zones, zoneId])
  useEffect(() => {
    if (!cropId && options.crops.length > 0) {
      setCropId(options.crops[0].versionId)
      setStage(options.crops[0].stages[0] ?? '')
    }
  }, [options.crops, cropId])

  const changeCrop = (nextId: string) => {
    setCropId(nextId)
    const c = options.crops.find((item) => item.versionId === nextId)
    setStage(c?.stages[0] ?? '')
  }

  const ready = zoneId.length > 0 && cropId.length > 0 && stage.length > 0 && startDate.length > 0
  const planted = zones.filter((z) => z.cropCode)

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!ready || busy) return
    setBusy(true)
    setError('')
    setNotice('')
    const payload = { zoneId, cropProfileVersionId: cropId, stage, startDate }
    try {
      await api.createCropBatch(farm.id, payload, key.forPayload(payload))
      key.clear()
      const z = zones.find((item) => item.id === zoneId)
      setNotice(t(locale, 'wizard.added', { label: `${z?.code ?? ''} · ${selectedCrop?.name ?? ''}` }))
      onSaved()
    } catch (err) {
      setError(formatSetupErr(locale, err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <form className="space-y-4" onSubmit={(e) => void submit(e)}>
      <p className="muted m-0">{t(locale, 'wizard.help.crops')}</p>
      <p className="muted m-0 text-xs">{t(locale, 'wizard.placeholderNote')}</p>
      {error && <Notice tone="error">{error}</Notice>}
      {notice && <p className="m-0 rounded border border-emerald-600/30 bg-emerald-500/10 px-3 py-2 text-sm text-emerald-800 dark:text-emerald-200">{notice}</p>}
      <div className="grid gap-3 md:grid-cols-2 lg:grid-cols-4">
        <label className="block space-y-1">
          <span>{t(locale, 'wizard.field.zoneId')}</span>
          <select value={zoneId} onChange={(e) => setZoneId(e.target.value)}>
            {zones.map((z) => <option key={z.id} value={z.id}>{z.code} · {z.name}</option>)}
          </select>
        </label>
        <label className="block space-y-1">
          <span>{t(locale, 'wizard.field.cropProfileVersionId')}</span>
          <select value={cropId} onChange={(e) => changeCrop(e.target.value)}>
            {options.crops.map((c) => <option key={c.versionId} value={c.versionId}>{c.code} · {c.name}</option>)}
          </select>
        </label>
        <label className="block space-y-1">
          <span>{t(locale, 'wizard.field.stage')}</span>
          <select value={stage} onChange={(e) => setStage(e.target.value)}>
            {(selectedCrop?.stages ?? []).map((s) => <option key={s} value={s}>{s}</option>)}
          </select>
        </label>
        <label className="block space-y-1">
          <span>{t(locale, 'wizard.field.startDate')}</span>
          <input type="date" value={startDate} onChange={(e) => setStartDate(e.target.value)} />
        </label>
      </div>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <Button type="submit" variant="primary" disabled={!ready || busy}>
          {busy ? t(locale, 'wizard.saving') : t(locale, 'wizard.saveCrop')}
        </Button>
        {planted.length > 0 && (
          <Button type="button" variant="secondary" onClick={onNext}>{t(locale, 'wizard.nextWater')}</Button>
        )}
      </div>
      {planted.length > 0 && (
        <p className="muted m-0 text-sm">
          {t(locale, 'wizard.addedList', { items: planted.map((z) => `${z.code} (${z.cropCode})`).join(' · ') })}
        </p>
      )}
    </form>
  )
}

export function WaterStep({ farmId, locale, network, zones, waterLineCount, onSaved, onFinish }: {
  farmId: string
  locale: Locale
  network: WaterNetwork
  zones: ZoneSummary[]
  waterLineCount: number
  onSaved: () => void
  onFinish: () => void
}) {
  const [pumpMode, setPumpMode] = useState<'new' | 'existing'>(network.pumps.length > 0 ? 'existing' : 'new')
  const [pumpId, setPumpId] = useState(network.pumps[0]?.id ?? '')
  const [pumpCode, setPumpCode] = useState('')
  const [pumpName, setPumpName] = useState('')

  const [manMode, setManMode] = useState<'new' | 'existing'>(network.manifolds.length > 0 ? 'existing' : 'new')
  const [manifoldId, setManifoldId] = useState(network.manifolds[0]?.id ?? '')
  const [manifoldCode, setManifoldCode] = useState('')
  const [manifoldName, setManifoldName] = useState('')

  const [code, setCode] = useState('')
  const [name, setName] = useState('')
  const [flow, setFlow] = useState('')
  const [rows, setRows] = useState<{ zoneId: string; share: string }[]>(() =>
    zones.length > 0 ? [{ zoneId: zones[0].id, share: '1' }] : [],
  )
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const key = useSubmitKey()

  useEffect(() => {
    if (rows.length === 0 && zones.length > 0) setRows([{ zoneId: zones[0].id, share: '1' }])
  }, [zones, rows.length])

  const flowNum = flow.trim() ? Number(flow) : Number.NaN
  const parsedShares = rows.map((r) => (r.share.trim() ? Number(r.share) : Number.NaN))
  const uniqueZones = new Set(rows.map((r) => r.zoneId)).size === rows.length
  const pumpOk = pumpMode === 'existing' ? Boolean(pumpId) : pumpCode.trim().length > 0 && pumpName.trim().length > 0
  const manOk = manMode === 'existing' ? Boolean(manifoldId) : manifoldCode.trim().length > 0 && manifoldName.trim().length > 0
  const ready = pumpOk && manOk && code.trim().length > 0 && name.trim().length > 0
    && Number.isFinite(flowNum) && flowNum > 0
    && rows.every((r) => Boolean(r.zoneId))
    && uniqueZones
    && sharesOk(parsedShares)

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!ready || busy) return
    setBusy(true)
    setError('')
    setNotice('')
    const payload = {
      ...(pumpMode === 'existing'
        ? { pumpId }
        : { pumpCode: pumpCode.trim(), pumpName: pumpName.trim() }),
      ...(manMode === 'existing'
        ? { manifoldId }
        : { manifoldCode: manifoldCode.trim(), manifoldName: manifoldName.trim() }),
      code: code.trim(),
      name: name.trim(),
      flowRateLMin: flowNum,
      zones: rows.map((r, idx) => ({ zoneId: r.zoneId, share: parsedShares[idx] })),
    }
    try {
      await api.createWaterLine(farmId, payload, key.forPayload(payload))
      key.clear()
      setNotice(t(locale, 'wizard.added', { label: `${payload.code} ${payload.name}` }))
      setCode(''); setName(''); setFlow('')
      onSaved()
    } catch (err) {
      setError(formatSetupErr(locale, err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <form className="space-y-4" onSubmit={(e) => void submit(e)}>
      <p className="muted m-0">{t(locale, 'wizard.help.water')}</p>
      {error && <Notice tone="error">{error}</Notice>}
      {notice && <p className="m-0 rounded border border-emerald-600/30 bg-emerald-500/10 px-3 py-2 text-sm text-emerald-800 dark:text-emerald-200">{notice}</p>}

      <div className="grid gap-3 md:grid-cols-2">
        <div className="space-y-2 rounded border p-3">
          <div className="flex items-center justify-between">
            <strong>{t(locale, 'wizard.water.pump')}</strong>
            {network.pumps.length > 0 && (
              <div className="flex gap-3 text-xs">
                <label className="flex items-center gap-1">
                  <input type="radio" checked={pumpMode === 'existing'} onChange={() => setPumpMode('existing')} />
                  <span>{t(locale, 'wizard.water.existing')}</span>
                </label>
                <label className="flex items-center gap-1">
                  <input type="radio" checked={pumpMode === 'new'} onChange={() => setPumpMode('new')} />
                  <span>{t(locale, 'wizard.water.new')}</span>
                </label>
              </div>
            )}
          </div>
          {pumpMode === 'existing' ? (
            <select value={pumpId} onChange={(e) => setPumpId(e.target.value)}>
              {network.pumps.map((p) => <option key={p.id} value={p.id}>{p.code} · {p.name}</option>)}
            </select>
          ) : (
            <div className="grid gap-2 sm:grid-cols-2">
              <input placeholder={t(locale, 'wizard.field.farmCode')} value={pumpCode} maxLength={40} onChange={(e) => setPumpCode(e.target.value)} />
              <input placeholder={t(locale, 'wizard.field.name')} value={pumpName} maxLength={120} onChange={(e) => setPumpName(e.target.value)} />
            </div>
          )}
        </div>

        <div className="space-y-2 rounded border p-3">
          <div className="flex items-center justify-between">
            <strong>{t(locale, 'wizard.water.manifold')}</strong>
            {network.manifolds.length > 0 && (
              <div className="flex gap-3 text-xs">
                <label className="flex items-center gap-1">
                  <input type="radio" checked={manMode === 'existing'} onChange={() => setManMode('existing')} />
                  <span>{t(locale, 'wizard.water.existing')}</span>
                </label>
                <label className="flex items-center gap-1">
                  <input type="radio" checked={manMode === 'new'} onChange={() => setManMode('new')} />
                  <span>{t(locale, 'wizard.water.new')}</span>
                </label>
              </div>
            )}
          </div>
          {manMode === 'existing' ? (
            <select value={manifoldId} onChange={(e) => setManifoldId(e.target.value)}>
              {network.manifolds.map((m) => <option key={m.id} value={m.id}>{m.code} · {m.name}</option>)}
            </select>
          ) : (
            <div className="grid gap-2 sm:grid-cols-2">
              <input placeholder={t(locale, 'wizard.field.farmCode')} value={manifoldCode} maxLength={40} onChange={(e) => setManifoldCode(e.target.value)} />
              <input placeholder={t(locale, 'wizard.field.name')} value={manifoldName} maxLength={120} onChange={(e) => setManifoldName(e.target.value)} />
            </div>
          )}
        </div>
      </div>

      <div className="grid gap-3 md:grid-cols-3">
        <label className="block space-y-1">
          <span>{t(locale, 'wizard.field.lineCode')}</span>
          <input value={code} maxLength={40} onChange={(e) => setCode(e.target.value)} />
        </label>
        <label className="block space-y-1">
          <span>{t(locale, 'wizard.field.name')}</span>
          <input value={name} maxLength={120} onChange={(e) => setName(e.target.value)} />
        </label>
        <label className="block space-y-1">
          <span>{t(locale, 'wizard.field.flowRateLMin')}</span>
          <input type="number" step="any" min="0" value={flow} onChange={(e) => setFlow(e.target.value)} />
        </label>
      </div>

      <div className="space-y-2">
        <div className="flex items-center justify-between">
          <strong>{t(locale, 'wizard.water.shares')}</strong>
          <Button
            type="button"
            variant="secondary"
            onClick={() => setRows((cur) => [...cur, { zoneId: zones[0]?.id ?? '', share: '' }])}
          >
            {t(locale, 'wizard.water.addZone')}
          </Button>
        </div>
        {rows.map((r, idx) => (
          <div key={idx} className="flex flex-wrap items-center gap-2">
            <select
              value={r.zoneId}
              onChange={(e) => setRows((cur) => cur.map((x, i) => (i === idx ? { ...x, zoneId: e.target.value } : x)))}
            >
              {zones.map((z) => <option key={z.id} value={z.id}>{z.code} · {z.name}</option>)}
            </select>
            <input
              type="number"
              step="0.01"
              min="0.01"
              max="1"
              style={{ width: 120 }}
              placeholder="0.5"
              value={r.share}
              onChange={(e) => setRows((cur) => cur.map((x, i) => (i === idx ? { ...x, share: e.target.value } : x)))}
            />
            {rows.length > 1 && (
              <Button
                type="button"
                variant="secondary"
                onClick={() => setRows((cur) => cur.filter((_, i) => i !== idx))}
              >
                {t(locale, 'wizard.water.remove')}
              </Button>
            )}
          </div>
        ))}
        {!sharesOk(parsedShares) && rows.length > 0 && (
          <p className="muted m-0 text-xs">{t(locale, 'wizard.err.WATER_SHARE_OVER')}</p>
        )}
      </div>

      <div className="flex flex-wrap items-center justify-between gap-2">
        <Button type="submit" variant="primary" disabled={!ready || busy}>
          {busy ? t(locale, 'wizard.saving') : t(locale, 'wizard.saveWater')}
        </Button>
        <Button type="button" variant="secondary" onClick={onFinish}>
          {waterLineCount > 0 ? t(locale, 'wizard.finish') : t(locale, 'wizard.skipFinish')}
        </Button>
      </div>
    </form>
  )
}
