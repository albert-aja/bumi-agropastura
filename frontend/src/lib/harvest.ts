import type { Locale } from '../i18n'
import type { Role } from '../types/api'
import type { View } from '../components/shell/AppShell'
import { atLeast } from './roles'

export const REASONS = ['miscount', 'spill', 'rotten', 'theft_suspected', 'other'] as const
export type Reason = (typeof REASONS)[number]

export function reasonText(reason: Reason, note: string): string {
  const clean = note.trim()
  return clean ? `${reason}: ${clean}` : reason
}

export function formatGap(pct: number | null, locale: Locale): string {
  if (pct == null || !Number.isFinite(pct)) return '–'
  return `${new Intl.NumberFormat(locale === 'id' ? 'id-ID' : 'en-US', {
    minimumFractionDigits: 1,
    maximumFractionDigits: 1,
    signDisplay: 'exceptZero',
  }).format(pct)}%`
}

export type TripStatus = 'calculating' | 'no_ticket' | 'no_bunch_weight' | 'check' | 'reviewed' | 'ok'

export function tripStatus(t: {
  calculating: boolean
  comparison: string
  beyondLimit: boolean
  alerts: { code: string; status: string }[]
}): TripStatus {
  if (t.calculating) return 'calculating'
  if (t.comparison === 'no_ticket') return 'no_ticket'
  if (t.comparison === 'no_bunch_weight') return 'no_bunch_weight'
  const liveGap = t.alerts.some(
    (a) => a.code === 'HARVEST_WEIGHT_GAP' && (a.status === 'OPEN' || a.status === 'ACKNOWLEDGED'),
  )
  if (liveGap) return 'check'
  if (t.beyondLimit) return 'reviewed'
  return 'ok'
}

export function viewsFor(views: readonly View[], role: Role | undefined): View[] {
  if (atLeast(role, 'supervisor')) return [...views]
  return views.filter((v) => v !== 'Harvest')
}
