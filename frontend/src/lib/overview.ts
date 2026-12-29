import type { FarmOverview } from '../types/api'

/** One farm's part of Today, taken from its single overview answer. */
export async function loadOverview(farmId: string, fetchOverview: (farmId: string) => Promise<FarmOverview>) {
  const o = await fetchOverview(farmId)
  return {
    zones: o.zones,
    alerts: (o.alerts ?? []).map((a) => ({ ...a, farmId })),
    // no field_ops scope: the list was not sent, which is not the same as nothing open
    hiddenAlertsFarm: o.alerts == null ? farmId : null,
  }
}
