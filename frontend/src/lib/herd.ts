import type { Alert, AnimalGroup, GroupAnalytics, PenAnalytics, Role } from '../types/api'
import { atLeast } from './roles'

export const SPECIES = ['cattle', 'buffalo', 'goat', 'sheep', 'pig', 'poultry', 'fish', 'bee', 'other']
export const LIVESTOCK_OUTPUT_PRODUCTS = ['milk', 'egg', 'wool', 'honey', 'beeswax', 'live_animal'] as const
export const WITHDRAWAL_CONFLICT = 'RETROACTIVE_WITHDRAWAL_CONFLICT'

/** Changes need supervisor or higher and the livestock scope; the server enforces the same. */
export const canManageHerds = (role: Role | undefined, scopes: string[]) =>
  atLeast(role, 'supervisor') && (scopes.includes('all') || scopes.includes('livestock'))

/** A late record showed that produce left during a withdrawal: on the herd itself or one its animals moved to. */
export const hasWithdrawalConflict = (groupId: string, alerts: Alert[]) => alerts.some((a) => {
  if (a.code !== WITHDRAWAL_CONFLICT) return false
  const d = a.details as { groupId?: string; downstreamGroupIds?: string[] } | null
  return d?.groupId === groupId || (d?.downstreamGroupIds ?? []).includes(groupId)
})

export const penIsHot = (pen: PenAnalytics | undefined) =>
  ((pen?.thi?.hoursMild ?? 0) + (pen?.thi?.hoursCritical ?? 0)) > 0

export type RationState = 'nodata' | 'alert' | 'incomplete' | 'ok'

export function rationState(row: GroupAnalytics | undefined): RationState {
  if (row && row.activeCodes.length > 0) return 'alert'
  if (!row?.runId) return 'nodata'
  return row.status === 'incomplete' ? 'incomplete' : 'ok'
}

export interface HerdKpiValues {
  herds: number | null
  heads: number | null
  held: number | null
  alerting: number | null
}

/** Null means "no data" and is shown as a dash: an empty list is not a measured zero. */
export function herdKpis(groups: AnimalGroup[], analytics: GroupAnalytics[], pens: PenAnalytics[],
  alerts: Alert[]): HerdKpiValues {
  const active = groups.filter((g) => g.headCount > 0)
  if (groups.length === 0) return { herds: null, heads: null, held: null, alerting: null }
  const judged = analytics.some((a) => a.runId !== null) || pens.some((p) => p.thi !== null)
  return {
    herds: active.length,
    heads: active.reduce((sum, g) => sum + g.headCount, 0),
    held: active.filter((g) => g.quarantined || g.withdrawalUntil !== null || hasWithdrawalConflict(g.id, alerts)).length,
    alerting: judged ? active.filter((g) => rationState(analytics.find((a) => a.groupId === g.id)) === 'alert'
      || penIsHot(pens.find((p) => p.penId === g.penId))).length : null,
  }
}
