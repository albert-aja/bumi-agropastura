import { useCallback, useEffect, useMemo, useState, type FormEvent } from 'react'
import ProfileCycleHistory from './cycles/ProfileCycleHistory'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import type { AquaProfile, Farm, OrgProfileDomain, OrgProfileSummary } from '../types/api'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, SegmentedTabs, SkeletonLoader, TableCard } from './ui'
import { CalibrationProposalsCard } from './CalibrationProposalsCard'

const DOMAINS: OrgProfileDomain[] = ['crop', 'soil', 'species']
type ProfileTab = OrgProfileDomain | 'aqua'

const isPlaceholderNotes = (notes: string | null) => /(placeholder|pending)/i.test(notes ?? '')

function paramPreview(p: OrgProfileSummary): string {
  const m = p.params ?? {}
  if (p.domain === 'soil') {
    return `FC ${m.fieldCapacityMm ?? '—'} · WP ${m.wiltingPointMm ?? '—'} mm`
  }
  if (p.domain === 'species') {
    const parts: string[] = []
    if (m.gestationDays != null) parts.push(`G ${m.gestationDays}d`)
    if (m.oestrousCycleDays != null) parts.push(`C ${m.oestrousCycleDays}d`)
    if (m.pointOfLayDays != null) parts.push(`POL ${m.pointOfLayDays}d`)
    if (m.peakLayDays != null) parts.push(`Peak ${m.peakLayDays}d`)
    if (m.cullingDays != null) parts.push(`Cull ${m.cullingDays}d`)
    if (m.incubationDays != null) parts.push(`Hatch ${m.incubationDays}d`)
    if (p.purpose) parts.push(p.purpose)
    return parts.join(' · ') || '—'
  }
  return m.ageBandRules ? 'ageBandRules' : 'params'
}

