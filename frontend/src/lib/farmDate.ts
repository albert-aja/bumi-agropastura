/** Today's YYYY-MM-DD on the farm's calendar; the browser's own day when the time zone is missing or unknown. */
export function farmTodayIso(timezone?: string | null, now: Date = new Date()): string {
  const parts = { year: 'numeric', month: '2-digit', day: '2-digit' } as const
  if (timezone) {
    try {
      return new Intl.DateTimeFormat('en-CA', { timeZone: timezone, ...parts }).format(now)
    } catch { /* unknown zone: fall back to the browser's day */ }
  }
  return new Intl.DateTimeFormat('en-CA', parts).format(now)
}
