/** Share of plant-available water, 0..1. Null when the reading or the soil limits are unknown. */
export function availableShare(closing: number | null | undefined, wp: number | null | undefined, fc: number | null | undefined): number | null {
  if (closing == null || wp == null || fc == null || fc <= wp) return null
  return Math.min(1, Math.max(0, (closing - wp) / (fc - wp)))
}

export const waterTone = (status: string | null | undefined) =>
  status === 'CRITICAL' ? 'bad' : status === 'STRESS' ? 'warn' : 'water'
