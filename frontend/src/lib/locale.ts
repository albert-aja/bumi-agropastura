import type { Locale } from '../i18n'

/** BCP 47 tag used for every number and date shown to people. */
export const localeTag = (locale: Locale) => (locale === 'id' ? 'id-ID' : 'en-GB')

/** 1234.5 is "1,234.5" in English and "1.234,5" in Indonesian. Missing stays "—", never zero. */
export function fmtNum(value: number | string | null | undefined, locale: Locale, maxDigits = 2): string {
  if (value === null || value === undefined || value === '') return '—'
  const n = Number(value)
  return Number.isFinite(n) ? n.toLocaleString(localeTag(locale), { maximumFractionDigits: maxDigits }) : String(value)
}

/** Like fmtNum with a fixed number of decimals. */
export function fmtFixed(value: number, locale: Locale, digits: number): string {
  return value.toLocaleString(localeTag(locale), { minimumFractionDigits: digits, maximumFractionDigits: digits })
}

/** A calendar date (YYYY-MM-DD) as "25 Dec 2026" / "25 Des 2026"; anything else is returned unchanged. */
export function fmtDate(value: string | null | undefined, locale: Locale): string {
  if (!value) return '—'
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return value
  // UTC on both sides, so the day never shifts with the viewer's time zone.
  return new Date(`${value}T00:00:00Z`).toLocaleDateString(localeTag(locale), { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC' })
}
