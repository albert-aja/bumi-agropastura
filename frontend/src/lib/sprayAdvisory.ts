import { addDays } from './dates'
import type { WeatherForecastDayDto, WeatherForecastHourDto } from '../types/api'

/**
 * PLACEHOLDER thresholds, pending agronomist confirmation. They are advisory guidance only,
 * never a diagnosis and never a control signal.
 */
export const SPRAY_LIMITS = {
  /** Max daily or hourly wind at or above this drifts spray off target. */
  windKmh: 15,
  /** Total rain in the wash-off window (or daily fallback) at or above this can wash off a fresh application. */
  washOffMm: 1,
  /** Rain probability at or above this can wash off a fresh application. */
  washOffProbPct: 60,
  /** A "good window" needs rain chance below this. */
  goodProbPct: 40,
  /** Sub-6-hour wash-off and drift look-ahead when hourly forecast slots are available. */
  washOffWindowHours: 6,
} as const

export type SprayFlag = 'good' | 'wind' | 'rain'
export type SprayBasis = 'hourly_6h' | 'daily'
export interface SprayAdvisoryResult {
  flags: SprayFlag[]
  basis: SprayBasis
}

const HOUR_MS = 3_600_000

const rainy = (d: WeatherForecastDayDto) =>
  (d.rainMm != null && d.rainMm >= SPRAY_LIMITS.washOffMm) ||
  (d.rainProbPct != null && d.rainProbPct >= SPRAY_LIMITS.washOffProbPct)

/**
 * Detailed spray and fertilizer timing advisory.
 * Prefers the next 6 exact UTC hourly slots starting at the current hour (`hourly_6h`).
 * When no slot matches (no hourly sync or stale cache), falls back to daily today + tomorrow (`daily`).
 * Values the provider did not send are never read as calm or dry, so a gap can add a warning
 * but can never produce "good window".
 */
export function sprayAdvisoryDetail(
  days: WeatherForecastDayDto[],
  todayDate: string,
  hours?: WeatherForecastHourDto[],
  now = new Date(),
): SprayAdvisoryResult {
  if (hours && hours.length > 0) {
    const startMs = Math.floor(now.getTime() / HOUR_MS) * HOUR_MS
    const byTime = new Map<number, WeatherForecastHourDto>()
    for (const h of hours) {
      const ms = Date.parse(h.time)
      if (!Number.isNaN(ms)) byTime.set(ms, h)
    }
    const matched: WeatherForecastHourDto[] = []
    for (let k = 0; k < SPRAY_LIMITS.washOffWindowHours; k++) {
      const slot = byTime.get(startMs + k * HOUR_MS)
      if (slot) matched.push(slot)
    }
    if (matched.length > 0) {
      const flags: SprayFlag[] = []
      const windy = matched.some((h) => h.windKmh != null && h.windKmh >= SPRAY_LIMITS.windKmh)
      let rainSum: number | null = null
      for (const h of matched) {
        if (h.rainMm != null) rainSum = (rainSum ?? 0) + h.rainMm
      }
      const probWashOff = matched.some((h) => h.rainProbPct != null && h.rainProbPct >= SPRAY_LIMITS.washOffProbPct)
      const washOff = (rainSum != null && rainSum >= SPRAY_LIMITS.washOffMm) || probWashOff
      if (windy) flags.push('wind')
      if (washOff) flags.push('rain')
      const complete =
        matched.length === SPRAY_LIMITS.washOffWindowHours &&
        matched.every((h) => h.windKmh != null && h.rainMm != null && h.rainProbPct != null)
      const calmAndDry =
        complete && !windy && !washOff && matched.every((h) => h.rainProbPct! < SPRAY_LIMITS.goodProbPct)
      if (calmAndDry) flags.push('good')
      return { flags, basis: 'hourly_6h' }
    }
  }

  const today = days.find((d) => d.date === todayDate)
  const tomorrow = days.find((d) => d.date === addDays(todayDate, 1))
  if (!today) return { flags: [], basis: 'daily' }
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
  return { flags, basis: 'daily' }
}

/**
 * Badges for spraying or spreading in the next 6 hours (when hourly data matches) or today/tomorrow.
 */
export function sprayAdvisory(
  days: WeatherForecastDayDto[],
  todayDate: string,
  hours?: WeatherForecastHourDto[],
  now = new Date(),
): SprayFlag[] {
  return sprayAdvisoryDetail(days, todayDate, hours, now).flags
}
