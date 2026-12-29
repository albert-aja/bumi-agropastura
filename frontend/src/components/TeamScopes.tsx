import { useCallback, useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import type { Member } from '../types/api'
import { Button, EmptyState, Notice, SectionHeader, TableCard } from './ui'
import { formatEnumLabel } from '../lib/format'

/** Same list as the ck_fm_scopes constraint and MemberService.SCOPE_TOKENS. */
export const SCOPE_TOKENS = [
  'all', 'crop', 'livestock', 'inventory', 'equipment', 'post_production', 'commerce',
  'water', 'sensors', 'map', 'field_ops', 'aquaculture', 'bioconversion',
] as const

/** Only supervisors and field operators carry a scope list; owners and managers hold everything. */
export const canEditScopes = (m: Member) => m.role === 'supervisor' || m.role === 'field_operator'

/** Ticking `all` clears the rest; ticking another scope drops `all`; the list is never left empty. */
export function toggleScope(current: string[], token: string): string[] {
  if (token === 'all') return current.includes('all') ? current : ['all']
  const base = current.filter((s) => s !== 'all')
  const next = base.includes(token) ? base.filter((s) => s !== token) : [...base, token]
  return next.length === 0 ? current : next
}

export default function TeamScopes({ farmId, locale }: { farmId: string; locale: Locale }) {
  const [members, setMembers] = useState<Member[] | null>(null)
  const [draft, setDraft] = useState<Record<string, string[]>>({})
  const [busy, setBusy] = useState<string | null>(null)
  const [err, setErr] = useState('')

  const load = useCallback(() => {
    api.members(farmId).then((rows) => { setMembers(rows); setDraft({}) })
      .catch((e: unknown) => { setMembers([]); setErr(e instanceof Error ? e.message : String(e)) })
  }, [farmId])
  useEffect(() => { load() }, [load])

  const save = async (m: Member) => {
    setBusy(m.userId); setErr('')
    try {
      const saved = await api.setMemberScopes(farmId, m.userId, draft[m.userId] ?? m.scopes)
      setMembers((rows) => (rows ?? []).map((r) => (r.userId === saved.userId ? saved : r)))
      setDraft((d) => { const { [m.userId]: _drop, ...rest } = d; return rest })
    } catch (e) {
      setErr(e instanceof Error ? e.message : String(e))
    } finally { setBusy(null) }
  }

  const rows = (members ?? []).filter(canEditScopes)
  return (
    <div className="mb-6">
      <SectionHeader title={t(locale, 'team.heading')} description={t(locale, 'team.hint')} />
      {err && <Notice tone="error">{err}</Notice>}
      {members && rows.length === 0 && <EmptyState>{t(locale, 'team.empty')}</EmptyState>}
      {rows.length > 0 && (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'team.colMember')}</th>
              <th>{t(locale, 'team.colRole')}</th>
              <th>{t(locale, 'team.colScopes')}</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {rows.map((m) => {
              const value = draft[m.userId] ?? m.scopes
              const dirty = draft[m.userId] !== undefined
              return (
                <tr key={m.userId}>
                  <td>{m.displayName ?? t(locale, 'team.unnamed')}</td>
                  <td>{formatEnumLabel(m.role, locale)}</td>
                  <td>
                    <div className="flex flex-wrap gap-x-4 gap-y-1">
                      {SCOPE_TOKENS.map((s) => (
                        <label key={s} className="inline-flex items-center gap-1">
                          <input type="checkbox" checked={value.includes(s)}
                            onChange={() => setDraft((d) => ({ ...d, [m.userId]: toggleScope(value, s) }))} />
                          {t(locale, `team.scope.${s}`)}
                        </label>
                      ))}
                    </div>
                  </td>
                  <td>
                    <Button variant="primary" disabled={!dirty || busy === m.userId} onClick={() => void save(m)}>
                      {t(locale, 'common.save')}
                    </Button>
                  </td>
                </tr>
              )
            })}
          </tbody>
        </TableCard>
      )}
    </div>
  )
}
