import type { AuthSessionResponse, OtpRequest, OtpVerifyRequest } from '../types/api'

const API_BASE = import.meta.env.VITE_API_BASE_URL ?? (import.meta.env.DEV ? '/api/v1' : 'http://localhost:8080/api/v1')
const STORAGE_KEY = 'bumi.auth.session'
const REFRESH_BUFFER_MS = 60_000

export interface AuthSession {
  accessToken: string
  refreshToken: string
  expiresAtMs: number
  userId: string
  email: string
}

type AuthListener = (session: AuthSession | null) => void
const listeners = new Set<AuthListener>()
let refreshInFlight: Promise<AuthSession | null> | null = null

function readStoredSession(): AuthSession | null {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (!raw) return null
    const parsed = JSON.parse(raw) as Partial<AuthSession>
    if (!parsed.accessToken || !parsed.refreshToken || !parsed.userId || typeof parsed.expiresAtMs !== 'number') {
      return null
    }
    return {
      accessToken: parsed.accessToken,
      refreshToken: parsed.refreshToken,
      expiresAtMs: parsed.expiresAtMs,
      userId: parsed.userId,
      email: parsed.email ?? '',
    }
  } catch {
    return null
  }
}

function writeStoredSession(session: AuthSession | null): void {
  try {
    if (session) {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(session))
    } else {
      localStorage.removeItem(STORAGE_KEY)
    }
  } catch {
    // ignore storage errors in restricted contexts
  }
  listeners.forEach((fn) => fn(session))
}

async function refreshSession(current: AuthSession): Promise<AuthSession | null> {
  if (refreshInFlight) return refreshInFlight
  refreshInFlight = (async () => {
    try {
      const res = await fetch(`${API_BASE}/auth/refresh`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ refreshToken: current.refreshToken }),
      })
      if (!res.ok) {
        writeStoredSession(null)
        return null
      }
      const data = await res.json() as {
        accessToken: string
        refreshToken: string
        expiresIn: number
        userId: string
      }
      const next: AuthSession = {
        accessToken: data.accessToken,
        refreshToken: data.refreshToken,
        expiresAtMs: Date.now() + Math.max(0, data.expiresIn) * 1000,
        userId: data.userId || current.userId,
        email: current.email,
      }
      writeStoredSession(next)
      return next
    } catch {
      // keep existing session if offline; backend will reject if truly expired
      return current.expiresAtMs > Date.now() ? current : null
    } finally {
      refreshInFlight = null
    }
  })()
  return refreshInFlight
}

export async function getSession(): Promise<AuthSession | null> {
  const current = readStoredSession()
  if (!current) return null
  if (current.expiresAtMs - Date.now() <= REFRESH_BUFFER_MS) {
    return refreshSession(current)
  }
  return current
}

export async function signInWithPassword(email: string, password: string): Promise<{ error: string | null }> {
  try {
    const res = await fetch(`${API_BASE}/auth/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ email: email.trim(), password }),
    })
    if (!res.ok) {
      let msg = res.statusText || 'Sign-in failed'
      try {
        const body = await res.json() as { message?: string; detail?: string; error?: string }
        msg = body.message || body.detail || body.error || msg
      } catch { /* keep statusText */ }
      return { error: msg }
    }
    storeSignIn(await res.json() as AuthSessionResponse, email.trim())
    return { error: null }
  } catch (e) {
    return { error: e instanceof Error ? e.message : 'Unable to reach server' }
  }
}

/** `label` is what the shell shows until the person has a display name. */
function storeSignIn(data: AuthSessionResponse, label: string): void {
  writeStoredSession({
    accessToken: data.accessToken,
    refreshToken: data.refreshToken,
    expiresAtMs: Date.now() + Math.max(0, data.expiresIn) * 1000,
    userId: data.userId,
    email: label,
  })
}

export type OtpError = 'invalidPhone' | 'invalidCode' | 'tooMany' | 'unavailable' | 'failed'

function otpError(status: number): OtpError {
  if (status === 401) return 'invalidCode'
  if (status === 422) return 'invalidPhone'
  if (status === 429) return 'tooMany'
  if (status === 503) return 'unavailable'
  return 'failed'
}

async function postAuth(path: string, body: OtpRequest | OtpVerifyRequest): Promise<Response | null> {
  try {
    return await fetch(`${API_BASE}${path}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    })
  } catch {
    return null
  }
}

export async function requestSmsCode(phone: string): Promise<{ error: OtpError | null }> {
  const res = await postAuth('/auth/otp/request', { phone })
  if (!res) return { error: 'failed' }
  return { error: res.ok ? null : otpError(res.status) }
}

export async function signInWithSmsCode(phone: string, token: string): Promise<{ error: OtpError | null }> {
  const res = await postAuth('/auth/otp/verify', { phone, token })
  if (!res) return { error: 'failed' }
  if (!res.ok) return { error: otpError(res.status) }
  storeSignIn(await res.json() as AuthSessionResponse, phone)
  return { error: null }
}

export async function signOut(): Promise<void> {
  const current = readStoredSession()
  writeStoredSession(null)
  if (current?.accessToken) {
    try {
      await fetch(`${API_BASE}/auth/logout`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${current.accessToken}` },
      })
    } catch {
      // best-effort logout
    }
  }
}

export function onAuthStateChange(listener: AuthListener): () => void {
  listeners.add(listener)
  const onStorage = (e: StorageEvent) => {
    if (e.key === STORAGE_KEY) listener(readStoredSession())
  }
  if (typeof window !== 'undefined') {
    window.addEventListener('storage', onStorage)
  }
  return () => {
    listeners.delete(listener)
    if (typeof window !== 'undefined') {
      window.removeEventListener('storage', onStorage)
    }
  }
}
