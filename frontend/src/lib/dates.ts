export function farmLocalDate(timeZone: string, now = new Date()): string {
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone, year: 'numeric', month: '2-digit', day: '2-digit',
  }).formatToParts(now)
  const values = Object.fromEntries(parts.map((part) => [part.type, part.value]))
  return `${values.year}-${values.month}-${values.day}`
}

const DAY_MS = 86_400_000
const utcDay = (day: string) => Date.parse(`${day}T00:00:00Z`)

/** Calendar days from one YYYY-MM-DD to another. */
export const daysBetween = (from: string, to: string) => Math.round((utcDay(to) - utcDay(from)) / DAY_MS)

export const addDays = (day: string, days: number) => new Date(utcDay(day) + days * DAY_MS).toISOString().slice(0, 10)

/** The last minute of a farm calendar day, as an instant. */
export function endOfFarmDay(day: string, timeZone: string): string {
  const guess = new Date(`${day}T23:59:00Z`)
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone, year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
  }).formatToParts(guess)
  const v = Object.fromEntries(parts.map((part) => [part.type, part.value]))
  const offset = Date.parse(`${v.year}-${v.month}-${v.day}T${v.hour}:${v.minute}:00Z`) - guess.getTime()
  return new Date(guess.getTime() - offset).toISOString()
}
