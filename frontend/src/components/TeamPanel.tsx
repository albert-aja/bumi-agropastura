import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { makeIdempotencyKey } from '../lib/wizard'
import type { OrgMember, OrgTeam } from '../types/api'
import { SCOPE_TOKENS, toggleScope } from './TeamScopes'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, SkeletonLoader, TableCard } from './ui'

const ORG_ROLES = ['owner', 'manager', 'supervisor', 'field_operator'] as const
const FARM_ROLES = ['manager', 'supervisor', 'field_operator', 'vet', 'agronomist'] as const

const defaultScopesForRole = (role: string, fallback: string[]) => {
  if (role === 'vet') return ['livestock']
  if (role === 'agronomist') return ['crop', 'water']
  return fallback
}

const toIsoOrNull = (localValue: string): string | null => {
  if (!localValue.trim()) return null
  const d = new Date(localValue)
  return Number.isNaN(d.getTime()) ? null : d.toISOString()
}

const isExpired = (iso: string | null | undefined): boolean => {
  if (!iso) return false
  const tMs = new Date(iso).getTime()
  return !Number.isNaN(tMs) && tMs <= Date.now()
}

const formatDate = (iso: string, locale: Locale) => {
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? '—' : d.toLocaleDateString(locale)
}

const errorText = (e: unknown, locale: Locale) => {
  const msg = e instanceof Error ? e.message : String(e)
  if (msg.includes('LAST_OWNER_REQUIRED') || msg.toLowerCase().includes('last owner') || msg.toLowerCase().includes('at least one active owner')) {
    return t(locale, 'teamMgmt.lastOwnerError')
  }
  return msg || t(locale, 'ui.offline')
}

