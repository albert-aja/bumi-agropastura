import { t, type Locale } from '../i18n'
import type { InvBinStock, InvItem, InvMovement } from '../types/api'
import type { CsvRow } from './csv'

/** Inventory forms: which fields each action needs and how they become the request body. */
export const CATEGORIES = ['fertilizer', 'feed', 'seed', 'crop_protection', 'veterinary', 'fuel', 'spare_part', 'packaging', 'other']
export const CONSUMERS = ['work_order', 'zone', 'herd', 'equipment'] as const
export const UNITS = ['kg', 'g', 't', 'L', 'mL', 'm3', 'unit', 'head']

export type Action = 'receipts' | 'issues' | 'reservations' | 'transfers' | 'adjustments' | 'items' | 'warehouses' | 'bins'
export const MOVEMENT_TYPES = ['receipt', 'issue', 'transfer_in', 'transfer_out', 'adjustment'] as const
export type MovementType = (typeof MOVEMENT_TYPES)[number]

export interface MovementQuery {
  q?: string
  category?: string
  type?: string
  from?: string
  to?: string
}

export function filterBinStock(rows: InvBinStock[], items: InvItem[], q: string, category: string): InvBinStock[] {
  const needle = q.trim().toLowerCase()
  const categoryByItem = new Map(items.map((item) => [item.id, item.category]))
  return rows.filter((row) =>
    (!needle || `${row.itemCode} ${row.itemName}`.toLowerCase().includes(needle)) &&
    (!category || categoryByItem.get(row.itemId) === category))
}

export function movementCsvRows(rows: InvMovement[], locale: Locale): CsvRow[] {
  return rows.map((row) => ({
    date: row.createdAt,
    itemCode: row.itemCode,
    itemName: row.itemName,
    type: t(locale, `inv.movementType.${row.movementType}`),
    quantity: row.quantity,
    unit: row.uomCode,
    warehouse: row.warehouseName,
    bin: row.binCode,
    lot: row.lotCode,
    referenceType: row.referenceType,
    referenceId: row.referenceId,
    reason: row.reason,
    unitCostIdr: row.unitCostIdr,
    totalCostIdr: row.totalCostIdr,
  }))
}

export type FieldKind = 'text' | 'date' | 'number' | 'item' | 'bin' | 'lot' | 'warehouse' | 'category' | 'unit' | 'consumerType' | 'consumer' | 'cropProtectionProduct'

export interface Field {
  key: string
  kind: FieldKind
  optional?: boolean
  allowZero?: boolean
}

const item: Field = { key: 'itemId', kind: 'item' }
const quantity: Field = { key: 'quantity', kind: 'number' }
const consumer: Field[] = [{ key: 'referenceType', kind: 'consumerType' }, { key: 'referenceId', kind: 'consumer' }]

export const FORMS: Record<Action, Field[]> = {
  receipts: [item, { key: 'binId', kind: 'bin' }, { key: 'lotCode', kind: 'text' }, { key: 'expiresOn', kind: 'date', optional: true }, quantity, { key: 'unitCostIdr', kind: 'number', optional: true, allowZero: true }],
  issues: [item, quantity, ...consumer],
  reservations: [item, quantity, ...consumer, { key: 'neededBy', kind: 'date', optional: true }],
  transfers: [item, { key: 'lotId', kind: 'lot' }, { key: 'fromBinId', kind: 'bin' }, { key: 'toBinId', kind: 'bin' }, quantity],
  adjustments: [item, { key: 'lotId', kind: 'lot' }, { key: 'binId', kind: 'bin' }, quantity, { key: 'reason', kind: 'text' }],
  items: [{ key: 'code', kind: 'text' }, { key: 'name', kind: 'text' }, { key: 'category', kind: 'category' }, { key: 'uomCode', kind: 'unit' }, { key: 'cropProtectionProductId', kind: 'cropProtectionProduct', optional: true }, { key: 'modeOfActionGroup', kind: 'text', optional: true }],
  warehouses: [{ key: 'code', kind: 'text' }, { key: 'name', kind: 'text' }],
  bins: [{ key: 'warehouseId', kind: 'warehouse' }, { key: 'code', kind: 'text' }],
}

/** Operators may move and use stock; receiving, holding, correcting and setup need a supervisor. */
export const OPERATOR_ACTIONS: Action[] = ['issues', 'transfers']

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
      if (!Number.isFinite(n) || (n === 0 && !f.allowZero) || (n < 0 && action !== 'adjustments')) return null
      body[f.key] = n
    } else body[f.key] = raw
  }
  return body
}
