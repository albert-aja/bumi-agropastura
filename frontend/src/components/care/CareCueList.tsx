import { useEffect, useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale, type TranslationKey } from '../../i18n'
import { loadErrorText, loadPerFarm } from '../../lib/loads'
import type { CareCue, Farm } from '../../types/api'
import { Card, Notice, SectionHeader } from '../ui'

/**
 * The sentence for each cue code this app knows; `{name}` marks take the cue's params.
 * A code with no entry, for example from a newer server, draws nothing.
 */
export const CARE_CUE_TEXT_KEYS: Record<string, TranslationKey> = {
  REENTRY_CAUTION: 'careCue.reentry',
  RECENT_SPRAY_NO_REENTRY: 'careCue.recentSpray',
  POND_WATER_CHECK: 'careCue.pondWater',
}

const REASON_KEYS: Record<string, TranslationKey> = {
  DO_LOW: 'careCue.reason.doLow',
  TEMP_OUT_OF_BAND: 'careCue.reason.temp',
  PH_OUT_OF_BAND: 'careCue.reason.ph',
  SALINITY_OUT_OF_BAND: 'careCue.reason.salinity',
}

const TIME_PARAMS = ['reentryAllowedAt', 'readingAt']

/** The cue's params as text: times in the reader's format, reason codes as words. */
function textParams(cue: CareCue, locale: Locale): Record<string, string | number> {
  return Object.fromEntries(Object.entries(cue.params).map(([name, value]) => {
    if (TIME_PARAMS.includes(name)) {
      return [name, new Date(String(value)).toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB', { dateStyle: 'medium', timeStyle: 'short' })]
    }
    if (name === 'reasons' && Array.isArray(value)) {
      return [name, value.map((reason) => (REASON_KEYS[reason] ? t(locale, REASON_KEYS[reason]) : String(reason))).join(', ')]
    }
    return [name, value as string | number]
  }))
}

interface Row { farm: Farm; cue: CareCue }

function activeNow(cue: CareCue, now: number): boolean {
  return Date.parse(cue.showFrom) <= now && now < Date.parse(cue.showUntil)
}

export default function CareCueList({ farms, locale }: { farms: Farm[]; locale: Locale }) {
  const [rows, setRows] = useState<Row[]>([])
  const [errors, setErrors] = useState<string[]>([])

  useEffect(() => {
    let current = true
    loadPerFarm(farms, async (farm) => ({ farm, list: await api.careCues(farm.id) })).then(({ loaded, failed }) => {
      if (!current) return
      const now = Date.now()
      setRows(loaded.flatMap(({ farm, list }) => list.cues
        .filter((cue) => activeNow(cue, now) && cue.code in CARE_CUE_TEXT_KEYS)
        .map((cue) => ({ farm, cue }))))
      setErrors(failed.map(({ farm, error }) => `${t(locale, 'ui.farmFailed', { farm: farm.name })} ${loadErrorText(error, locale)}`))
    })
    return () => { current = false }
  }, [farms, locale])

  if (rows.length === 0 && errors.length === 0) return null

  return (
    <section className="page">
      {errors.map((error) => <Notice key={error} tone="error">{error}</Notice>)}
      {rows.length > 0 && (
        <Card>
          <SectionHeader title={t(locale, 'careCue.title')} />
          <ul>
            {rows.map(({ farm, cue }) => (
              <li key={`${farm.id}:${cue.id}`}>
                <strong>{cue.subjectLabel}</strong>
                {farms.length > 1 && <span className="muted"> · {farm.name}</span>}
                <div>{t(locale, CARE_CUE_TEXT_KEYS[cue.code], textParams(cue, locale))}</div>
                {cue.placeholder && <div className="muted">{t(locale, 'careCue.placeholder')}</div>}
              </li>
            ))}
          </ul>
        </Card>
      )}
    </section>
  )
}
