import { t, type Locale } from '../i18n'
import type { Alert } from '../types/api'

/** The alert's sentence in the user's language where we can build it, else the server's text. */
export function alertText(alert: Alert, locale: Locale): string {
  if (alert.code === 'PADDOCK_EXIT') {
    const d = (alert.details ?? {}) as { animalTag?: string; paddockName?: string }
    if (d.animalTag && d.paddockName) return t(locale, 'alert.paddockExit', { tag: d.animalTag, paddock: d.paddockName })
  }
  return alert.message
}