export function TeamView({
  team,
  locale,
  busy = false,
  error = '',
  notice = '',
  confirmingDeactivateId = null,
  onInvite,
  onRevokeInvite,
  onChangeRole,
  onRequestDeactivate,
  onConfirmDeactivate,
  onCancelDeactivate,
  onReactivate,
  onSaveFarmAssignment,
}: {
  team: OrgTeam
  locale: Locale
  busy?: boolean
  error?: string
  notice?: string
  confirmingDeactivateId?: string | null
  onInvite: (body: { email: string; orgRole: string; farmId: string; farmRole: string; scopes: string[]; expiresAt: string | null }) => void
  onRevokeInvite: (inviteId: string) => void
  onChangeRole: (userId: string, orgRole: string) => void
  onRequestDeactivate: (userId: string) => void
  onConfirmDeactivate: (userId: string) => void
  onCancelDeactivate: () => void
  onReactivate: (userId: string) => void
  onSaveFarmAssignment: (userId: string, farmId: string, body: { role: string; scopes: string[]; active: boolean; expiresAt?: string | null }) => void
}) {
  const [email, setEmail] = useState('')
  const [orgRole, setOrgRole] = useState<string>('field_operator')
  const [farmId, setFarmId] = useState('')
  const [farmRole, setFarmRole] = useState<string>('field_operator')
  const [scopes, setScopes] = useState<string[]>(['all'])
  const [inviteExpiresAt, setInviteExpiresAt] = useState('')
  const [expandedUserId, setExpandedUserId] = useState<string | null>(null)
  const [assignFarmId, setAssignFarmId] = useState('')
  const [assignRole, setAssignRole] = useState<string>('field_operator')
  const [assignScopes, setAssignScopes] = useState<string[]>(['all'])
  const [assignExpiresAt, setAssignExpiresAt] = useState('')

  const confirming = confirmingDeactivateId
    ? team.members.find((m) => m.userId === confirmingDeactivateId)
    : undefined

  const submitInvite = (e: FormEvent) => {
    e.preventDefault()
    if (!email.trim()) return
    onInvite({
      email: email.trim(),
      orgRole,
      farmId,
      farmRole,
      scopes,
      expiresAt: farmId ? toIsoOrNull(inviteExpiresAt) : null,
    })
    setEmail('')
    setFarmId('')
    setScopes(['all'])
    setInviteExpiresAt('')
  }

  return (
    <section className="page space-y-6">
      <SectionHeader
        title={t(locale, 'teamMgmt.heading')}
        description={t(locale, 'teamMgmt.orgSubtitle', { org: team.organizationName })}
      />
      <p className="muted text-sm">{t(locale, 'teamMgmt.intro')}</p>
      {error && <Notice tone="error">{error}</Notice>}
      {notice && <Card><p role="status" className="text-sm font-medium">{notice}</p></Card>}

      {confirming && (
        <Card>
          <div className="space-y-3">
            <Notice tone="warn">
              {t(locale, 'teamMgmt.confirmDeactivate', {
                name: confirming.displayName ?? confirming.email ?? confirming.userId,
              })}
            </Notice>
            <div className="flex flex-wrap gap-2">
              <Button variant="primary" disabled={busy} onClick={() => onConfirmDeactivate(confirming.userId)}>
                {t(locale, 'teamMgmt.confirmAction')}
              </Button>
              <Button disabled={busy} onClick={onCancelDeactivate}>
                {t(locale, 'common.cancel')}
              </Button>
            </div>
          </div>
        </Card>
      )}

      <Card>
        <SectionHeader title={t(locale, 'teamMgmt.inviteHeading')} />
        <form className="form-grid" onSubmit={submitInvite}>
          <label>
            {t(locale, 'teamMgmt.email')}
            <input type="email" required value={email} onChange={(e) => setEmail(e.target.value)} />
          </label>
          <label>
            {t(locale, 'teamMgmt.orgRole')}
            <select value={orgRole} onChange={(e) => setOrgRole(e.target.value)}>
              {ORG_ROLES.map((r) => (
                <option key={r} value={r}>{t(locale, `role.${r}`)}</option>
              ))}
            </select>
          </label>
          <label>
            {t(locale, 'teamMgmt.farmOptional')}
            <select value={farmId} onChange={(e) => setFarmId(e.target.value)}>
              <option value="">{t(locale, 'teamMgmt.noInitialFarm')}</option>
              {team.farms.map((f) => (
                <option key={f.farmId} value={f.farmId}>{f.name} ({f.code})</option>
              ))}
            </select>
          </label>
          {farmId && (
            <>
              <label>
                {t(locale, 'teamMgmt.farmRole')}
                <select
                  value={farmRole}
                  onChange={(e) => {
                    const next = e.target.value
                    setFarmRole(next)
                    setScopes((cur) => defaultScopesForRole(next, cur))
                  }}
                >
                  {FARM_ROLES.map((r) => (
                    <option key={r} value={r}>{t(locale, `role.${r}`)}</option>
                  ))}
                </select>
              </label>
              <label>
                {t(locale, 'teamMgmt.expiresAt')}
                <input
                  type="datetime-local"
                  value={inviteExpiresAt}
                  onChange={(e) => setInviteExpiresAt(e.target.value)}
                />
              </label>
              {(farmRole === 'vet' || farmRole === 'agronomist') && (
                <p className="muted col-span-full text-xs">
                  {t(locale, farmRole === 'vet' ? 'teamMgmt.roleHint.vet' : 'teamMgmt.roleHint.agronomist')}
                </p>
              )}
              <p className="muted col-span-full text-xs">{t(locale, 'teamMgmt.roleHint.examples')}</p>
              <div className="col-span-full space-y-1">
                <div className="text-xs font-medium">{t(locale, 'teamMgmt.scopes')}</div>
                <div className="flex flex-wrap gap-x-4 gap-y-1">
                  {SCOPE_TOKENS.map((s) => (
                    <label key={s} className="inline-flex items-center gap-1 text-xs">
                      <input
                        type="checkbox"
                        checked={scopes.includes(s)}
                        onChange={() => setScopes((cur) => toggleScope(cur, s))}
                      />
                      {t(locale, `team.scope.${s}`)}
                    </label>
                  ))}
                </div>
              </div>
            </>
          )}
          <Button type="submit" variant="primary" disabled={busy || !email.trim()}>
            {t(locale, 'teamMgmt.submitInvite')}
          </Button>
        </form>
      </Card>

      <div className="space-y-3">
        <SectionHeader title={t(locale, 'teamMgmt.membersHeading')} />
        {team.members.length === 0 ? (
          <EmptyState>{t(locale, 'teamMgmt.noMembers')}</EmptyState>
        ) : (
          <TableCard>
            <thead>
              <tr>
                <th>{t(locale, 'teamMgmt.col.member')}</th>
                <th>{t(locale, 'teamMgmt.col.orgRole')}</th>
                <th>{t(locale, 'teamMgmt.col.status')}</th>
                <th>{t(locale, 'teamMgmt.col.farms')}</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {team.members.map((m: OrgMember) => {
                const isExpanded = expandedUserId === m.userId
                const orgWide = m.orgRole === 'owner' || m.orgRole === 'manager'
                return (
                  <tr key={m.userId}>
                    <td>
                      <div className="font-semibold">{m.displayName ?? t(locale, 'team.unnamed')}</div>
                      <div className="muted text-xs">{m.email ?? m.userId}</div>
                    </td>
                    <td>
                      <select
                        aria-label={t(locale, 'teamMgmt.col.orgRole')}
                        value={m.orgRole}
                        disabled={busy || !m.active}
                        onChange={(e) => onChangeRole(m.userId, e.target.value)}
                      >
                        {ORG_ROLES.map((r) => (
                          <option key={r} value={r}>{t(locale, `role.${r}`)}</option>
                        ))}
                      </select>
                    </td>
                    <td>
                      <Badge tone={m.active ? 'ok' : 'flag'}>
                        {t(locale, m.active ? 'teamMgmt.status.active' : 'teamMgmt.status.revoked')}
                      </Badge>
                    </td>
                    <td>
                      {orgWide ? (
                        <span className="muted text-xs">{t(locale, 'teamMgmt.allFarmsIncluded')}</span>
                      ) : (
                        <div className="space-y-2">
                          {m.farmAssignments.length === 0 ? (
                            <span className="muted text-xs">{t(locale, 'teamMgmt.noFarmsAssigned')}</span>
                          ) : (
                            <div className="space-y-1">
                              {m.farmAssignments.map((fa) => {
                                const expired = isExpired(fa.expiresAt)
                                return (
                                  <div key={fa.farmId} className="flex flex-wrap items-center gap-2 text-xs">
                                    <strong>{fa.farmName}</strong>
                                    <Badge tone={fa.active && !expired ? 'ok' : 'flag'}>{t(locale, `role.${fa.role}`)}</Badge>
                                    {fa.expiresAt && (
                                      <Badge tone={expired ? 'flag' : 'warn'}>
                                        {expired
                                          ? t(locale, 'teamMgmt.expiredBadge')
                                          : t(locale, 'teamMgmt.expiresBadge', { date: formatDate(fa.expiresAt, locale) })}
                                      </Badge>
                                    )}
                                    <span className="muted">{fa.scopes.map((s) => t(locale, `team.scope.${s}`)).join(', ')}</span>
                                    {fa.active && m.active && (
                                      <Button
                                        variant="secondary"
                                        disabled={busy}
                                        onClick={() => onSaveFarmAssignment(m.userId, fa.farmId, { role: fa.role, scopes: fa.scopes, active: false, expiresAt: fa.expiresAt ?? null })}
                                      >
                                        {t(locale, 'teamMgmt.action.removeFarm')}
                                      </Button>
                                    )}
                                  </div>
                                )
                              })}
                            </div>
                          )}
                          {m.active && (
                            <Button
                              variant="secondary"
                              disabled={busy}
                              onClick={() => {
                                setExpandedUserId(isExpanded ? null : m.userId)
                                setAssignFarmId(team.farms[0]?.farmId ?? '')
                                setAssignRole('field_operator')
                                setAssignScopes(['all'])
                                setAssignExpiresAt('')
                              }}
                            >
                              {t(locale, 'teamMgmt.action.assignFarm')}
                            </Button>
                          )}
                          {isExpanded && m.active && (
                            <div className="mt-2 space-y-2 rounded border p-2">
                              <div className="flex flex-wrap gap-2">
                                <select value={assignFarmId} onChange={(e) => setAssignFarmId(e.target.value)}>
                                  {team.farms.map((f) => (
                                    <option key={f.farmId} value={f.farmId}>{f.name}</option>
                                  ))}
                                </select>
                                <select
                                  value={assignRole}
                                  onChange={(e) => {
                                    const next = e.target.value
                                    setAssignRole(next)
                                    setAssignScopes((cur) => defaultScopesForRole(next, cur))
                                  }}
                                >
                                  {FARM_ROLES.map((r) => (
                                    <option key={r} value={r}>{t(locale, `role.${r}`)}</option>
                                  ))}
                                </select>
                                <input
                                  type="datetime-local"
                                  aria-label={t(locale, 'teamMgmt.expiresAt')}
                                  value={assignExpiresAt}
                                  onChange={(e) => setAssignExpiresAt(e.target.value)}
                                />
                              </div>
                              {(assignRole === 'vet' || assignRole === 'agronomist') && (
                                <p className="muted text-xs">
                                  {t(locale, assignRole === 'vet' ? 'teamMgmt.roleHint.vet' : 'teamMgmt.roleHint.agronomist')}
                                </p>
                              )}
                              <div className="flex flex-wrap gap-x-3 gap-y-1">
                                {SCOPE_TOKENS.map((s) => (
                                  <label key={s} className="inline-flex items-center gap-1 text-xs">
                                    <input
                                      type="checkbox"
                                      checked={assignScopes.includes(s)}
                                      onChange={() => setAssignScopes((cur) => toggleScope(cur, s))}
                                    />
                                    {t(locale, `team.scope.${s}`)}
                                  </label>
                                ))}
                              </div>
                              <Button
                                variant="primary"
                                disabled={busy || !assignFarmId}
                                onClick={() => {
                                  onSaveFarmAssignment(m.userId, assignFarmId, {
                                    role: assignRole,
                                    scopes: assignScopes,
                                    active: true,
                                    expiresAt: toIsoOrNull(assignExpiresAt),
                                  })
                                  setExpandedUserId(null)
                                }}
                              >
                                {t(locale, 'teamMgmt.action.saveFarm')}
                              </Button>
                            </div>
                          )}
                        </div>
                      )}
                    </td>
                    <td>
                      {m.active ? (
                        <Button variant="secondary" disabled={busy} onClick={() => onRequestDeactivate(m.userId)}>
                          {t(locale, 'teamMgmt.action.deactivate')}
                        </Button>
                      ) : (
                        <Button variant="primary" disabled={busy} onClick={() => onReactivate(m.userId)}>
                          {t(locale, 'teamMgmt.action.reactivate')}
                        </Button>
                      )}
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </TableCard>
        )}
      </div>

      <div className="space-y-3">
        <SectionHeader title={t(locale, 'teamMgmt.pendingHeading')} />
        {team.pendingInvites.length === 0 ? (
          <EmptyState>{t(locale, 'teamMgmt.noPending')}</EmptyState>
        ) : (
          <TableCard>
            <thead>
              <tr>
                <th>{t(locale, 'teamMgmt.col.email')}</th>
                <th>{t(locale, 'teamMgmt.col.orgRole')}</th>
                <th>{t(locale, 'teamMgmt.col.farm')}</th>
                <th>{t(locale, 'teamMgmt.scopes')}</th>
                <th>{t(locale, 'teamMgmt.col.created')}</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {team.pendingInvites.map((inv) => (
                <tr key={inv.id}>
                  <td className="font-medium">{inv.email}</td>
                  <td>{t(locale, `role.${inv.orgRole}`)}</td>
                  <td className="muted text-xs">{inv.farmName ?? '—'}</td>
                  <td className="muted text-xs">{inv.scopes.map((s) => t(locale, `team.scope.${s}`)).join(', ')}</td>
                  <td className="muted text-xs">{formatDate(inv.createdAt, locale)}</td>
                  <td>
                    <Button variant="secondary" disabled={busy} onClick={() => onRevokeInvite(inv.id)}>
                      {t(locale, 'teamMgmt.action.revoke')}
                    </Button>
                  </td>
                </tr>
              ))}
            </tbody>
          </TableCard>
        )}
      </div>
    </section>
  )
}

export default function TeamPanel({ organizationId, locale }: { organizationId: string; locale: Locale }) {
  const [team, setTeam] = useState<OrgTeam | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [confirmingDeactivateId, setConfirmingDeactivateId] = useState<string | null>(null)

  const load = useCallback(async () => {
    try {
      const data = await api.getOrgTeam(organizationId)
      setTeam(data)
    } catch (e) {
      setError(errorText(e, locale))
    }
  }, [organizationId, locale])

  useEffect(() => {
    void load()
  }, [load])

  const run = async (work: () => Promise<void>) => {
    setBusy(true)
    setError('')
    setNotice('')
    try {
      await work()
      await load()
    } catch (e) {
      setError(errorText(e, locale))
    } finally {
      setBusy(false)
    }
  }

  if (!team) {
    return (
      <section className="page">
        {error ? <Notice tone="error">{error}</Notice> : <SkeletonLoader rows={5} label={t(locale, 'ui.loading')} />}
      </section>
    )
  }

  return (
    <TeamView
      team={team}
      locale={locale}
      busy={busy}
      error={error}
      notice={notice}
      confirmingDeactivateId={confirmingDeactivateId}
      onInvite={(body) => void run(async () => {
        if (body.expiresAt && isExpired(body.expiresAt)) {
          setError(t(locale, 'teamMgmt.expiresPastError'))
          return
        }
        const res = await api.inviteOrgMember(
          organizationId,
          {
            email: body.email,
            orgRole: body.orgRole,
            farmId: body.farmId || null,
            farmRole: body.farmId ? body.farmRole : null,
            scopes: body.farmId ? body.scopes : ['all'],
            expiresAt: body.expiresAt,
          },
          makeIdempotencyKey(),
        )
        setNotice(t(locale, res.outcome === 'added_existing_user' ? 'teamMgmt.addedExisting' : 'teamMgmt.invitePending'))
      })}
      onRevokeInvite={(id) => void run(() => api.revokeOrgInvite(organizationId, id))}
      onChangeRole={(userId, orgRole) => void run(() => api.updateOrgMember(organizationId, userId, { orgRole }))}
      onRequestDeactivate={(userId) => setConfirmingDeactivateId(userId)}
      onConfirmDeactivate={(userId) => void run(async () => {
        await api.updateOrgMember(organizationId, userId, { active: false })
        setConfirmingDeactivateId(null)
      })}
      onCancelDeactivate={() => setConfirmingDeactivateId(null)}
      onReactivate={(userId) => void run(() => api.updateOrgMember(organizationId, userId, { active: true }))}
      onSaveFarmAssignment={(userId, farmId, body) => void run(() => api.upsertMemberFarmAssignment(organizationId, userId, farmId, body))}
    />
  )
}
