import type { ManureLot, Role } from '../types/api'
import { addDays } from './dates'
import type { Body, FieldSpec } from './forms'
import { atLeast } from './roles'

export type ManureAction = 'collect' | 'spread' | 'feed' | 'digestate' | 'gas' | 'digester' | 'discard' | 'release' | 'void'

const text = (key: string, maxLength?: number): FieldSpec => ({ key, kind: 'text', maxLength })
const date = (key: string): FieldSpec => ({ key, kind: 'date' })
const select = (key: string, options?: string[]): FieldSpec => ({ key, kind: 'select', options })
const quantity: FieldSpec = { key: 'quantity', kind: 'number', min: 0.0001 }
const pct = (key: string): FieldSpec => ({ key, kind: 'number', min: 0, max: 100, optional: true })
const energy = (key: string): FieldSpec => ({ key, kind: 'number', min: 0, optional: true })
const note: FieldSpec = { key: 'note', kind: 'text', optional: true }
const lotReason = [select('lotId'), text('reason')]
/** What a collection and a digestate share. */
const amount = [select('form', ['solid', 'liquid']), quantity, select('basis', ['measured', 'estimated']),
  pct('nPct'), pct('pPct'), pct('kPct'), note]

export const MANURE: Record<ManureAction, { role: Role; fields: FieldSpec[] }> = {
  collect: { role: 'field_operator', fields: [select('penId'), date('collectedOn'), ...amount] },
  spread: {
    role: 'supervisor',
    fields: [select('lotId'), select('blockId'), quantity, date('spreadOn'),
      { ...select('pkUnit', ['element', 'oxide']), optional: true }],
  },
  feed: { role: 'field_operator', fields: [select('lotId'), quantity, date('fedOn')] },
  digestate: { role: 'field_operator', fields: [date('collectedOn'), ...amount] },
  gas: {
    role: 'field_operator',
    fields: [date('loggedOn'), energy('gasM3'), energy('electricityKwh'),
      { ...select('gasUse', ['cooking', 'generator', 'heating', 'flared', 'other']), optional: true }, note],
  },
  digester: {
    role: 'supervisor',
    fields: [text('code', 40), text('name', 120), { key: 'volumeM3', kind: 'number', min: 0.01, optional: true },
      { key: 'retentionDays', kind: 'number', integer: true, min: 1, max: 365 }],
  },
  discard: { role: 'supervisor', fields: [select('lotId'), quantity, date('movedOn'), text('reason')] },
  release: { role: 'manager', fields: lotReason },
  void: { role: 'supervisor', fields: lotReason },
}

export const RETIRE_FIELDS: FieldSpec[] = [date('retiredOn')]
export const VOID_LOG_FIELDS: FieldSpec[] = [text('reason')]

export const manureActions = (role: Role | undefined) =>
  (Object.keys(MANURE) as ManureAction[]).filter((a) => atLeast(role, MANURE[a].role))

/** These work on the digester picked on the page. */
export const NEEDS_DIGESTER: ManureAction[] = ['feed', 'digestate', 'gas']

/** A gas entry says at least one of the two; 0 is a value. */
export const gasReady = (b: Body) => 'gasM3' in b || 'electricityKwh' in b

/** For feeding and fertilizer batches: something left, not held, not voided. */
export const usableLots = (lots: ManureLot[]) => lots.filter((l) => !l.voided && !l.held && l.onHand > 0)

/** The lots each action may be used on. */
export function lotsFor(action: ManureAction, lots: ManureLot[]): ManureLot[] {
  if (action === 'release') return lots.filter((l) => l.held && !l.voided)
  if (action === 'void') return lots.filter((l) => !l.voided && l.onHand === l.quantity)
  if (action === 'discard') return lots.filter((l) => !l.voided && l.onHand > 0)
  // a credit needs all three figures: an unmeasured nutrient is not zero
  if (action === 'spread') return usableLots(lots).filter((l) => l.nPct !== null && l.pPct !== null && l.kPct !== null)
  return usableLots(lots)
}

/** A farm manager may set the farm's rate; the server also asks for an organisation manager for an org-wide one. */
export function rateFields(role: Role | undefined): FieldSpec[] {
  const money = (key: string): FieldSpec => ({ key, kind: 'number', min: 0 })
  const fields: FieldSpec[] = [date('effectiveFrom'), money('idrPerM3'), money('kwhPerM3'), money('idrPerKwh'),
    { key: 'notes', kind: 'text', optional: true, maxLength: 1000 }]
  return atLeast(role, 'manager') ? [...fields, { key: 'organizationWide', kind: 'checkbox' }] : fields
}

/** The last 30 days, today included. */
export const defaultPeriod = (today: string) => ({ from: addDays(today, -29), to: today })

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i
const madeIds = new Map<string, string>()

/**
 * The record id sent to the server: the form's retry key. crypto.randomUUID is missing on plain HTTP, where the key is
 * not a UUID; one is then made and remembered, so the same key still gives the same id.
 */
export function recordId(key: string): string {
  if (UUID.test(key)) return key
  let id = madeIds.get(key)
  if (!id) {
    id = 'xxxxxxxx-xxxx-4xxx-8xxx-xxxxxxxxxxxx'.replace(/x/g, () => Math.floor(Math.random() * 16).toString(16))
    madeIds.set(key, id)
  }
  return id
}
