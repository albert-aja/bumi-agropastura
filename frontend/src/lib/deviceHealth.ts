import type { DeviceHealth } from '../types/api'

/** One farm's device table: no entry = still loading. */
export interface FarmDevices {
  devices?: DeviceHealth[]
  error?: string
}

/** Fetches every farm on its own and reports each as it settles, so one failing farm never blanks the others. */
export async function loadDeviceHealth(
  farmIds: string[],
  fetch: (farmId: string) => Promise<DeviceHealth[]>,
  report: (farmId: string, state: FarmDevices) => void,
): Promise<void> {
  await Promise.all(farmIds.map((id) => fetch(id).then(
    (devices) => report(id, { devices }),
    (e: unknown) => report(id, { error: e instanceof Error ? e.message : String(e) }),
  )))
}
