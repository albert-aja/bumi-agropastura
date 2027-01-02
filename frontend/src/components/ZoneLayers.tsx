import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { formatEnumLabel } from '../lib/format'
import { newKey } from '../lib/idempotency'
import { fmtDate } from '../lib/locale'
import { atLeast } from '../lib/roles'
import type { OrgProfileSummary, Role, ZoneLayer, ZoneSummary } from '../types/api'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader } from './ui'

const STRATA = ['canopy', 'middle', 'ground'] as const

export function ZoneLayersBody({
  layers,
  locale,
  canManage,
  profiles = [],
  onPlant,
}: {
  layers: ZoneLayer[]
  locale: Locale
  canManage: boolean
  profiles?: OrgProfileSummary[]
  onPlant?: (body: { stratum: string; cropProfileVersionId: string; startDate: string }) => Promise<void>
}) {
  const [open, setOpen] = useState(false)
  const [stratum, setStratum] = useState<string>('middle')
  const [profileVersionId, setProfileVersionId] = useState('')
  const [startDate, setStartDate] = useState(() => new Date().toISOString().slice(0, 10))
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  const usedStrata = new Set(layers.map((l) => l.stratum).filter(Boolean))
  const availableStrata = STRATA.filter((s) => !usedStrata.has(s))
  const hasMain = layers.some((l) => l.mainCrop)

  useEffect(() => {
    if (availableStrata.length > 0 && !availableStrata.includes(stratum as (typeof STRATA)[number])) {
      setStratum(availableStrata[0])
    }
  }, [availableStrata, stratum])

  useEffect(() => {
    if (!profileVersionId && profiles.length > 0 && profiles[0].latestVersionId) {
      setProfileVersionId(profiles[0].latestVersionId)
    }
  }, [profiles, profileVersionId])

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!onPlant || !profileVersionId) return
    setBusy(true); setError('')
    try {
      await onPlant({ stratum, cropProfileVersionId: profileVersionId, startDate })
      setOpen(false)
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <Card className="mb-4">
      <SectionHeader
        title={t(locale, 'strata.heading')}
        actions={canManage && hasMain && availableStrata.length > 0 && !open ? (
          <Button variant="secondary" onClick={() => setOpen(true)}>{t(locale, 'strata.add')}</Button>
        ) : undefined}
      />
      <p className="muted text-xs mb-2">{t(locale, 'strata.mainNote')}</p>
      {error && <Notice tone="error">{error}</Notice>}
      {layers.length === 0 ? (
        <EmptyState>{t(locale, 'strata.empty')}</EmptyState>
      ) : (
        <div className="flex flex-wrap gap-2 mb-2">
          {layers.map((l) => (
            <div key={l.batchId} className="zone-pill">
              <Badge tone={l.mainCrop ? 'accepted' : 'flag'}>
                {l.mainCrop || !l.stratum ? t(locale, 'strata.mainCrop') : t(locale, `strata.layerName.${l.stratum}`)}
              </Badge>
              {' '}
              <strong>{formatEnumLabel(l.cropCode, locale)}</strong>
              {' · '}
              <span className="muted">{fmtDate(l.startDate, locale)}</span>
            </div>
          ))}
        </div>
      )}
      {open && (
        <form className="filter-row mt-2" onSubmit={(e) => void submit(e)}>
          <label>{t(locale, 'strata.stratum')}
            <select value={stratum} onChange={(e) => setStratum(e.target.value)}>
              {availableStrata.map((s) => (
                <option key={s} value={s}>{t(locale, `strata.layerName.${s}`)}</option>
              ))}
            </select>
          </label>
          <label>{t(locale, 'strata.crop')}
            <select value={profileVersionId} onChange={(e) => setProfileVersionId(e.target.value)} required>
              {profiles.filter((p) => p.latestVersionId).map((p) => (
                <option key={p.latestVersionId!} value={p.latestVersionId!}>{p.name} ({p.code})</option>
              ))}
            </select>
          </label>
          <label>{t(locale, 'strata.startDate')}
            <input type="date" value={startDate} onChange={(e) => setStartDate(e.target.value)} required />
          </label>
          <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'strata.save')}</Button>
          <Button type="button" variant="secondary" onClick={() => setOpen(false)}>{t(locale, 'ui.cancel')}</Button>
        </form>
      )}
    </Card>
  )
}

export default function ZoneLayers({
  zone,
  orgId,
  role,
  locale,
}: {
  zone: ZoneSummary
  orgId: string | null
  role: Role | undefined
  locale: Locale
}) {
  const [layers, setLayers] = useState<ZoneLayer[]>([])
  const [profiles, setProfiles] = useState<OrgProfileSummary[]>([])
  const canManage = atLeast(role, 'manager')

  const load = useCallback(() => {
    api.zoneLayers(zone.farmId, zone.id).then(setLayers).catch(() => setLayers([]))
  }, [zone.farmId, zone.id])

  useEffect(() => {
    load()
  }, [load])

  useEffect(() => {
    if (!canManage || !orgId) return
    api.listOrgProfiles(orgId, 'crop').then(setProfiles).catch(() => setProfiles([]))
  }, [canManage, orgId])

  return (
    <ZoneLayersBody
      layers={layers}
      locale={locale}
      canManage={canManage}
      profiles={profiles}
      onPlant={async (body) => {
        await api.plantZoneLayer(zone.farmId, zone.id, body, newKey())
        load()
      }}
    />
  )
}
