import { supabase } from '../lib/supabase'
import type { Alert, Device, Farm, ReadingRequest, RunResult, Snapshot, ZoneSummary } from '../types/api'

// Must point at the backend's /api/v1 (CORS allows http://localhost:5173 by default).
const BASE = import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8080/api/v1'

export class ApiError extends Error {
  constructor(public status: number, message: string) {
    super(message)
  }
}

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const { data } = await supabase.auth.getSession()
  const token = data.session?.access_token
  const res = await fetch(`${BASE}${path}`, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(init.headers ?? {}),
    },
  })
  if (!res.ok) {
    let msg = res.statusText
    try {
      const body = await res.json()
      msg = body.detail || body.message || msg
    } catch { /* keep statusText */ }
    throw new ApiError(res.status, msg)
  }
  return res.json() as Promise<T>
}

const post = <T,>(path: string, body?: unknown, headers?: Record<string, string>) =>
  request<T>(path, { method: 'POST', body: body === undefined ? undefined : JSON.stringify(body), headers })

/** Every farm-scoped call carries the farm in the URL; the backend re-checks role and ownership of each id. */
export const api = {
  farms: () => request<Farm[]>('/farms'),
  zones: (farmId: string) => request<ZoneSummary[]>(`/farms/${farmId}/zones`),
  devices: (farmId: string) => request<Device[]>(`/farms/${farmId}/devices`),
  zoneSnapshots: (farmId: string, zoneId: string) =>
    request<Snapshot[]>(`/farms/${farmId}/zones/${zoneId}/snapshots`),
  alerts: (farmId: string, zoneId?: string, includeResolved = false) => {
    const q = new URLSearchParams({ includeResolved: String(includeResolved) })
    if (zoneId) q.set('zoneId', zoneId)
    return request<Alert[]>(`/farms/${farmId}/alerts?${q}`)
  },
  saveReading: (farmId: string, r: ReadingRequest) => post<{ id: string }>(`/farms/${farmId}/readings`, r),
  /** Reuse the same key when retrying the same click so a retry cannot create a second run. */
  run: (farmId: string, zoneId: string, date: string, idempotencyKey: string) =>
    post<RunResult>(`/farms/${farmId}/runs`, { zoneId, date }, { 'Idempotency-Key': idempotencyKey }),
  acknowledge: (farmId: string, id: string) => post<Alert>(`/farms/${farmId}/alerts/${id}/acknowledge`),
  resolve: (farmId: string, id: string) => post<Alert>(`/farms/${farmId}/alerts/${id}/resolve`),
}
