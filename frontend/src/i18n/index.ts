import type { Role } from '../types/api'
import type { TranslationKey } from './en'

export type Locale = 'en' | 'id'
export type { TranslationKey }

type Dictionary = Record<string, string>

// each language is its own file, so a visit downloads only the one it shows
const files: Record<Locale, () => Promise<Dictionary>> = {
  en: () => import('./en').then((m) => m.en),
  id: () => import('./id').then((m) => m.id),
}
const loaded: Partial<Record<Locale, Dictionary>> = {}
const requests: Partial<Record<Locale, Promise<void>>> = {}

/** Loads a language once. Calls made at the same time share one request; a failed one can be retried. */
export function loadLocale(locale: Locale): Promise<void> {
  return (requests[locale] ??= files[locale]().then(
    (dictionary) => { loaded[locale] = dictionary },
    (error: unknown) => { delete requests[locale]; throw error },
  ))
}

/** The stored language, or the other one if that cannot be loaded. Returns the one that was loaded. */
export async function loadStartLocale(): Promise<Locale> {
  const wanted = loadStoredLocale() ?? 'en'
  try {
    await loadLocale(wanted)
    return wanted
  } catch {
    const other: Locale = wanted === 'en' ? 'id' : 'en'
    await loadLocale(other)
    return other
  }
}

const STORAGE_KEY = 'bumi.locale'

export function t(locale: Locale, key: string, params?: Record<string, string | number>): string {
  let text = loaded[locale]?.[key] ?? loaded.en?.[key] ?? loaded.id?.[key] ?? key
  if (params) {
    for (const [k, v] of Object.entries(params)) {
      text = text.split(`{${k}}`).join(String(v))
    }
  }
  return text
}

/** Field operators default to Bahasa Indonesia; supervisory/management roles default to English. */
export function defaultLocaleForRole(role: Role | undefined): Locale {
  return role === 'field_operator' ? 'id' : 'en'
}

export function loadStoredLocale(): Locale | null {
  try {
    if (typeof localStorage === 'undefined') return null
    const val = localStorage.getItem(STORAGE_KEY)
    return val === 'en' || val === 'id' ? val : null
  } catch {
    return null
  }
}

export function saveStoredLocale(locale: Locale): void {
  try {
    if (typeof localStorage === 'undefined') return
    localStorage.setItem(STORAGE_KEY, locale)
  } catch {
    // ignore storage quota/privacy errors
  }
}
