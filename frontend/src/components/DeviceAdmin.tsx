import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { attachFields, registerFields } from '../lib/deviceAdmin'
import type { DeviceHealth, IrrigationLine, ZoneSummary } from '../types/api'
import ApiForm from './ApiForm'
import { Button, Modal, Notice, SegmentedTabs } from './ui'
import { formatEnumLabel } from '../lib/format'

/** Shown once: the server keeps only a hash of the key. */
export function ApiKeyNotice({ serial, apiKey, locale, onClose }: {
  serial: string
  apiKey: string
  locale: Locale
  onClose: () => void
}) {
  return (
    <div className="key-notice" role="alert">
      <strong>{t(locale, 'devAdmin.keyFor', { serial })}</strong>
      <p>{t(locale, 'devAdmin.keyOnce')}</p>
      <code>{apiKey}</code>
      <button type="button" onClick={() => void navigator.clipboard.writeText(apiKey)}>{t(locale, 'devAdmin.copy')}</button>
      <button type="button" onClick={onClose}>{t(locale, 'devAdmin.keySaved')}</button>
    </div>
  )
}

type Action = 'register' | 'attach' | 'key'

type Row = { id: string; code: string; name: string }

/** Only the picked type's list is fetched: a farm without a module is refused its lists, which is no error here. */
export function loadRows(type: string, farmId: string, from: {
  tanks: (f: string) => Promise<Row[]>; coldRooms: (f: string) => Promise<Row[]>; pens: (f: string) => Promise<Row[]>
  invWarehouses: (f: string) => Promise<Row[]>; pumps: (f: string) => Promise<Row[]>; waterUnits: (f: string) => Promise<Row[]>
  digesters: (f: string) => Promise<Row[]>
  livestockAnimals?: (f: string) => Promise<{ id: string; tag: string; status: string }[]>
  equipment?: (f: string) => Promise<{ id: string; code: string; name: string; category: string; status: string }[]>
}): Promise<Row[]> | null {
  if (type === 'animal' && from.livestockAnimals) {
    return from.livestockAnimals(farmId).then((rows) =>
      rows.filter((a) => a.status === 'active').map((a) => ({ id: a.id, code: a.tag, name: a.tag })),
    )
  }
  if (type === 'equipment' && from.equipment) {
    return from.equipment(farmId).then((rows) =>
      rows
        .filter((e) => e.status !== 'retired' && (e.category === 'tractor' || e.category === 'vehicle'))
        .map((e) => ({ id: e.id, code: e.code, name: e.name })),
    )
  }
  const list = {
    tank: from.tanks,
    cold_room: from.coldRooms,
    herd_pen: from.pens,
    warehouse: from.invWarehouses,
    pump: from.pumps,
    water_unit: from.waterUnits,
    biogas_digester: from.digesters,
  }[type]
  return list ? list(farmId) : null
}

/** The rows a sensor can be attached to, for one target type on one farm. */
export function targetChoices(type: string, farmId: string, from: {
  zones: ZoneSummary[]; lines: IrrigationLine[]; places: Record<string, Row[]>
}): [string, string][] {
  const label = (r: { code: string; name: string }) => `${r.code} · ${r.name}`
  if (type === 'zone') return from.zones.filter((z) => z.farmId === farmId).map((z) => [z.id, label(z)])
  // the API lists a line once per zone it serves
  if (type === 'irrigation_line') return [...new Map(from.lines.map((l) => [l.lineId, label(l)])).entries()]
  return (from.places[type] ?? []).map((r) => [r.id, label(r)])
}

