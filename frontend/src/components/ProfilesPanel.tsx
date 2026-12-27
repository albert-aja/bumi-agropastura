import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import type { OrgProfileDomain, OrgProfileSummary } from '../types/api'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, SegmentedTabs, SkeletonLoader, TableCard } from './ui'

const DOMAINS: OrgProfileDomain[] = ['crop', 'soil', 'species']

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
    if (p.purpose) parts.push(p.purpose)
    return parts.join(' · ') || '—'
  }
  return m.ageBandRules ? 'ageBandRules' : 'params'
}

export function ProfilesView({
  organizationName,
  domain,
  profiles,
  locale,
  busy = false,
  error = '',
  notice = '',
  onDomain,
  onCopy,
  onPublish,
}: {
  organizationName: string
  domain: OrgProfileDomain
  profiles: OrgProfileSummary[]
  locale: Locale
  busy?: boolean
  error?: string
  notice?: string
  onDomain: (d: OrgProfileDomain) => void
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

      <SegmentedTabs<OrgProfileDomain>
        label={t(locale, 'profiles.heading')}
        value={domain}
        onChange={(d) => { setEditing(null); onDomain(d) }}
        tabs={DOMAINS.map((d) => ({ id: d, label: t(locale, `profiles.tab.${d}`) }))}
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

      {profiles.length === 0 ? (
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
}: {
  organizationId: string
  organizationName: string
  locale: Locale
}) {
  const [domain, setDomain] = useState<OrgProfileDomain>('crop')
  const [profiles, setProfiles] = useState<OrgProfileSummary[] | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')

  const load = useCallback(async (targetDomain: OrgProfileDomain) => {
    try {
      const rows = await api.listOrgProfiles(organizationId, targetDomain)
      setProfiles(rows)
    } catch (e) {
      setProfiles([])
      setError((e instanceof Error ? e.message : String(e)) || t(locale, 'ui.offline'))
    }
  }, [organizationId, locale])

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
    <ProfilesView
      organizationName={organizationName}
      domain={domain}
      profiles={profiles}
      locale={locale}
      busy={busy}
      error={error}
      notice={notice}
      onDomain={setDomain}
      onCopy={(p) => void run(async () => {
        await api.copyOrgProfile(organizationId, domain, p.profileId)
        setNotice(t(locale, 'profiles.copied'))
      })}
      onPublish={(id, body) => void run(async () => {
        await api.publishOrgProfileVersion(organizationId, domain, id, body)
        setNotice(t(locale, 'profiles.published'))
      })}
    />
  )
}
