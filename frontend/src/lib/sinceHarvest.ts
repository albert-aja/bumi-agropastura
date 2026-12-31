import { t, type Locale } from '../i18n'

/**
 * Time since the harvest in a cue's params: hours below 48 hours, otherwise days. A date-only source
 * (`harvestedOn`) always gives days. Null when the params hold neither.
 */
export function sinceHarvest(params: Record<string, unknown>, now: Date): { value: number; unit: 'hours' | 'days' } | null {
  if (params.harvestedOn) {
    const on = Date.parse(`${String(params.harvestedOn).slice(0, 10)}T00:00:00Z`)
    if (Number.isNaN(on)) return null
    const today = Date.UTC(now.getFullYear(), now.getMonth(), now.getDate())
    return { value: Math.max(0, Math.round((today - on) / 86_400_000)), unit: 'days' }
  }
  const at = Date.parse(String(params.harvestedAt))
  if (Number.isNaN(at)) return null
  const hours = Math.max(0, Math.floor((now.getTime() - at) / 3_600_000))
  return hours < 48 ? { value: hours, unit: 'hours' } : { value: Math.floor(hours / 24), unit: 'days' }
}

export function ageText(age: { value: number; unit: 'hours' | 'days' }, locale: Locale): string {
  const key = age.unit === 'hours'
    ? (age.value === 1 ? 'harvestAge.hour' : 'harvestAge.hours')
    : (age.value === 1 ? 'harvestAge.day' : 'harvestAge.days')
  return t(locale, key, { n: age.value })
}
