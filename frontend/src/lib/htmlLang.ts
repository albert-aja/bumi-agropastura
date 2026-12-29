import { useEffect } from 'react'
import type { Locale } from '../i18n'

/** Screen readers and hyphenation follow <html lang>, so it follows the language switch. */
export function useHtmlLang(locale: Locale) {
  useEffect(() => { document.documentElement.lang = locale }, [locale])
}
