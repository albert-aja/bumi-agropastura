import { ageText, sinceHarvest } from '../../lib/sinceHarvest'
import { t, type Locale } from '../../i18n'
import type { CsvRow } from '../../lib/csv'
import { fmtNum } from '../../lib/locale'
import type { ExportBatch, ProductionLot } from '../../types/api'

export interface OrderLineDraft {
  id: string
  productCode: string
  grade: string
  quantity: string
  uomCode: string
  unitPriceIdr: string
}

/** Days from a lot's harvest date to `at`, as text; null when no date is recorded. */
export function lotAge(harvestedOn: string | undefined, at: Date, locale: Locale): string | null {
  const age = harvestedOn ? sinceHarvest({ harvestedOn }, at) : null
  return age && ageText(age, locale)
}

export function isLotHeldForDispatch(lot: ProductionLot): boolean {
  return lot.status === 'quarantined'
    || lot.status === 'voided'
    || lot.invHeld === true
    || (lot.quarantineReason !== null && lot.quarantineReason.trim() !== '' && lot.quarantineReleasedAt === null)
}

export function computeOrderLineTotal(line: Pick<OrderLineDraft, 'quantity' | 'unitPriceIdr'>): number | null {
  const qty = Number(line.quantity)
  if (!Number.isFinite(qty) || qty <= 0) return null
  if (line.unitPriceIdr.trim() === '') return null
  const price = Number(line.unitPriceIdr)
  if (!Number.isFinite(price) || price < 0) return null
  return qty * price
}

export function computeOrderSubtotal(lines: Pick<OrderLineDraft, 'quantity' | 'unitPriceIdr'>[]): {
  total: number | null
  allPriced: boolean
} {
  if (lines.length === 0) return { total: null, allPriced: false }
  let sum = 0
  let pricedCount = 0
  let allPriced = true
  for (const line of lines) {
    const lineTotal = computeOrderLineTotal(line)
    if (lineTotal === null) {
      allPriced = false
    } else {
      sum += lineTotal
      pricedCount += 1
    }
  }
  return { total: pricedCount > 0 ? sum : null, allPriced }
}

export function formatLotOption(lot: ProductionLot, locale: Locale): string {
  const weight = lot.weightKg !== null ? `${fmtNum(lot.weightKg, locale, 1)} kg` : `${fmtNum(lot.quantity, locale, 1)} ${lot.uomCode}`
  const heldTag = isLotHeldForDispatch(lot) ? ` [${t(locale, 'com.lotHeld')}]` : ''
  return `${lot.lotCode} · ${lot.productCode} · ${weight}${heldTag}`
}

export const newLineDraft = (idx: number): OrderLineDraft => ({
  id: `line-${Date.now()}-${idx}-${Math.random().toString(36).slice(2, 6)}`,
  productCode: '',
  grade: '',
  quantity: '',
  uomCode: 'kg',
  unitPriceIdr: '',
})

export const msgOf = (e: unknown) => (e instanceof Error ? e.message : String(e))

export function fmtMoney(v: number | null, locale: Locale): string {
  return v === null ? t(locale, 'com.unpriced') : `${fmtNum(v, locale, 0)} IDR`
}

export function batchToCsvRows(batch: ExportBatch): CsvRow[] {
  return batch.items.map((row) => ({
    batch_code: batch.batchCode,
    target_system: batch.targetSystem,
    invoice_no: row.invoiceNo,
    direction: row.direction,
    counterparty_code: row.counterpartyCode,
    counterparty_name: row.counterpartyName,
    issued_on: row.issuedOn,
    due_on: row.dueOn,
    subtotal_idr: row.subtotalIdr,
    tax_idr: row.taxIdr,
    total_idr: row.totalIdr,
    currency: row.currency,
  }))
}

/** Gross labor lines of one batch. Unknown money stays an empty cell. */
export function laborToCsvRows(batch: ExportBatch): CsvRow[] {
  return batch.laborItems.map((row) => ({
    batch_code: batch.batchCode,
    period_from: batch.laborFrom,
    period_to: batch.laborTo,
    worker_code: row.workerCode,
    worker_name: row.workerName,
    worker_kind: row.workerKind,
    contractor_company: row.contractorCompany,
    crew_code: row.crewCode,
    source: row.sourceType,
    entries: row.entryCount,
    days_present: row.daysPresent,
    half_days: row.halfDays,
    hours: row.totalHours,
    amount_idr: row.amountIdr,
    missing_reasons: row.missingReasons.join('; '),
    approved_at: batch.approvedAt,
  }))
}

export function laborReason(code: string, locale: Locale): string {
  const [name, task, uom] = code.split(':')
  return t(locale, `dsp.reason.${name}`, { task: task ?? '', uom: uom ?? '' })
}
