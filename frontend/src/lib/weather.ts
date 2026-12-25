import type { WeatherForecastDayDto } from '../types/api'

export type WeatherKind = 'clear' | 'cloudy' | 'fog' | 'rain' | 'snow' | 'storm' | 'unknown'

/** WMO weather interpretation codes, grouped to what a farm cares about. */
export function weatherKind(code: number | null): WeatherKind {
  if (code == null) return 'unknown'
  if (code === 0) return 'clear'
  if (code <= 3) return 'cloudy'
  if (code <= 48) return 'fog'
  if ((code >= 71 && code <= 77) || code === 85 || code === 86) return 'snow'
  if (code >= 95) return 'storm'
  return 'rain'
}

/** Today plus tomorrow. A day without a value makes the total unknown, never a partial sum. */
export function lookAhead(days: WeatherForecastDayDto[]): { rainMm: number | null; et0Mm: number | null } {
  const two = days.slice(0, 2)
  const sum = (values: (number | null)[]) =>
    two.length < 2 || values.some((v) => v == null) ? null : Math.round(values.reduce<number>((a, v) => a + v!, 0) * 10) / 10
  return { rainMm: sum(two.map((d) => d.rainMm)), et0Mm: sum(two.map((d) => d.et0FaoMm)) }
}

const hours = (iso: string, now: Date) => (now.getTime() - new Date(iso).getTime()) / 3_600_000

export const hoursSince = (iso: string, now: Date) => Math.max(0, Math.floor(hours(iso, now)))

export const isStale = (iso: string, now: Date) => hours(iso, now) > 12
