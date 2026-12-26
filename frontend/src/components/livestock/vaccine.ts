import { ApiError } from '../../api/client'
import { t, type Locale } from '../../i18n'
import type { VaccineDisease, VaccineDose, VaccineSchedule } from '../../types/api'

export const DISEASES: VaccineDisease[] = ['PMK', 'LSD']

/** The species a disease can be recorded for; the server refuses any other. */
export const DISEASE_SPECIES: Record<VaccineDisease, string[]> = {
  PMK: ['cattle', 'buffalo', 'goat', 'sheep', 'pig'],
  LSD: ['cattle', 'buffalo'],
}

/** The server refuses a second dose on a day when a single-dose schedule was on. */
export function dosesOn(schedule: VaccineSchedule | undefined, day: string): VaccineDose[] {
  const single = schedule?.active && schedule.dose2GapDays == null && schedule.validFrom != null && schedule.validFrom <= day
  return single ? ['first', 'repeat'] : ['first', 'second', 'repeat']
}

/** The server's own words, or "connection problem" when no answer came. */
export const failure = (error: unknown, locale: Locale) =>
  (error instanceof ApiError && error.message) || t(locale, 'ui.offline')
