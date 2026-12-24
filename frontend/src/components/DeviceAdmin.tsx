import { useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { ATTACH_FIELDS, REGISTER_FIELDS } from '../lib/deviceAdmin'
import type { DeviceHealth, IrrigationLine, ZoneSummary } from '../types/api'
import ApiForm from './ApiForm'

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

export default function DeviceAdmin({ farmId, devices, zones, locale, onChanged }: {
  farmId: string
  devices: DeviceHealth[]
  zones: ZoneSummary[]
  locale: Locale
  onChanged: () => void
}) {
  const [action, setAction] = useState<Action | null>(null)
  const [deviceId, setDeviceId] = useState('')
  const [targetType, setTargetType] = useState('')
  const [lines, setLines] = useState<IrrigationLine[]>([])
  const [key, setKey] = useState<{ serial: string; apiKey: string } | null>(null)
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState('')
  const device = devices.find((d) => d.id === deviceId)
  const fail = (e: unknown) => setErr(e instanceof Error ? e.message : String(e))

  const open = (next: Action) => {
    setAction(next === action ? null : next)
    setErr(''); setTargetType('')
    if (next === 'attach') api.irrigationLines(farmId).then(setLines).catch(fail)
  }

  const act = async (fn: () => Promise<unknown>) => {
    setBusy(true); setErr('')
    try { await fn(); onChanged() } catch (e) { fail(e) } finally { setBusy(false) }
  }

  const targets: [string, string][] = targetType === 'zone'
    ? zones.filter((z) => z.farmId === farmId).map((z) => [z.id, `${z.code} · ${z.name}`])
    : targetType === 'irrigation_line'
      // the API lists a line once per zone it serves
      ? [...new Map(lines.map((l) => [l.lineId, `${l.code} · ${l.name}`])).entries()]
      : []

  return (
    <div>
      {key && <ApiKeyNotice {...key} locale={locale} onClose={() => setKey(null)} />}
      <div className="tabs">
        {(['register', 'attach', 'key'] as Action[]).map((a) => (
          <button key={a} type="button" className={a === action ? 'on' : ''} onClick={() => open(a)}>
            {t(locale, `devAdmin.action.${a}`)}
          </button>
        ))}
      </div>
      {action === 'register' && (
        <ApiForm
          prefix="devAdmin.field"
          fields={REGISTER_FIELDS}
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
              {devices.map((d) => <option key={d.id} value={d.id}>{d.serial} · {d.typeCode}</option>)}
            </select>
          </label>
          {action === 'key' && (
            <>
              <button type="button" disabled={!device || busy} onClick={() => {
                if (device && window.confirm(t(locale, 'devAdmin.confirmRotate', { serial: device.serial }))) {
                  void act(async () => setKey({ serial: device.serial, apiKey: (await api.rotateKey(farmId, device.id)).apiKey }))
                }
              }}>{t(locale, 'devAdmin.rotate')}</button>
              <button type="button" disabled={!device || busy} onClick={() => {
                if (device && window.confirm(t(locale, 'devAdmin.confirmRetire', { serial: device.serial }))) {
                  void act(async () => { await api.retireDevice(farmId, device.id); setDeviceId('') })
                }
              }}>{t(locale, 'devAdmin.retire')}</button>
            </>
          )}
        </div>
      )}
      {action === 'attach' && device && (
        <ApiForm
          key={device.id}
          prefix="devAdmin.field"
          fields={ATTACH_FIELDS}
          locale={locale}
          choices={{ targetId: targets }}
          ready={(b) => targets.some(([id]) => id === b.targetId)}
          onValues={(v) => setTargetType(v.targetType ?? '')}
          submitLabel={t(locale, device.attachment ? 'devAdmin.move' : 'devAdmin.action.attach')}
          onSubmit={async (body) => {
            await api.attachDevice(farmId, device.id, body)
            onChanged()
          }}
        />
      )}
      {err && <div className="error">{err}</div>}
    </div>
  )
}
