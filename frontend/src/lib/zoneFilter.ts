import type { WaterStatus, ZoneSummary } from '../types/api'

export interface ZoneFilter {
  query: string
  status: '' | WaterStatus | 'none'
  alertsOnly: boolean
}

export function filterZones(zones: ZoneSummary[], f: ZoneFilter): ZoneSummary[] {
  const q = f.query.trim().toLowerCase()
  return zones.filter((z) => {
    if (f.status === 'none' && z.latestWaterStatus !== null) return false
    if (f.status && f.status !== 'none' && z.latestWaterStatus !== f.status) return false
    if (f.alertsOnly && z.openAlertCount <= 0) return false
    if (q) {
      const hay = `${z.code} ${z.name} ${z.farmName ?? ''} ${z.cropCode ?? ''}`.toLowerCase()
      if (!hay.includes(q)) return false
    }
    return true
  })
}

export function pageOf(zones: ZoneSummary[], id: string | null, size: number): number {
  if (!id || size <= 0) return 1
  const idx = zones.findIndex((z) => z.id === id)
  return idx < 0 ? 1 : Math.floor(idx / size) + 1
}
