import type { Alert, ZoneSummary } from '../types/api'

// Codes raised by the water-balance run, which is the run a zone summary points at.
// DATA_INCOMPLETE is left out: an incomplete run is never the latest accepted one.
const WATER_BALANCE_CODES = new Set([
  'WATER_STRESS', 'BELOW_WILTING_POINT', 'WATERLOGGING_RISK', 'SENSOR_DRIFT', 'HEAT_STRESS', 'OPENING_STALE',
  'IRRIGATION_AFTER_CUTOFF', 'IRRIGATION_DEVIATES_FROM_PLAN', 'LOW_MOISTURE_WARN', 'CRITICAL_DEFICIT',
  'SATURATION_RISK', 'SUSPECT_CLOG_OR_LEAK', 'MOISTURE_DROP_ANOMALY', 'KE_SINGLE_KC_FALLBACK',
])

type Carried = { runId?: unknown; latestRunId?: unknown }

/**
 * The calculation run behind an alert, or null when it cannot be known. A run id on the alert wins.
 * The alert list sends none today, so a water alert falls back to its zone's latest run, but only
 * when that run is from the day the alert was last seen.
 */
export function alertRunId(alert: Alert, zone?: ZoneSummary): string | null {
  const own = alert as Alert & Carried
  const details = (alert.details ?? {}) as Carried
  const carried = [own.latestRunId, own.runId, details.latestRunId, details.runId].find((v) => typeof v === 'string' && v)
  if (carried) return carried as string
  if (!zone || zone.id !== alert.zoneId || !WATER_BALANCE_CODES.has(alert.code)) return null
  return zone.latestSnapshotDate === alert.lastSeenDate ? zone.latestRunId : null
}
