import type { DeviceHealth } from '../types/api'

/** One farm's device table: no entry = still loading. */
export interface FarmDevices {
  devices?: DeviceHealth[]
  error?: string
}

/** A failed reload keeps the rows already on screen; a successful one replaces rows and error. */
export function mergeFarm(previous: FarmDevices | undefined, next: FarmDevices): FarmDevices {
  return next.error ? { devices: previous?.devices, error: next.error } : next
}

/**
 * Loads every farm on its own, so one failing farm never blanks the others, and reloads it {@code everyMs} after each
 * answer (never two requests for a farm at once). The returned function stops it; late answers are then dropped.
 */
export function watchDeviceHealth(
  farmIds: string[],
  fetch: (farmId: string) => Promise<DeviceHealth[]>,
  report: (farmId: string, state: FarmDevices) => void,
  everyMs: number,
): () => void {
  let active = true
  const timers = new Map<string, ReturnType<typeof setTimeout>>()
  const load = async (id: string) => {
    let state: FarmDevices
    try {
      state = { devices: await fetch(id) }
    } catch (e) {
      state = { error: e instanceof Error ? e.message : String(e) }
    }
    if (!active) return
    report(id, state)
    timers.set(id, setTimeout(() => void load(id), everyMs))
  }
  farmIds.forEach((id) => void load(id))
  return () => {
    active = false
    timers.forEach(clearTimeout)
  }
}
