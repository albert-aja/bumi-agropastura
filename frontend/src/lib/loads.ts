import { t, type Locale } from '../i18n'

/** Guard for overlapping fetches: only the reply to the newest request may be shown. */
export function createLatest() {
  let n = 0
  const check = (mine: number) => () => mine === n
  return {
    /** Starts a new request; every earlier check turns false. */
    next: () => check(++n),
    /** A follow-up (e.g. "load older") that must be dropped once a new request starts. */
    current: () => check(n),
  }
}

export interface FarmFailure<F> { farm: F; error: unknown }

/** Loads each farm on its own, so one that fails does not hide the others. */
export async function loadPerFarm<F, T>(farms: F[], load: (farm: F) => Promise<T>): Promise<{ loaded: T[]; failed: FarmFailure<F>[] }> {
  const results = await Promise.allSettled(farms.map(load))
  const loaded: T[] = []
  const failed: FarmFailure<F>[] = []
  results.forEach((r, i) => {
    if (r.status === 'fulfilled') loaded.push(r.value)
    else failed.push({ farm: farms[i], error: r.reason })
  })
  return { loaded, failed }
}

/** True only when no reply came back at all. `fetch` rejects with a TypeError; each browser words it differently. */
export const isNetworkError = (e: unknown): boolean =>
  e instanceof Error && ((e instanceof TypeError && /fetch|network|load failed/i.test(e.message)) || e.name === 'TimeoutError')

/** What to show for a failed load: unreachable, an HTTP error from the server, or whatever else was thrown. */
export function loadErrorText(e: unknown, locale: Locale): string {
  if (isNetworkError(e)) return t(locale, 'ui.unreachable')
  const status = (e as { status?: number } | null)?.status
  const message = e instanceof Error ? e.message : typeof e === 'string' ? e : ''
  if (status !== undefined) return `${t(locale, 'ui.serverError', { status })}${message ? ` ${message}` : ''}`
  return message || t(locale, 'ui.unknownError')
}