export default function DeviceAdmin({ farmId, devices, zones, locale, onChanged, attachRequest }: {
  farmId: string
  devices: DeviceHealth[]
  zones: ZoneSummary[]
  locale: Locale
  onChanged: () => void
  attachRequest?: { deviceId: string; nonce: number } | null
}) {
  const [action, setAction] = useState<Action | null>(null)
  const [deviceId, setDeviceId] = useState('')
  const [targetType, setTargetType] = useState('')
  const [lines, setLines] = useState<IrrigationLine[]>([])
  const [places, setPlaces] = useState<Record<string, Row[]>>({})
  const [key, setKey] = useState<{ serial: string; apiKey: string } | null>(null)
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState('')
  const [confirm, setConfirm] = useState<{ text: string; run: () => Promise<unknown> } | null>(null)
  const [deviceTypes, setDeviceTypes] = useState<string[]>()
  useEffect(() => {
    if (!attachRequest) return
    setAction('attach')
    setDeviceId(attachRequest.deviceId)
    setTargetType('')
    setErr('')
  }, [attachRequest])
  useEffect(() => {
    let active = true
    api.getReferenceLists(farmId)
      .then((ref) => { if (active) setDeviceTypes(ref.deviceTypes.map((d) => d.code)) })
      .catch(() => { /* keep fallback list if reference-lists fails transiently */ })
    return () => { active = false }
  }, [farmId])
  const device = devices.find((d) => d.id === deviceId)
  const fail = (e: unknown) => setErr(e instanceof Error ? e.message : String(e))

  const open = (next: Action) => {
    // picking the open action again closes it
    setAction(next === action ? null : next)
    setErr(''); setTargetType('')
  }

  const pickType = (type: string) => {
    if (type === targetType) return
    setTargetType(type); setErr('')
    if (type === 'irrigation_line') api.irrigationLines(farmId).then(setLines).catch(fail)
    loadRows(type, farmId, api)?.then((rows) => setPlaces((p) => ({ ...p, [type]: rows }))).catch(fail)
  }

  const act = async (fn: () => Promise<unknown>) => {
    setBusy(true); setErr('')
    try { await fn(); onChanged() } catch (e) { fail(e) } finally { setBusy(false) }
  }

  const targets = targetChoices(targetType, farmId, { zones, lines, places })

  return (
    <div>
      {key && <ApiKeyNotice {...key} locale={locale} onClose={() => setKey(null)} />}
      <div className="my-3">
        <SegmentedTabs label={t(locale, 'devAdmin.device')} value={action ?? ('' as Action)} onChange={open}
          tabs={(['register', 'attach', 'key'] as Action[]).map((a) => ({ id: a, label: t(locale, `devAdmin.action.${a}`) }))} />
      </div>
      {action === 'register' && (
        <ApiForm
          prefix="devAdmin.field"
          fields={registerFields(deviceTypes)}
          locale={locale}
          onSubmit={async (body) => {
            const made = await api.registerDevice(farmId, body)
            setKey({ serial: made.device.serial, apiKey: made.apiKey })
            onChanged()
          }}
        />
      )}
      {(action === 'attach' || action === 'key') && (
        <div className="label-controls">
          <label>{t(locale, 'devAdmin.device')}
            <select value={deviceId} onChange={(e) => setDeviceId(e.target.value)}>
              <option value="">{t(locale, 'common.none')}</option>
              {devices.map((d) => <option key={d.id} value={d.id}>{d.serial} · {formatEnumLabel(d.typeCode, locale)}</option>)}
            </select>
          </label>
          {action === 'key' && (
            <>
              <button type="button" disabled={!device || busy} onClick={() => {
                if (device) setConfirm({ text: t(locale, 'devAdmin.confirmRotate', { serial: device.serial }), run: async () => setKey({ serial: device.serial, apiKey: (await api.rotateKey(farmId, device.id)).apiKey }) })
              }}>{t(locale, 'devAdmin.rotate')}</button>
              <button type="button" disabled={!device || busy} onClick={() => {
                if (device) setConfirm({ text: t(locale, 'devAdmin.confirmRetire', { serial: device.serial }), run: async () => { await api.retireDevice(farmId, device.id); setDeviceId('') } })
              }}>{t(locale, 'devAdmin.retire')}</button>
            </>
          )}
        </div>
      )}
      {action === 'attach' && device && (
        <ApiForm
          key={device.id}
          prefix="devAdmin.field"
          fields={attachFields(targetType, device.typeCode)}
          locale={locale}
          choices={{ targetId: targets }}
          ready={(b) => targets.some(([id]) => id === b.targetId)}
          onValues={(v) => pickType(v.targetType ?? '')}
          submitLabel={t(locale, device.attachment ? 'devAdmin.move' : 'devAdmin.action.attach')}
          onSubmit={async (body) => {
            await api.attachDevice(farmId, device.id, body)
            onChanged()
          }}
        />
      )}
      {err && <Notice tone="error">{err}</Notice>}
      {confirm && (
        <Modal title={t(locale, 'ui.confirm')} closeLabel={t(locale, 'ui.cancel')} onClose={() => setConfirm(null)}>
          <p className="mb-3">{confirm.text}</p>
          <div className="flex justify-end">
            <Button variant="primary" onClick={() => { const { run } = confirm; setConfirm(null); void act(run) }}>{t(locale, 'ui.confirm')}</Button>
          </div>
        </Modal>
      )}
    </div>
  )
}
