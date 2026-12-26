import type { Locale } from '../i18n'

export const GRADING_REASONS = ['unripe', 'rotten', 'long_stalk', 'dirt', 'water', 'other'] as const
export type GradingReason = (typeof GRADING_REASONS)[number]

export function canSeePayment(scopes: string[]): boolean {
  return scopes.includes('all') || scopes.includes('commerce')
}

export function formatRupiah(amount: number | null, locale: Locale): string {
  if (amount == null || !Number.isFinite(amount)) return '–'
  const formatted = new Intl.NumberFormat(locale === 'id' ? 'id-ID' : 'en-US', {
    minimumFractionDigits: 0,
    maximumFractionDigits: 2,
  }).format(amount)
  return `Rp ${formatted}`
}

/** Difference = deduction - sum(grading rows). Null when no grading rows entered. */
export function gradingDifference(deduction: string, rows: { kg: string }[]): number | null {
  const active = rows.map((r) => r.kg.trim()).filter((v) => v !== '')
  if (active.length === 0) return null
  const cut = Number(deduction.trim())
  if (!Number.isFinite(cut)) return Number.NaN
  let sum = 0
  for (const v of active) {
    const n = Number(v)
    if (!Number.isFinite(n) || n <= 0) return Number.NaN
    sum += n
  }
  return Math.round((cut - sum) * 1000) / 1000
}
