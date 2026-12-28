import type { Role } from '../types/api'
import type { Body, FieldSpec, LinesSpec } from './forms'

export type FertAction = 'batch' | 'qa' | 'disposition' | 'transfer' | 'sku' | 'packing' | 'reserve' | 'dispatch'

/** Where the batch may go next; the server has the final say. */
export const NEXT_STATES: Record<string, string[]> = {
  CURING: ['QA_HOLD', 'INTERNAL_READY', 'SELLABLE'],
  QA_HOLD: ['CURING', 'INTERNAL_READY', 'SELLABLE'],
  INTERNAL_READY: ['QA_HOLD', 'SELLABLE'],
  SELLABLE: ['QA_HOLD', 'INTERNAL_READY'],
}

const batchId: FieldSpec = { key: 'batchId', kind: 'select' }
const pct = (key: string): FieldSpec => ({ key, kind: 'number', min: 0, max: 100, optional: true })
const cost = (key: string): FieldSpec => ({ key, kind: 'number', min: 0, optional: true })
const positive = (key: string): FieldSpec => ({ key, kind: 'number', min: 0.0001 })

export const FERT: Record<FertAction, { role: Role; fields: FieldSpec[]; lines?: LinesSpec }> = {
  batch: {
    role: 'supervisor',
    fields: [
      { key: 'batchCode', kind: 'text' },
      { key: 'form', kind: 'select', options: ['solid', 'liquid'] },
      { key: 'startedOn', kind: 'date' },
      positive('outputQuantity'),
      cost('laborCost'),
      cost('freightCost'),
      { key: 'pkUnit', kind: 'select', options: ['element', 'oxide'], optional: true },
    ],
    lines: {
      key: 'lines',
      min: 1,
      fields: [
        { key: 'sourceKind', kind: 'select', options: ['internal_manure', 'internal_residue', 'purchased_booster'] },
        { key: 'itemLabel', kind: 'text' },
        positive('quantity'),
        cost('unitCost'),
        pct('nPct'), pct('pPct'), pct('kPct'),
        { key: 'sourceTraceLotId', kind: 'select', optional: true },
        { key: 'drawQuantity', kind: 'number', min: 0.0001, optional: true },
      ],
    },
  },
  qa: {
    role: 'supervisor',
    fields: [
      batchId,
      { key: 'temperatureC', kind: 'number', optional: true },
      pct('moisturePct'),
      { key: 'cnRatio', kind: 'number', min: 0.0001, optional: true },
      { key: 'labCertificateRef', kind: 'text', optional: true },
      pct('labNPct'), pct('labPPct'), pct('labKPct'),
      { key: 'expiresOn', kind: 'date', optional: true },
    ],
  },
  disposition: {
    role: 'manager',
    fields: [
      batchId,
      { key: 'to', kind: 'select' },
      { key: 'reason', kind: 'text' },
      { key: 'measuredQuantity', kind: 'number', min: 0.0001, optional: true },
    ],
  },
  transfer: {
    role: 'supervisor',
    fields: [
      batchId,
      { key: 'blockId', kind: 'select' },
      positive('quantity'),
      { key: 'transferDate', kind: 'date' },
      cost('freightCost'),
      { key: 'reservationId', kind: 'select', optional: true },
    ],
  },
  sku: {
    role: 'manager',
    fields: [
      { key: 'code', kind: 'text' },
      { key: 'name', kind: 'text' },
      { key: 'packType', kind: 'select', options: ['bulk', 'tote', 'bag'] },
      positive('netQuantity'),
      { key: 'uomCode', kind: 'select' },
      { key: 'lossPct', kind: 'number', min: 0, max: 99.99, optional: true },
    ],
    lines: {
      key: 'components',
      min: 0,
      fields: [
        { key: 'kind', kind: 'select', options: ['packaging_material', 'labor'] },
        { key: 'label', kind: 'text' },
        positive('quantityPerPack'),
        { key: 'unitCost', kind: 'number', min: 0 },
      ],
    },
  },
  packing: {
    role: 'supervisor',
    fields: [batchId, { key: 'skuId', kind: 'select' }, { key: 'packs', kind: 'number', min: 1 }],
  },
  reserve: {
    role: 'supervisor',
    fields: [
      { key: 'type', kind: 'select', options: ['internal_block', 'b2b', 'retail'] },
      batchId,
      { key: 'quantity', kind: 'number', min: 0.0001, optional: true },
      { key: 'skuId', kind: 'select', optional: true },
      { key: 'packs', kind: 'number', min: 1, optional: true },
      { key: 'blockId', kind: 'select', optional: true },
      { key: 'customerRef', kind: 'text', optional: true },
      cost('freightCost'),
      { key: 'neededBy', kind: 'date', optional: true },
    ],
  },
  dispatch: {
    role: 'supervisor',
    fields: [
      { key: 'reservationId', kind: 'select' },
      { key: 'quantity', kind: 'number', min: 0.0001, optional: true },
      { key: 'packs', kind: 'number', min: 1, optional: true },
      { key: 'unitPrice', kind: 'number', min: 0 },
      cost('freightCost'),
      { key: 'dispatchDate', kind: 'date' },
      { key: 'documentRef', kind: 'text', optional: true },
    ],
  },
}

/** A hold is bulk (quantity) or packed (SKU and packs); a block hold is bulk, a sale needs a customer. */
export function reserveReady(b: Body): boolean {
  const packed = 'skuId' in b
  if (packed === 'quantity' in b || packed !== 'packs' in b) return false
  return b.type === 'internal_block' ? 'blockId' in b && !packed : 'customerRef' in b
}

/** Fields that do not apply to the chosen hold type are not sent. */
export function reserveBody(b: Body): Body {
  const { blockId, customerRef, ...rest } = b
  if (b.type === 'internal_block') return { ...rest, blockId }
  return { ...rest, customerRef }
}
