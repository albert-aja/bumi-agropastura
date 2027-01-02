import { useEffect, useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtDate } from '../../lib/locale'
import type { CycleHistoryRow, CycleMetric, Farm } from '../../types/api'
import { Card, Notice, SectionHeader } from '../ui'
import { amount, LABELS } from './CycleScorecard'

/** How the past cycles of one profile went, to inform the next profile version. Read only. */
export default function ProfileCycleHistory({ farms, kind, profiles, locale }: {
  farms: Farm[]
  kind: 'crop' | 'species' | 'aqua'
  profiles: { profileId: string; code: string; name: string }[]
  locale: Locale
}) {
  const [farmPick, setFarmPick] = useState('')
  const [profilePick, setProfilePick] = useState('')
  const [loaded, setLoaded] = useState<{ key: string; rows: CycleHistoryRow[] } | null>(null)
  const [error, setError] = useState('')
  const farmId = farms.find((f) => f.id === farmPick)?.id ?? farms[0]?.id
  const profileId = profiles.find((p) => p.profileId === profilePick)?.profileId ?? profiles[0]?.profileId
  const key = `${farmId}:${kind}:${profileId}`

  useEffect(() => {
    if (!farmId || !profileId) return
    let live = true
    setError('')
    api.cycleHistory(farmId, kind, profileId)
      .then((rows) => { if (live) setLoaded({ key, rows }) })
      .catch((e: Error) => { if (live) setError(e.message) })
    return () => { live = false }
  }, [farmId, kind, profileId, key])

  if (!farmId || !profileId) return null
  const rows = loaded?.key === key ? loaded.rows : null
  const averages = (Object.keys(LABELS) as CycleMetric['key'][]).flatMap((metric) => {
    const values = (rows ?? []).flatMap((r) => r.metrics.find((m) => m.key === metric)?.actual ?? [])
    if (values.length === 0) return []
    const mean = values.reduce((sum, v) => sum + v, 0) / values.length
    const round = metric === 'fcr' ? mean : Math.round(mean * 10) / 10
    return [{ metric, value: amount(metric, round, locale), n: values.length }]
  })

  return (
    <Card className="space-y-3 mx-4 mb-4">
      <SectionHeader title={t(locale, 'cycle.history.title')} description={t(locale, 'cycle.history.help')} />
      <div className="form-grid">
        <label>
          {t(locale, 'cycle.history.farm')}
          <select value={farmId} onChange={(e) => setFarmPick(e.target.value)}>
            {farms.map((f) => <option key={f.id} value={f.id}>{f.name}</option>)}
          </select>
        </label>
        <label>
          {t(locale, 'cycle.history.profile')}
          <select value={profileId} onChange={(e) => setProfilePick(e.target.value)}>
            {profiles.map((p) => <option key={p.profileId} value={p.profileId}>{p.code} · {p.name}</option>)}
          </select>
        </label>
      </div>
      {error && <Notice tone="error">{error}</Notice>}
      {rows?.length === 0 && <p className="muted text-sm">{t(locale, 'cycle.history.none')}</p>}
      {averages.map((a) => (
        <div key={a.metric} className="text-sm">
          {t(locale, a.n === 1 ? 'cycle.history.averageOne' : 'cycle.history.average',
            { metric: t(locale, LABELS[a.metric]), value: a.value, n: a.n })}
        </div>
      ))}
      {rows && rows.length > 0 && (
        <ul className="stack gap-1">
          {rows.map((r) => (
            <li key={`${r.subjectType}:${r.subjectId}`} className="text-sm">
              <strong>{r.label}</strong> · {fmtDate(r.endedOn, locale)}
              {r.profileVersion != null && <> · {t(locale, 'cycle.history.version', { n: r.profileVersion })}</>}
              <div className="muted text-xs">
                {r.metrics.filter((m) => m.actual != null)
                  .map((m) => `${t(locale, LABELS[m.key])} ${amount(m.key, m.actual!, locale)}`).join(' · ')}
              </div>
            </li>
          ))}
        </ul>
      )}
    </Card>
  )
}
