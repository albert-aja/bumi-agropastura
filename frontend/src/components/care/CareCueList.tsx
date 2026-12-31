import { AlertTriangle } from 'lucide-react'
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
  HOLD_FEED: 'careCue.holdFeed.transport',
  GRADE_SIZES: 'careCue.gradeSizes',
  BROODING_CHECK: 'careCue.brooding',
  FEED_STAGE_CHANGE: 'careCue.feedStage',
  LATE_GROWTH_HEAT: 'careCue.lateHeat',
  NEW_ARRIVAL_WATCH: 'careCue.newArrival',
  POST_WEANING_WATCH: 'careCue.postWeaning',
  CRITICAL_STAGE: 'careCue.stage.silking',
  HEAT_CHECK_DUE: 'careCue.heatCheck',
  BIRTH_DUE: 'careCue.birthDue',
  DRY_OFF_DUE: 'careCue.dryOff',
  WEANING_DUE: 'careCue.weaning',
  REBREED_DUE: 'careCue.rebreed',
  // CHECK_FEED_TRAY has no entry: it belongs to the phone's feeding form.
}

/** The sentence of HOLD_FEED depends on why the feed is held, that of CRITICAL_STAGE on the stage. */
function textKey(cue: CareCue): TranslationKey {
  const reason = cue.params.reason
  if (cue.code === 'HOLD_FEED' && reason === 'slaughter') return 'careCue.holdFeed.slaughter'
  if (cue.code === 'HOLD_FEED' && reason === 'harvest') return 'careCue.holdFeed.harvest'
  if (cue.code === 'POST_WEANING_WATCH' && cue.params.count !== undefined) return 'careCue.postWeaningHerd'
  if (cue.code === 'CRITICAL_STAGE') {
    const when = cue.params.expectedOn ? 'stageExpected' : 'stage'
    return `careCue.${when}.${String(cue.params.kind)}` as TranslationKey
  }
  return CARE_CUE_TEXT_KEYS[cue.code]
}

const REASON_KEYS: Record<string, TranslationKey> = {
  DO_LOW: 'careCue.reason.doLow',
  TEMP_OUT_OF_BAND: 'careCue.reason.temp',
  PH_OUT_OF_BAND: 'careCue.reason.ph',
  SALINITY_OUT_OF_BAND: 'careCue.reason.salinity',
}

const TIME_PARAMS = ['reentryAllowedAt', 'readingAt']
const DATE_PARAMS = ['plannedOn', 'arrivedOn', 'weanedOn', 'expectedOn', 'date']

/** The re-entry codes: they are about people's safety, so they lead the list in the critical tone. */
const SPRAY_CODES = ['REENTRY_CAUTION', 'RECENT_SPRAY_NO_REENTRY']

/** The cue's params as text: times in the farm's timezone with its name, reason codes as words. */
function textParams(cue: CareCue, locale: Locale, timeZone?: string): Record<string, string | number> {
  return Object.fromEntries(Object.entries(cue.params).map(([name, value]) => {
    if (TIME_PARAMS.includes(name)) {
      return [name, new Date(String(value)).toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB', {
        day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit', timeZoneName: 'short', timeZone,
      })]
    }
    if (DATE_PARAMS.includes(name) && value) {
      return [name, new Date(`${String(value)}T00:00:00`).toLocaleDateString(locale === 'id' ? 'id-ID' : 'en-GB', { dateStyle: 'medium' })]
    }
    if (name === 'animalTags' && Array.isArray(value)) return [name, value.join(', ')]
    if (name === 'reasons' && Array.isArray(value)) {
      return [name, value.map((reason) => (REASON_KEYS[reason] ? t(locale, REASON_KEYS[reason]) : String(reason))).join(', ')]
    }
    return [name, (value ?? '') as string | number]
  }))
}

interface Row { farm: Farm; cue: CareCue }

/** The cue as a sentence in the reader's language. */
export function careCueText(cue: CareCue, locale: Locale, timeZone?: string): string {
  return t(locale, textKey(cue), textParams(cue, locale, timeZone))
}

export function activeNow(cue: CareCue, now: number): boolean {
  return Date.parse(cue.showFrom) <= now && now < Date.parse(cue.showUntil)
}

export default function CareCueList({ farms, locale }: { farms: Farm[]; locale: Locale }) {
  const [rows, setRows] = useState<Row[]>([])
  const [errors, setErrors] = useState<string[]>([])
  const [noSpray, setNoSpray] = useState<Farm[]>([])
  const [sprayHidden, setSprayHidden] = useState<Farm[]>([])

  useEffect(() => {
    let current = true
    loadPerFarm(farms, async (farm) => ({ farm, list: await api.careCues(farm.id) })).then(({ loaded, failed }) => {
      if (!current) return
      const now = Date.now()
      setRows(loaded.flatMap(({ farm, list }) => list.cues
        .filter((cue) => activeNow(cue, now) && cue.code in CARE_CUE_TEXT_KEYS)
        .map((cue) => ({ farm, cue })))
        .sort((a, b) => Number(SPRAY_CODES.includes(b.cue.code)) - Number(SPRAY_CODES.includes(a.cue.code))))
      setNoSpray(loaded.filter(({ list }) => list.failedFamilies.includes('spray')).map(({ farm }) => farm))
      setSprayHidden(loaded.filter(({ list }) => !list.sprayVisible).map(({ farm }) => farm))
      setErrors(failed.map(({ farm, error }) => `${t(locale, 'ui.farmFailed', { farm: farm.name })} ${loadErrorText(error, locale)}`))
    })
    return () => { current = false }
  }, [farms, locale])

  const sprayNotices = [
    ...noSpray.map((farm) => ({ farm, key: 'careCue.sprayUnavailable' as const })),
    ...sprayHidden.map((farm) => ({ farm, key: 'careCue.sprayHidden' as const })),
  ]

  if (rows.length === 0 && errors.length === 0 && sprayNotices.length === 0) return null

  return (
    <section className="page">
      {errors.map((error) => <Notice key={error} tone="error">{error}</Notice>)}
      {sprayNotices.map(({ farm, key }) => (
        <Notice key={`${farm.id}:${key}`} tone="error">
          {farms.length > 1 && <strong>{farm.name}: </strong>}{t(locale, key)}
        </Notice>
      ))}
      {rows.length > 0 && (
        <Card>
          <SectionHeader title={t(locale, 'careCue.title')} />
          <ul>
            {rows.map(({ farm, cue }) => (
              <li key={`${farm.id}:${cue.id}`}>
                <strong>{cue.subjectLabel}</strong>
                {farms.length > 1 && <span className="muted"> · {farm.name}</span>}
                {SPRAY_CODES.includes(cue.code)
                  ? <div className="error"><AlertTriangle size={16} aria-hidden="true" /> {careCueText(cue, locale, farm.timezone)}</div>
                  : <div>{careCueText(cue, locale, farm.timezone)}</div>}
                {typeof cue.params.heads === 'number' && <div>{t(locale, 'careCue.heads', textParams(cue, locale))}</div>}
                {Array.isArray(cue.params.animalTags) && <div>{t(locale, 'careCue.onlyAnimals', textParams(cue, locale))}</div>}
                {cue.placeholder && <div className="muted">{t(locale, 'careCue.placeholder')}</div>}
              </li>
            ))}
          </ul>
        </Card>
      )}
    </section>
  )
}
