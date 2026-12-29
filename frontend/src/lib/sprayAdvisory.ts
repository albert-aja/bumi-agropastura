import { addDays } from './dates'
import type { WeatherForecastDayDto } from '../types/api'

/**
 * PLACEHOLDER thresholds, pending agronomist confirmation. They are advisory guidance only,
 * never a diagnosis and never a control signal.
 */
export const SPRAY_LIMITS = {
  /** Max daily wind at or above this drifts spray off target. */
  windKmh: 15,
  /** A day with at least this much rain can wash off a fresh application. */
  washOffMm: 1,
  /** A day with at least this chance of rain can wash off a fresh application. */
  washOffProbPct: 60,
  /** A "good window" needs rain chance below this. */
  goodProbPct: 40,
} as const

export type SprayFlag = 'good' | 'wind' | 'rain'

const rainy = (d: WeatherForecastDayDto) =>
  (d.rainMm != null && d.rainMm >= SPRAY_LIMITS.washOffMm) ||
  (d.rainProbPct != null && d.rainProbPct >= SPRAY_LIMITS.washOffProbPct)

/**
 * Badges for spraying or spreading in the next day or so, from the cached daily forecast.
 * Days are matched by their farm-local date against `today` (a `yyyy-MM-dd` farm date), never by array
 * position, so a stale cache whose first day is already over yields no badge.
 * Wind uses today. Rain wash-off looks at today and tomorrow, because a daily forecast
 * cannot show a sub-6-hour window. A value the provider did not send is never read as calm
 * or dry, so a gap can add a warning but can never produce "good window".
 */
export function sprayAdvisory(days: WeatherForecastDayDto[], todayDate: string): SprayFlag[] {
  const today = days.find((d) => d.date === todayDate)
  const tomorrow = days.find((d) => d.date === addDays(todayDate, 1))
  if (!today) return []
  const flags: SprayFlag[] = []
  const windy = today.windMaxKmh != null && today.windMaxKmh >= SPRAY_LIMITS.windKmh
  const washOff = rainy(today) || (tomorrow != null && rainy(tomorrow))
  if (windy) flags.push('wind')
  if (washOff) flags.push('rain')
  const complete = today.windMaxKmh != null && today.rainMm != null && today.rainProbPct != null &&
    tomorrow != null && tomorrow.rainMm != null && tomorrow.rainProbPct != null
  const calmAndDry = complete && !windy && !washOff &&
    today.rainProbPct! < SPRAY_LIMITS.goodProbPct && tomorrow!.rainProbPct! < SPRAY_LIMITS.goodProbPct
  if (calmAndDry) flags.push('good')
  return flags
}
