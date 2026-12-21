import type { Role } from '../types/api'
import { en, type TranslationKey } from './en'
import { id } from './id'

export type Locale = 'en' | 'id'
export type { TranslationKey }

export const dictionaries: Record<Locale, Record<TranslationKey, string>> = { en, id }

const STORAGE_KEY = 'bumi.locale'

export function t(locale: Locale, key: string, params?: Record<string, string | number>): string {
  const dict = dictionaries[locale] as Record<string, string>
  const fallback = dictionaries.en as Record<string, string>
  let text = dict[key] ?? fallback[key] ?? key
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
