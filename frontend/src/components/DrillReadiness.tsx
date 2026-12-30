import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale, type TranslationKey } from '../i18n'
import { fmtDate } from '../lib/locale'
import type { MemberReadiness } from '../types/api'
import { Badge, Card, EmptyState, Notice, SectionHeader, TableCard } from './ui'

const KNOWN_DRILL_KEYS: Record<string, TranslationKey> = {
  safe_spraying: 'drills.safe_spraying',
  smart_feeding: 'drills.smart_feeding',
  heat_withdrawal: 'drills.heat_withdrawal',
  palm_ripeness: 'drills.palm_ripeness',
  pond_water: 'drills.pond_water',
  honest_records: 'drills.honest_records',
  cocoa_coffee_fermentation: 'drills.cocoa_coffee_fermentation',
  paddy_drying: 'drills.paddy_drying',
  carcass_chilling: 'drills.carcass_chilling',
  compost_turning: 'drills.compost_turning',
}

function drillLabel(locale: Locale, drillId: string): string {
  const key = KNOWN_DRILL_KEYS[drillId]
  return key ? t(locale, key) : t(locale, 'drills.other')
}

export function DrillReadinessView({ members, locale }: { members: MemberReadiness[]; locale: Locale }) {
  const sharingMembers = members.filter((m) => m.sharing)
  const sharingCount = sharingMembers.length

  if (sharingCount === 0) {
    return (
      <div className="space-y-4">
        <Notice tone="warn">{t(locale, 'drills.coachingNote')}</Notice>
        <EmptyState>
          <p className="font-semibold">{t(locale, 'drills.emptyTitle')}</p>
          <p className="text-sm opacity-80">{t(locale, 'drills.emptyBody')}</p>
        </EmptyState>
      </div>
    )
  }

  const coverage = Object.keys(KNOWN_DRILL_KEYS)
    .map((drillId) => ({
      drillId,
      count: sharingMembers.filter((m) => m.badges.some((b) => b.drillId === drillId)).length,
    }))
    .filter((row) => row.count > 0)

  return (
    <div className="space-y-4">
      <Notice tone="warn">{t(locale, 'drills.coachingNote')}</Notice>

      {coverage.length > 0 && (
        <Card>
          <SectionHeader title={t(locale, 'drills.coverageTitle')} />
          <div className="space-y-2">
            {coverage.map((row) => (
              <div key={row.drillId} className="flex items-center justify-between gap-3 text-sm">
                <span>{drillLabel(locale, row.drillId)}</span>
                <span className="font-semibold tabular-nums">
                  {t(locale, 'drills.coverageOf', { count: row.count, sharing: sharingCount })}
                </span>
              </div>
            ))}
          </div>
        </Card>
      )}

      <Card>
        <SectionHeader title={t(locale, 'drills.title')} />
        <TableCard>
          <table className="w-full text-sm">
          <thead>
            <tr>
              <th className="text-left">{t(locale, 'drills.member')}</th>
              <th className="text-left">{t(locale, 'drills.status')}</th>
            </tr>
          </thead>
          <tbody>
            {members.map((member) => (
              <tr key={member.userId}>
                <td className="font-medium align-top">{member.displayName ?? '—'}</td>
                <td>
                  {!member.sharing ? (
                    <Badge tone="neutral">{t(locale, 'drills.notShared')}</Badge>
                  ) : member.badges.length === 0 ? (
                    <span className="text-xs opacity-70">{t(locale, 'drills.noBadgesYet')}</span>
                  ) : (
                    <div className="flex flex-wrap gap-2">
                      {member.badges.map((badge) => (
                        <Badge key={`${member.userId}-${badge.drillId}`} tone="ok">
                          {drillLabel(locale, badge.drillId)} · {fmtDate(badge.lastPractisedAt, locale)}
                        </Badge>
                      ))}
                    </div>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
        </TableCard>
      </Card>
    </div>
  )
}

export default function DrillReadinessPanel({ farmId, locale }: { farmId: string; locale: Locale }) {
  const [members, setMembers] = useState<MemberReadiness[]>([])
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(true)

  useEffect(() => {
    let active = true
    setLoading(true)
    setError('')
    api.drillReadiness(farmId)
      .then((rows) => { if (active) setMembers(rows) })
      .catch((e: unknown) => { if (active) setError(e instanceof Error ? e.message : String(e)) })
      .finally(() => { if (active) setLoading(false) })
    return () => { active = false }
  }, [farmId])

  if (error) return <Notice tone="error">{error}</Notice>
  if (loading) return null
  return <DrillReadinessView members={members} locale={locale} />
}
