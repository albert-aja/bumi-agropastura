/** Inventory forms: which fields each action needs and how they become the request body. */
export const CATEGORIES = ['fertilizer', 'feed', 'seed', 'crop_protection', 'veterinary', 'fuel', 'spare_part', 'packaging', 'other']
export const CONSUMERS = ['work_order', 'zone', 'herd'] as const
export const UNITS = ['kg', 'g', 't', 'L', 'mL', 'm3', 'unit', 'head']

export type Action = 'receipts' | 'issues' | 'reservations' | 'transfers' | 'adjustments' | 'items' | 'warehouses' | 'bins'

export type FieldKind = 'text' | 'date' | 'number' | 'item' | 'bin' | 'lot' | 'warehouse' | 'category' | 'unit' | 'consumerType' | 'consumer'

export interface Field {
  key: string
  kind: FieldKind
  optional?: boolean
}

const item: Field = { key: 'itemId', kind: 'item' }
const quantity: Field = { key: 'quantity', kind: 'number' }
const consumer: Field[] = [{ key: 'referenceType', kind: 'consumerType' }, { key: 'referenceId', kind: 'consumer' }]

export const FORMS: Record<Action, Field[]> = {
  receipts: [item, { key: 'binId', kind: 'bin' }, { key: 'lotCode', kind: 'text' }, { key: 'expiresOn', kind: 'date', optional: true }, quantity],
  issues: [item, quantity, ...consumer],
  reservations: [item, quantity, ...consumer, { key: 'neededBy', kind: 'date', optional: true }],
  transfers: [item, { key: 'lotId', kind: 'lot' }, { key: 'fromBinId', kind: 'bin' }, { key: 'toBinId', kind: 'bin' }, quantity],
  adjustments: [item, { key: 'lotId', kind: 'lot' }, { key: 'binId', kind: 'bin' }, quantity, { key: 'reason', kind: 'text' }],
  items: [{ key: 'code', kind: 'text' }, { key: 'name', kind: 'text' }, { key: 'category', kind: 'category' }, { key: 'uomCode', kind: 'unit' }],
  warehouses: [{ key: 'code', kind: 'text' }, { key: 'name', kind: 'text' }],
  bins: [{ key: 'warehouseId', kind: 'warehouse' }, { key: 'code', kind: 'text' }],
}

/** Operators may move and use stock; receiving, holding, correcting and setup need a supervisor. */
export const OPERATOR_ACTIONS: Action[] = ['issues', 'transfers']

export interface Sent { content: string; key: string }

/** Same content keeps the same key, so pressing Save again after a lost reply cannot move stock twice. */
export const sentFor = (last: Sent, content: string): Sent =>
  last.content === content ? last : { content, key: crypto.randomUUID() }

/**
 * Null while a required field is blank or a number is unusable. Blank is never sent as 0.
 * Only an adjustment may be negative; zero is never accepted.
 */
export function buildBody(action: Action, values: Record<string, string>): Record<string, string | number> | null {
  const body: Record<string, string | number> = {}
  for (const f of FORMS[action]) {
    const raw = (values[f.key] ?? '').trim()
    if (!raw) {
      if (f.optional) continue
      return null
    }
    if (f.kind === 'number') {
      const n = Number(raw)
      if (!Number.isFinite(n) || n === 0 || (n < 0 && action !== 'adjustments')) return null
      body[f.key] = n
    } else body[f.key] = raw
  }
  return body
}
