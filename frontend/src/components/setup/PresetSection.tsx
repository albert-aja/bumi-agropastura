import { useCallback, useEffect, useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { presetRows, SETUP_PRESETS, type PresetId } from '../../lib/presets'
import type { Role } from '../../types/api'
import type { OrgModuleConfig } from '../../types/api'
import { Button, Notice, TableCard } from '../ui'

/** Pure presentational view exported for SSR tests. */
export function PresetView({ locale, orgRole, presetId, modules, confirming, saving, error, onSelect, onReview, onConfirm, onCancel }: {
  locale: Locale
  orgRole?: Role
  presetId: PresetId | null
  /** null while unread or unreadable */
  modules: OrgModuleConfig[] | null
  confirming: boolean
  saving: boolean
  error: string
  onSelect: (id: PresetId) => void
  onReview: () => void
  onConfirm: () => void
  onCancel: () => void
}) {
  const rows = presetId ? presetRows(presetId, modules) : []
  const toEnable = rows.filter((r) => r.current === false).map((r) => r.moduleKey)
  const known = rows.every((r) => r.current !== null)
  const isOwner = orgRole === 'owner'
  const name = (key: string) => t(locale, `modules.name.${key}`)

  return (
    <div className="space-y-3">
      <h3 className="m-0">{t(locale, 'preset.title')}</h3>
      <p className="muted text-sm m-0">{t(locale, 'preset.intro')}</p>
      <Notice tone="warn">{t(locale, 'preset.placeholder')}</Notice>
      <div className="flex flex-wrap gap-2">
        {SETUP_PRESETS.map((p) => (
          <Button key={p.id} variant={p.id === presetId ? 'primary' : 'secondary'} aria-pressed={p.id === presetId} disabled={saving} onClick={() => onSelect(p.id)}>
            {t(locale, `preset.name.${p.id}`)}
          </Button>
        ))}
      </div>
      {error && <Notice tone="error">{error}</Notice>}
      {presetId && (
        <>
          <p className="text-sm m-0">{t(locale, `preset.starter.${presetId}`)}</p>
          {presetId === 'palm_cattle' && <p className="muted text-sm m-0">{t(locale, 'preset.waterNote')}</p>}
          <TableCard>
            <thead>
              <tr>
                <th>{t(locale, 'preset.col.module')}</th>
                <th>{t(locale, 'preset.col.current')}</th>
                <th>{t(locale, 'preset.col.suggested')}</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((r) => (
                <tr key={r.moduleKey}>
                  <td>{name(r.moduleKey)}</td>
                  <td>{r.current === null ? '—' : t(locale, r.current ? 'preset.on' : 'preset.off')}</td>
                  <td>{t(locale, 'preset.on')}</td>
                </tr>
              ))}
            </tbody>
          </TableCard>
          <p className="muted text-xs m-0">{t(locale, 'preset.others')}</p>
          {!isOwner && <Notice tone="warn">{t(locale, 'preset.readOnly')}</Notice>}
          {isOwner && !known && <p className="muted text-sm m-0">{t(locale, 'preset.unknown')}</p>}
          {isOwner && known && toEnable.length === 0 && <p className="muted text-sm m-0">{t(locale, 'preset.upToDate')}</p>}
          {isOwner && known && toEnable.length > 0 && (confirming ? (
            <div className="space-y-2">
              <Notice tone="warn">{t(locale, 'preset.confirmText', { modules: toEnable.map(name).join(', ') })}</Notice>
              <div className="flex flex-wrap gap-2">
                <Button variant="primary" disabled={saving} onClick={onConfirm}>{t(locale, 'preset.confirm')}</Button>
                <Button disabled={saving} onClick={onCancel}>{t(locale, 'common.cancel')}</Button>
              </div>
            </div>
          ) : (
            <Button variant="primary" onClick={onReview}>{t(locale, 'preset.review')}</Button>
          ))}
        </>
      )}
    </div>
  )
}

export default function PresetSection({ organizationId, orgRole, locale, onModulesChanged }: {
  organizationId: string
  orgRole?: Role
  locale: Locale
  onModulesChanged?: () => void
}) {
  const [presetId, setPresetId] = useState<PresetId | null>(null)
  const [modules, setModules] = useState<OrgModuleConfig[] | null>(null)
  const [confirming, setConfirming] = useState(false)
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState('')
  // The backend lets only an organization's owner or manager read the switches.
  const canRead = orgRole === 'owner' || orgRole === 'manager'

  const load = useCallback(async () => {
    if (!organizationId || !canRead) return
    try {
      setModules(await api.listOrgModules(organizationId))
    } catch (e) {
      setModules(null)
      setError(e instanceof Error ? e.message : String(e))
    }
  }, [organizationId, canRead])

  useEffect(() => { void load() }, [load])

  const apply = async () => {
    if (!presetId || orgRole !== 'owner') return
    setSaving(true)
    setError('')
    try {
      for (const row of presetRows(presetId, modules)) {
        if (row.current === false) await api.setOrgModule(organizationId, row.moduleKey, true, crypto.randomUUID())
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    }
    // reread even after a failure: some switches may already be on
    await load()
    onModulesChanged?.()
    setConfirming(false)
    setSaving(false)
  }

  return (
    <PresetView
      locale={locale}
      orgRole={orgRole}
      presetId={presetId}
      modules={modules}
      confirming={confirming}
      saving={saving}
      error={error}
      onSelect={(id) => { setPresetId(id); setConfirming(false) }}
      onReview={() => setConfirming(true)}
      onConfirm={() => void apply()}
      onCancel={() => setConfirming(false)}
    />
  )
}