export function ProfilesView({
  organizationName,
  domain,
  profiles,
  aquaProfiles = [],
  showAquaTab = false,
  locale,
  busy = false,
  error = '',
  notice = '',
  onDomain,
  onCopy,
  onPublish,
}: {
  organizationName: string
  domain: ProfileTab
  profiles: OrgProfileSummary[]
  aquaProfiles?: AquaProfile[]
  showAquaTab?: boolean
  locale: Locale
  busy?: boolean
  error?: string
  notice?: string
  onDomain: (d: ProfileTab) => void
  onCopy: (profile: OrgProfileSummary) => void
  onPublish: (profileId: string, body: { params: Record<string, unknown>; notes?: string }) => void
}) {
  const [editing, setEditing] = useState<OrgProfileSummary | null>(null)
  const [jsonText, setJsonText] = useState('')
  const [notes, setNotes] = useState('')
  const [jsonError, setJsonError] = useState('')

  const startPublish = (p: OrgProfileSummary) => {
    setEditing(p)
    setJsonText(JSON.stringify(p.params, null, 2))
    setNotes('')
    setJsonError('')
  }

  const submitPublish = (e: FormEvent) => {
    e.preventDefault()
    if (!editing) return
    try {
      const parsed = JSON.parse(jsonText) as unknown
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
        setJsonError(t(locale, 'profiles.invalidJson'))
        return
      }
      setJsonError('')
      onPublish(editing.profileId, {
        params: parsed as Record<string, unknown>,
        notes: notes.trim() || undefined,
      })
      setEditing(null)
    } catch {
      setJsonError(t(locale, 'profiles.invalidJson'))
    }
  }

  return (
    <section className="page space-y-5">
      <SectionHeader
        title={t(locale, 'profiles.heading')}
        description={organizationName ? t(locale, 'profiles.orgSubtitle', { org: organizationName }) : undefined}
      />
      <p className="muted text-sm">{t(locale, 'profiles.intro')}</p>
      <p className="muted text-xs">{t(locale, 'profiles.aquaNote')}</p>

      <SegmentedTabs<ProfileTab>
        label={t(locale, 'profiles.heading')}
        value={domain}
        onChange={(d) => { setEditing(null); onDomain(d) }}
        tabs={[
          ...DOMAINS.map((d) => ({ id: d as ProfileTab, label: t(locale, `profiles.tab.${d}`) })),
          ...(showAquaTab ? [{ id: 'aqua' as ProfileTab, label: t(locale, 'profiles.tab.aqua') }] : []),
        ]}
      />

      {error && <Notice tone="error">{error}</Notice>}
      {notice && <Card><p role="status" className="text-sm font-medium">{notice}</p></Card>}

      {editing && (
        <Card>
          <SectionHeader title={`${editing.code} · ${editing.name}`} />
          <form className="space-y-3" onSubmit={submitPublish}>
            <label className="block">
              <span className="text-sm font-medium">{t(locale, 'profiles.paramsJson')}</span>
              <textarea
                className="mt-1 w-full rounded border p-2 font-mono text-xs"
                rows={8}
                value={jsonText}
                onChange={(e) => setJsonText(e.target.value)}
              />
            </label>
            <label className="block">
              <span className="text-sm font-medium">{t(locale, 'profiles.notes')}</span>
              <input
                type="text"
                className="mt-1 w-full"
                maxLength={500}
                value={notes}
                onChange={(e) => setNotes(e.target.value)}
              />
            </label>
            {jsonError && <Notice tone="error">{jsonError}</Notice>}
            <div className="flex flex-wrap gap-2">
              <Button type="submit" variant="primary" disabled={busy}>
                {t(locale, 'profiles.action.publish')}
              </Button>
              <Button disabled={busy} onClick={() => setEditing(null)}>
                {t(locale, 'common.cancel')}
              </Button>
            </div>
          </form>
        </Card>
      )}

      {domain === 'aqua' ? (
        aquaProfiles.length === 0 ? (
          <EmptyState>{t(locale, 'profiles.empty')}</EmptyState>
        ) : (
          <TableCard>
            <thead>
              <tr>
                <th>{t(locale, 'profiles.col.profile')}</th>
                <th>{t(locale, 'profiles.col.version')}</th>
                <th>{t(locale, 'profiles.col.params')}</th>
              </tr>
            </thead>
            <tbody>
              {aquaProfiles.map((p) => (
                <tr key={p.id}>
                  <td>
                    <div className="font-semibold">{p.name}</div>
                    <div className="muted font-mono text-xs">{p.code}</div>
                  </td>
                  <td>v{p.versionNo}</td>
                  <td className="muted text-xs">
                    {`T ${p.tempMinC ?? '—'}–${p.tempMaxC ?? '—'} °C · DO ≥ ${p.doMinMgL ?? '—'} mg/L · FCR ${p.targetFcr ?? '—'}`}
                  </td>
                </tr>
              ))}
            </tbody>
          </TableCard>
        )
      ) : profiles.length === 0 ? (
        <EmptyState>{t(locale, 'profiles.empty')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'profiles.col.profile')}</th>
              <th>{t(locale, 'profiles.col.source')}</th>
              <th>{t(locale, 'profiles.col.version')}</th>
              <th>{t(locale, 'profiles.col.params')}</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {profiles.map((p) => (
              <tr key={p.profileId}>
                <td>
                  <div className="font-semibold">{p.name}</div>
                  <div className="muted font-mono text-xs">{p.code}</div>
                  {p.notes && <div className="muted text-xs">{p.notes}</div>}
                </td>
                <td>
                  <div className="flex flex-wrap gap-1">
                    <Badge tone={p.source === 'org' ? 'ok' : 'flag'}>
                      {t(locale, p.source === 'org' ? 'profiles.source.org' : 'profiles.source.global')}
                    </Badge>
                    {isPlaceholderNotes(p.notes) && (
                      <Badge tone="warn">{t(locale, 'profiles.badge.placeholder')}</Badge>
                    )}
                    {p.hasOrgCopy && (
                      <Badge tone="ok">{t(locale, 'profiles.badge.customized')}</Badge>
                    )}
                  </div>
                </td>
                <td>v{p.latestVersionNo}</td>
                <td className="muted text-xs">{paramPreview(p)}</td>
                <td>
                  {p.source === 'global' && !p.hasOrgCopy ? (
                    <Button variant="secondary" disabled={busy} onClick={() => onCopy(p)}>
                      {t(locale, 'profiles.action.copy')}
                    </Button>
                  ) : p.source === 'org' ? (
                    <Button variant="primary" disabled={busy} onClick={() => startPublish(p)}>
                      {t(locale, 'profiles.action.publish')}
                    </Button>
                  ) : null}
                </td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}
    </section>
  )
}

export default function ProfilesPanel({
  organizationId,
  organizationName,
  locale,
  farms = [],
  modulesByFarm = {},
}: {
  organizationId: string
  organizationName: string
  locale: Locale
  farms?: Farm[]
  modulesByFarm?: Record<string, Record<string, boolean>>
}) {
  const aquaFarms = useMemo(() => farms.filter((f) => {
    const mods = modulesByFarm[f.id]
    return mods ? mods.aquaculture === true : false
  }), [farms, modulesByFarm])
  const showAquaTab = aquaFarms.length > 0

  const [domain, setDomain] = useState<ProfileTab>('crop')
  const [profiles, setProfiles] = useState<OrgProfileSummary[] | null>(null)
  const [aquaProfiles, setAquaProfiles] = useState<AquaProfile[]>([])
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')

  const load = useCallback(async (targetDomain: ProfileTab) => {
    try {
      if (targetDomain === 'aqua') {
        const farmId = aquaFarms[0]?.id
        const rows = farmId ? await api.aquaProfiles(farmId) : []
        const deduped = Array.from(new Map(rows.map((r) => [r.id, r])).values())
        setAquaProfiles(deduped)
        setProfiles([])
      } else {
        const rows = await api.listOrgProfiles(organizationId, targetDomain)
        setProfiles(rows)
      }
    } catch (e) {
      setProfiles([])
      setAquaProfiles([])
      setError((e instanceof Error ? e.message : String(e)) || t(locale, 'ui.offline'))
    }
  }, [organizationId, locale, aquaFarms])

  useEffect(() => {
    setProfiles(null)
    setError('')
    setNotice('')
    void load(domain)
  }, [domain, load])

  const run = async (work: () => Promise<void>) => {
    setBusy(true)
    setError('')
    setNotice('')
    try {
      await work()
      await load(domain)
    } catch (e) {
      setError((e instanceof Error ? e.message : String(e)) || t(locale, 'ui.offline'))
    } finally {
      setBusy(false)
    }
  }

  if (profiles === null) {
    return (
      <section className="page">
        <SkeletonLoader rows={5} label={t(locale, 'ui.loading')} />
      </section>
    )
  }

  return (
    <div className="space-y-5">
      <ProfilesView
        organizationName={organizationName}
        domain={domain}
        profiles={profiles}
        aquaProfiles={aquaProfiles}
        showAquaTab={showAquaTab}
        locale={locale}
        busy={busy}
        error={error}
        notice={notice}
        onDomain={setDomain}
        onCopy={(p) => void run(async () => {
          if (domain === 'aqua') return
          await api.copyOrgProfile(organizationId, domain, p.profileId)
          setNotice(t(locale, 'profiles.copied'))
        })}
        onPublish={(id, body) => void run(async () => {
          if (domain === 'aqua') return
          await api.publishOrgProfileVersion(organizationId, domain, id, body)
          setNotice(t(locale, 'profiles.published'))
        })}
      />
      {domain === 'aqua' ? (
        <ProfileCycleHistory
          key="aqua"
          farms={aquaFarms}
          kind="aqua"
          profiles={aquaProfiles.map((p) => ({ profileId: p.id, code: p.code, name: p.name }))}
          locale={locale}
        />
      ) : domain !== 'soil' ? (
        <ProfileCycleHistory key={domain} farms={farms} kind={domain} profiles={profiles} locale={locale} />
      ) : null}
      <CalibrationProposalsCard organizationId={organizationId} locale={locale} />
      <Card className="space-y-3 mx-4 mb-4">
        <SectionHeader title={t(locale, 'cropProtection.addProductTitle')} />
        <CropProtectionCreateForm organizationId={organizationId} locale={locale} />
      </Card>
    </div>
  )
}

function CropProtectionCreateForm({ organizationId, locale }: { organizationId: string; locale: Locale }) {
  const [code, setCode] = useState('')
  const [name, setName] = useState('')
  const [activeIngredient, setActiveIngredient] = useState('')
  const [modeOfActionGroup, setModeOfActionGroup] = useState('')
  const [category, setCategory] = useState<'insecticide' | 'fungicide' | 'herbicide' | 'bactericide' | 'biological' | 'other'>('fungicide')
  const [phiDays, setPhiDays] = useState('')
  const [reiHours, setReiHours] = useState('')
  const [busy, setBusy] = useState(false)
  const [msg, setMsg] = useState('')
  const [err, setErr] = useState('')

  const submit = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!code.trim() || !name.trim() || !activeIngredient.trim() || phiDays.trim() === '') return
    setBusy(true); setErr(''); setMsg('')
    try {
      await api.createCropProtectionProduct(organizationId, {
        code: code.trim(),
        name: name.trim(),
        activeIngredient: activeIngredient.trim(),
        category,
        modeOfActionGroup: modeOfActionGroup.trim() || null,
        defaultPhiDays: Number(phiDays),
        defaultReiHours: reiHours.trim() === '' ? null : Number(reiHours),
      })
      setCode(''); setName(''); setActiveIngredient(''); setModeOfActionGroup(''); setPhiDays(''); setReiHours('')
      setMsg(t(locale, 'form.saved'))
    } catch (ex) {
      setErr(ex instanceof Error ? ex.message : String(ex))
    } finally {
      setBusy(false)
    }
  }

  return (
    <form className="form-grid" onSubmit={(e) => void submit(e)}>
      <label>{t(locale, 'cropProtection.productCode')}<input required maxLength={64} value={code} onChange={(e) => setCode(e.target.value)} /></label>
      <label>{t(locale, 'cropProtection.productName')}<input required maxLength={200} value={name} onChange={(e) => setName(e.target.value)} /></label>
      <label>{t(locale, 'cropProtection.activeIngredient')}<input required maxLength={200} value={activeIngredient} onChange={(e) => setActiveIngredient(e.target.value)} /></label>
      <label>{t(locale, 'cropProtection.modeOfActionGroup')}<input maxLength={64} placeholder={t(locale, 'cropProtection.modeOfActionPlaceholder')} value={modeOfActionGroup} onChange={(e) => setModeOfActionGroup(e.target.value)} /></label>
      <label>{t(locale, 'cropProtection.category')}<select value={category} onChange={(e) => setCategory(e.target.value as typeof category)}>
        {(['insecticide', 'fungicide', 'herbicide', 'bactericide', 'biological', 'other'] as const).map((c) => (
          <option key={c} value={c}>{c}</option>
        ))}
      </select></label>
      <label>{t(locale, 'setup.field.phiDays')}<input type="number" min="0" step="1" required value={phiDays} onChange={(e) => setPhiDays(e.target.value)} /></label>
      <label>{t(locale, 'cropProtection.reiHoursLabel')}<input type="number" min="0" step="1" value={reiHours} onChange={(e) => setReiHours(e.target.value)} /></label>
      <Button type="submit" variant="primary" disabled={busy || !code.trim() || !name.trim() || !activeIngredient.trim() || phiDays.trim() === ''}>
        {busy ? t(locale, 'common.saving') : t(locale, 'cropProtection.addProductBtn')}
      </Button>
      {err && <Notice tone="error">{err}</Notice>}
      {msg && <p className="text-ok" role="status">{msg}</p>}
    </form>
  )
}
