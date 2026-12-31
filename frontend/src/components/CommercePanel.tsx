import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent } from 'react'
import { ClipboardList, FileSpreadsheet, Plus, Receipt, Scale, Trash2, Truck, Users } from 'lucide-react'
import { api } from '../api/client'
import { ageText, sinceHarvest } from '../lib/sinceHarvest'
import { t, type Locale } from '../i18n'
import { downloadCsv, type CsvRow } from '../lib/csv'
import { fmtDate, fmtNum } from '../lib/locale'
import { atLeast } from '../lib/roles'
import { makeIdempotencyKey } from '../lib/wizard'
import type {
  CommerceSummary,
  Contract,
  Counterparty,
  ExportBatch,
  Farm,
  Invoice,
  LotDispatch,
  Order,
  ProductionLot,
  Quote,
  WeighbridgeTicket,
} from '../types/api'
import { Badge, Button, Card, EmptyState, KpiCard, Notice, PageHeader, SectionHeader, SegmentedTabs, TableCard, useToast } from './ui'
import PartnershipTab from './commerce/PartnershipTab'
import { farmTodayIso } from '../lib/farmDate'

export type CommerceTab = 'contacts' | 'orders' | 'weighbridge' | 'invoices' | 'exports' | 'partnerships'

export interface OrderLineDraft {
  id: string
  productCode: string
  grade: string
  quantity: string
  uomCode: string
  unitPriceIdr: string
}

/** Days from a lot's harvest date to `at`, as text; null when no date is recorded. */
function lotAge(harvestedOn: string | undefined, at: Date, locale: Locale): string | null {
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

const newLineDraft = (idx: number): OrderLineDraft => ({
  id: `line-${Date.now()}-${idx}-${Math.random().toString(36).slice(2, 6)}`,
  productCode: '',
  grade: '',
  quantity: '',
  uomCode: 'kg',
  unitPriceIdr: '',
})

const msgOf = (e: unknown) => (e instanceof Error ? e.message : String(e))

function fmtMoney(v: number | null, locale: Locale): string {
  return v === null ? t(locale, 'com.unpriced') : `${fmtNum(v, locale, 0)} IDR`
}

function batchToCsvRows(batch: ExportBatch): CsvRow[] {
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

/** Pure presentational view exported for SSR tests. */
export function CommerceView({
  locale,
  tab,
  isManager,
  isSupervisor,
  summary,
  counterparties,
  contracts,
  quotes,
  orders,
  tickets,
  dispatches,
  harvestDates = {},
  invoices,
  exportBatches,
  error,
  onTab,
  onDownloadBatch,
  onToggleCounterparty,
  onContractStatus,
  onQuoteStatus,
  onOrderStatus,
  onInvoiceStatus,
  children,
}: {
  locale: Locale
  tab: CommerceTab
  isManager: boolean
  isSupervisor: boolean
  summary: CommerceSummary | null
  counterparties: Counterparty[]
  contracts: Contract[]
  quotes: Quote[]
  orders: Order[]
  tickets: WeighbridgeTicket[]
  dispatches: LotDispatch[]
  /** Harvest, slaughter or packing date per trace lot, where one is recorded. */
  harvestDates?: Record<string, string>
  invoices: Invoice[]
  exportBatches: ExportBatch[]
  error?: string
  onTab: (next: CommerceTab) => void
  onDownloadBatch?: (batch: ExportBatch) => void
  onToggleCounterparty?: (cp: Counterparty) => void
  onContractStatus?: (id: string, status: string) => void
  onQuoteStatus?: (id: string, status: string) => void
  onOrderStatus?: (id: string, status: string) => void
  onInvoiceStatus?: (id: string, status: string) => void
  children?: React.ReactNode
}) {
  const tabs: { id: CommerceTab; label: string }[] = [
    { id: 'contacts', label: t(locale, 'com.tab.contacts') },
    ...(isSupervisor ? [
      { id: 'orders' as CommerceTab, label: t(locale, 'com.tab.orders') },
      { id: 'weighbridge' as CommerceTab, label: t(locale, 'com.tab.weighbridge') },
    ] : []),
    ...(isManager ? [
      { id: 'invoices' as CommerceTab, label: t(locale, 'com.tab.invoices') },
      { id: 'exports' as CommerceTab, label: t(locale, 'com.tab.exports') },
    ] : []),
    { id: 'partnerships', label: t(locale, 'com.tab.partnerships') },
  ]

  return (
    <section className="page">
      <PageHeader title={t(locale, 'com.title')} description={t(locale, 'com.subtitle')} />
      <Notice tone="warn">{t(locale, 'com.disclaimer')}</Notice>
      {error && <Notice tone="error">{t(locale, 'com.error', { msg: error })}</Notice>}
      {!isManager && isSupervisor && <Notice tone="warn">{t(locale, 'com.masked')}</Notice>}

      {summary && (
        <div className="kpi-grid mb-4">
          <KpiCard icon={Users} label={t(locale, 'com.kpi.counterparties')} value={summary.counterpartyCount} />
          <KpiCard icon={ClipboardList} label={t(locale, 'com.kpi.pendingOrders')} value={summary.pendingOrderCount} />
          <KpiCard icon={Scale} label={t(locale, 'com.kpi.tickets')} value={summary.weighbridgeTicketCount} />
          <KpiCard icon={Truck} label={t(locale, 'com.kpi.dispatches')} value={summary.dispatchCount} />
          {isManager && (
            <>
              <KpiCard icon={Receipt} label={t(locale, 'com.kpi.unexported')} value={summary.unexportedInvoiceCount} />
              <KpiCard icon={FileSpreadsheet} label={t(locale, 'com.kpi.invoiced')} value={fmtMoney(summary.invoicedTotalIdr, locale)} />
              <KpiCard icon={FileSpreadsheet} tone="ok" label={t(locale, 'com.kpi.exported')} value={fmtMoney(summary.exportedTotalIdr, locale)} />
            </>
          )}
        </div>
      )}

      <div className="mb-4">
        <SegmentedTabs<CommerceTab> label={t(locale, 'com.title')} value={tab} onChange={onTab} tabs={tabs} />
      </div>

      {children}

      {tab === 'contacts' && (
        <div className="stack">
          <SectionHeader title={t(locale, 'com.counterparties')} />
          {counterparties.length === 0 ? (
            <EmptyState>{t(locale, 'com.empty')}</EmptyState>
          ) : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'com.code')}</th>
                  <th>{t(locale, 'com.name')}</th>
                  <th>{t(locale, 'com.kind')}</th>
                  <th>{t(locale, 'com.contact')}</th>
                  <th>{t(locale, 'com.termsDays')}</th>
                  <th>{t(locale, 'com.status')}</th>
                  {isManager && <th>{t(locale, 'com.actions')}</th>}
                </tr>
              </thead>
              <tbody>
                {counterparties.map((cp) => (
                  <tr key={cp.id}>
                    <td><strong>{cp.code}</strong></td>
                    <td>{cp.name}</td>
                    <td>{t(locale, `com.kind.${cp.partyKind}`)}</td>
                    <td>{cp.contactName ?? '—'}{cp.phone ? ` · ${cp.phone}` : ''}</td>
                    <td>{cp.paymentTermsDays ?? '—'}</td>
                    <td><Badge tone={cp.active ? 'ok' : 'neutral'}>{t(locale, cp.active ? 'com.active' : 'com.inactive')}</Badge></td>
                    {isManager && (
                      <td>
                        <Button variant="secondary" onClick={() => onToggleCounterparty?.(cp)}>
                          {t(locale, 'com.toggleActive')}
                        </Button>
                      </td>
                    )}
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}

          {isManager && (
            <>
              <SectionHeader title={t(locale, 'com.contracts')} />
              {contracts.length === 0 ? (
                <EmptyState>{t(locale, 'com.empty')}</EmptyState>
              ) : (
                <TableCard>
                  <thead>
                    <tr>
                      <th>{t(locale, 'com.code')}</th>
                      <th>{t(locale, 'com.direction')}</th>
                      <th>{t(locale, 'com.counterparty')}</th>
                      <th>{t(locale, 'com.product')}</th>
                      <th>{t(locale, 'com.unitPrice')}</th>
                      <th>{t(locale, 'com.validFrom')}</th>
                      <th>{t(locale, 'com.status')}</th>
                      <th>{t(locale, 'com.actions')}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {contracts.map((c) => (
                      <tr key={c.id}>
                        <td><strong>{c.contractCode}</strong></td>
                        <td>{t(locale, `com.dir.${c.direction}`)}</td>
                        <td>{c.counterpartyName}</td>
                        <td>{c.productCode} ({c.uomCode})</td>
                        <td>{fmtMoney(c.unitPriceIdr, locale)}</td>
                        <td>{fmtDate(c.validFrom, locale)}{c.validTo ? ` – ${fmtDate(c.validTo, locale)}` : ''}</td>
                        <td><Badge tone={c.status === 'active' ? 'ok' : 'neutral'}>{c.status}</Badge></td>
                        <td>
                          {c.status === 'draft' && (
                            <Button variant="secondary" onClick={() => onContractStatus?.(c.id, 'active')}>
                              {t(locale, 'com.activate')}
                            </Button>
                          )}
                          {(c.status === 'draft' || c.status === 'active') && (
                            <Button variant="secondary" onClick={() => onContractStatus?.(c.id, 'cancelled')}>
                              {t(locale, 'com.cancel')}
                            </Button>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </TableCard>
              )}

              <SectionHeader title={t(locale, 'com.quotes')} />
              {quotes.length === 0 ? (
                <EmptyState>{t(locale, 'com.empty')}</EmptyState>
              ) : (
                <TableCard>
                  <thead>
                    <tr>
                      <th>{t(locale, 'com.code')}</th>
                      <th>{t(locale, 'com.direction')}</th>
                      <th>{t(locale, 'com.counterparty')}</th>
                      <th>{t(locale, 'com.product')}</th>
                      <th>{t(locale, 'com.qty')}</th>
                      <th>{t(locale, 'com.total')}</th>
                      <th>{t(locale, 'com.status')}</th>
                      <th>{t(locale, 'com.actions')}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {quotes.map((q) => (
                      <tr key={q.id}>
                        <td><strong>{q.quoteCode}</strong></td>
                        <td>{t(locale, `com.dir.${q.direction}`)}</td>
                        <td>{q.counterpartyName}</td>
                        <td>{q.productCode}</td>
                        <td>{fmtNum(q.quantity, locale, 2)} {q.uomCode}</td>
                        <td>{fmtMoney(q.totalAmountIdr, locale)}</td>
                        <td><Badge tone={q.status === 'accepted' ? 'ok' : 'neutral'}>{q.status}</Badge></td>
                        <td>
                          {q.status === 'draft' && (
                            <Button variant="secondary" onClick={() => onQuoteStatus?.(q.id, 'sent')}>
                              {t(locale, 'com.send')}
                            </Button>
                          )}
                          {(q.status === 'draft' || q.status === 'sent') && (
                            <>
                              <Button variant="secondary" onClick={() => onQuoteStatus?.(q.id, 'accepted')}>
                                {t(locale, 'com.accept')}
                              </Button>
                              <Button variant="secondary" onClick={() => onQuoteStatus?.(q.id, 'rejected')}>
                                {t(locale, 'com.reject')}
                              </Button>
                            </>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </TableCard>
              )}
            </>
          )}
        </div>
      )}

      {tab === 'orders' && isSupervisor && (
        <div className="stack">
          <SectionHeader title={t(locale, 'com.orders')} />
          {orders.length === 0 ? (
            <EmptyState>{t(locale, 'com.empty')}</EmptyState>
          ) : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'com.code')}</th>
                  <th>{t(locale, 'com.direction')}</th>
                  <th>{t(locale, 'com.counterparty')}</th>
                  <th>{t(locale, 'com.date')}</th>
                  <th>{t(locale, 'com.product')}</th>
                  <th>{t(locale, 'com.unitPrice')}</th>
                  <th>{t(locale, 'com.total')}</th>
                  <th>{t(locale, 'com.status')}</th>
                  {isManager && <th>{t(locale, 'com.actions')}</th>}
                </tr>
              </thead>
              <tbody>
                {orders.map((o) => {
                  const first = o.lines[0]
                  return (
                    <tr key={o.id}>
                      <td><strong>{o.orderCode}</strong></td>
                      <td>{t(locale, `com.dir.${o.direction}`)}</td>
                      <td>{o.counterpartyName}</td>
                      <td>{fmtDate(o.orderDate, locale)}</td>
                      <td>{first ? `${first.productCode} · ${fmtNum(first.quantity, locale, 2)} ${first.uomCode}` : '—'}{o.lines.length > 1 ? ` (+${o.lines.length - 1})` : ''}</td>
                      <td>{first ? fmtMoney(first.unitPriceIdr, locale) : '—'}</td>
                      <td>{first ? fmtMoney(first.lineTotalIdr, locale) : '—'}</td>
                      <td><Badge tone={o.status === 'fulfilled' ? 'ok' : o.status === 'cancelled' ? 'neutral' : 'warn'}>{o.status}</Badge></td>
                      {isManager && (
                        <td>
                          {o.status === 'draft' && (
                            <Button variant="secondary" onClick={() => onOrderStatus?.(o.id, 'confirmed')}>
                              {t(locale, 'com.confirm')}
                            </Button>
                          )}
                          {(o.status === 'confirmed' || o.status === 'partial') && (
                            <Button variant="secondary" onClick={() => onOrderStatus?.(o.id, 'fulfilled')}>
                              {t(locale, 'com.fulfill')}
                            </Button>
                          )}
                          {o.status !== 'fulfilled' && o.status !== 'cancelled' && (
                            <Button variant="secondary" onClick={() => onOrderStatus?.(o.id, 'cancelled')}>
                              {t(locale, 'com.cancel')}
                            </Button>
                          )}
                        </td>
                      )}
                    </tr>
                  )
                })}
              </tbody>
            </TableCard>
          )}

          <SectionHeader title={t(locale, 'com.dispatches')} />
          {dispatches.length === 0 ? (
            <EmptyState>{t(locale, 'com.empty')}</EmptyState>
          ) : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'com.code')}</th>
                  <th>{t(locale, 'com.order')}</th>
                  <th>{t(locale, 'com.lot')}</th>
                  <th>{t(locale, 'com.ticket')}</th>
                  <th>{t(locale, 'com.qty')}</th>
                  <th>{t(locale, 'com.weightKg')}</th>
                  <th>{t(locale, 'com.date')}</th>
                  <th>{t(locale, 'harvestAge.toDispatch')}</th>
                </tr>
              </thead>
              <tbody>
                {dispatches.map((d) => (
                  <tr key={d.id}>
                    <td><strong>{d.dispatchCode}</strong></td>
                    <td>{d.orderCode}</td>
                    <td>{d.lotCode}</td>
                    <td>{d.ticketNo ?? '—'}</td>
                    <td>{fmtNum(d.quantity, locale, 2)} {d.uomCode}</td>
                    <td>{d.weightKg === null ? '—' : fmtNum(d.weightKg, locale, 2)}</td>
                    <td>{fmtDate(d.dispatchedOn, locale)}</td>
                    <td>{lotAge(harvestDates[d.traceLotId], new Date(`${d.dispatchedOn}T00:00:00`), locale) ?? '—'}</td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}
        </div>
      )}

      {tab === 'weighbridge' && isSupervisor && (
        <div className="stack">
          <SectionHeader title={t(locale, 'com.tickets')} />
          {tickets.length === 0 ? (
            <EmptyState>{t(locale, 'com.empty')}</EmptyState>
          ) : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'com.ticket')}</th>
                  <th>{t(locale, 'com.order')}</th>
                  <th>{t(locale, 'com.plate')}</th>
                  <th>{t(locale, 'com.grossKg')}</th>
                  <th>{t(locale, 'com.tareKg')}</th>
                  <th>{t(locale, 'com.netKg')}</th>
                  <th>{t(locale, 'com.deductionKg')}</th>
                  <th>{t(locale, 'com.payableKg')}</th>
                  <th>{t(locale, 'com.weighedAt')}</th>
                </tr>
              </thead>
              <tbody>
                {tickets.map((tk) => (
                  <tr key={tk.id}>
                    <td><strong>{tk.ticketNo}</strong></td>
                    <td>{tk.orderCode ?? '—'}</td>
                    <td>{tk.vehiclePlate}{tk.driverName ? ` · ${tk.driverName}` : ''}</td>
                    <td>{fmtNum(tk.grossKg, locale, 1)}</td>
                    <td>{fmtNum(tk.tareKg, locale, 1)}</td>
                    <td>{fmtNum(tk.netKg, locale, 1)}</td>
                    <td>{fmtNum(tk.deductionKg, locale, 1)}</td>
                    <td><strong>{fmtNum(tk.payableKg, locale, 1)}</strong></td>
                    <td>{fmtDate(tk.weighedAt.slice(0, 10), locale)}</td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}
        </div>
      )}

      {tab === 'invoices' && isManager && (
        <div className="stack">
          <SectionHeader title={t(locale, 'com.invoices')} />
          {invoices.length === 0 ? (
            <EmptyState>{t(locale, 'com.empty')}</EmptyState>
          ) : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'com.invoiceNo')}</th>
                  <th>{t(locale, 'com.direction')}</th>
                  <th>{t(locale, 'com.counterparty')}</th>
                  <th>{t(locale, 'com.order')}</th>
                  <th>{t(locale, 'com.issuedOn')}</th>
                  <th>{t(locale, 'com.subtotal')}</th>
                  <th>{t(locale, 'com.tax')}</th>
                  <th>{t(locale, 'com.total')}</th>
                  <th>{t(locale, 'com.status')}</th>
                  <th>{t(locale, 'com.actions')}</th>
                </tr>
              </thead>
              <tbody>
                {invoices.map((inv) => (
                  <tr key={inv.id}>
                    <td><strong>{inv.invoiceNo}</strong></td>
                    <td>{t(locale, `com.dir.${inv.direction}`)}</td>
                    <td>{inv.counterpartyName}</td>
                    <td>{inv.orderCode ?? '—'}</td>
                    <td>{fmtDate(inv.issuedOn, locale)}</td>
                    <td>{fmtMoney(inv.subtotalIdr, locale)}</td>
                    <td>{fmtMoney(inv.taxIdr, locale)}</td>
                    <td><strong>{fmtMoney(inv.totalIdr, locale)}</strong></td>
                    <td>
                      <Badge tone={inv.exported ? 'ok' : inv.status === 'issued' ? 'warn' : 'neutral'}>
                        {inv.exported ? t(locale, 'com.exportedBadge') : inv.status}
                      </Badge>
                    </td>
                    <td>
                      {inv.status === 'draft' && (
                        <Button variant="secondary" onClick={() => onInvoiceStatus?.(inv.id, 'issued')}>
                          {t(locale, 'com.issue')}
                        </Button>
                      )}
                      {inv.status !== 'voided' && (
                        <Button variant="secondary" onClick={() => onInvoiceStatus?.(inv.id, 'voided')}>
                          {t(locale, 'com.void')}
                        </Button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}
        </div>
      )}

      {tab === 'exports' && isManager && (
        <div className="stack">
          <SectionHeader title={t(locale, 'com.exportBatches')} />
          {exportBatches.length === 0 ? (
            <EmptyState>{t(locale, 'com.empty')}</EmptyState>
          ) : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'com.batchCode')}</th>
                  <th>{t(locale, 'com.target')}</th>
                  <th>{t(locale, 'com.invoiceCount')}</th>
                  <th>{t(locale, 'com.total')}</th>
                  <th>{t(locale, 'com.exportedAt')}</th>
                  <th>{t(locale, 'com.actions')}</th>
                </tr>
              </thead>
              <tbody>
                {exportBatches.map((b) => (
                  <tr key={b.id}>
                    <td><strong>{b.batchCode}</strong></td>
                    <td>{b.targetSystem}</td>
                    <td>{b.invoiceCount}</td>
                    <td>{fmtMoney(b.totalAmountIdr, locale)}</td>
                    <td>{fmtDate(b.exportedAt.slice(0, 10), locale)}</td>
                    <td>
                      <Button variant="secondary" onClick={() => onDownloadBatch?.(b)}>
                        {t(locale, 'com.downloadCsv')}
                      </Button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}
        </div>
      )}
    </section>
  )
}

export default function CommercePanel({ farm, locale }: { farm: Farm; locale: Locale }) {
  const toast = useToast()
  const isManager = atLeast(farm.role, 'manager')
  const isSupervisor = atLeast(farm.role, 'supervisor')
  const today = farmTodayIso(farm.timezone)

  const [tab, setTab] = useState<CommerceTab>('contacts')
  const [summary, setSummary] = useState<CommerceSummary | null>(null)
  const [counterparties, setCounterparties] = useState<Counterparty[]>([])
  const [contracts, setContracts] = useState<Contract[]>([])
  const [quotes, setQuotes] = useState<Quote[]>([])
  const [orders, setOrders] = useState<Order[]>([])
  const [tickets, setTickets] = useState<WeighbridgeTicket[]>([])
  const [dispatches, setDispatches] = useState<LotDispatch[]>([])
  const [invoices, setInvoices] = useState<Invoice[]>([])
  const [exportBatches, setExportBatches] = useState<ExportBatch[]>([])
  const [lots, setLots] = useState<ProductionLot[]>([])
  const [error, setError] = useState('')
  const [quoteWarning, setQuoteWarning] = useState('')

  // Form states — Counterparty
  const [cpCode, setCpCode] = useState('')
  const [cpName, setCpName] = useState('')
  const [cpKind, setCpKind] = useState('customer')
  // Form states — Contract
  const [ctCode, setCtCode] = useState('')
  const [ctDir, setCtDir] = useState('sale')
  const [ctCpId, setCtCpId] = useState('')
  const [ctProduct, setCtProduct] = useState('')
  const [ctUom, setCtUom] = useState('kg')
  const [ctPrice, setCtPrice] = useState('')
  const [ctMinQty, setCtMinQty] = useState('')
  const [ctMaxQty, setCtMaxQty] = useState('')
  const [ctValidFrom, setCtValidFrom] = useState(today)
  const [ctValidTo, setCtValidTo] = useState('')
  const [ctNotes, setCtNotes] = useState('')
  // Form states — Quote
  const [qtCode, setQtCode] = useState('')
  const [qtDir, setQtDir] = useState('sale')
  const [qtCpId, setQtCpId] = useState('')
  const [qtContractId, setQtContractId] = useState('')
  const [qtProduct, setQtProduct] = useState('')
  const [qtQty, setQtQty] = useState('')
  const [qtUom, setQtUom] = useState('kg')
  const [qtPrice, setQtPrice] = useState('')
  const [qtValidUntil, setQtValidUntil] = useState('')
  const [qtNotes, setQtNotes] = useState('')
  // Form states — Multi-line Order
  const [orderCode, setOrderCode] = useState('')
  const [orderCpId, setOrderCpId] = useState('')
  const [orderDir, setOrderDir] = useState('sale')
  const [orderContractId, setOrderContractId] = useState('')
  const [orderExpectedDate, setOrderExpectedDate] = useState('')
  const [orderLines, setOrderLines] = useState<OrderLineDraft[]>(() => [newLineDraft(0)])
  // Form states — Weighbridge ticket
  const [tkNo, setTkNo] = useState('')
  const [tkOrderId, setTkOrderId] = useState('')
  const [tkOrderSearch, setTkOrderSearch] = useState('')
  const [tkPlate, setTkPlate] = useState('')
  const [tkGross, setTkGross] = useState('')
  const [tkTare, setTkTare] = useState('')
  const [tkDed, setTkDed] = useState('0')
  // Form states — Dispatch
  const [dspCode, setDspCode] = useState('')
  const [dspOrderId, setDspOrderId] = useState('')
  const [dspTicketId, setDspTicketId] = useState('')
  const [dspLotId, setDspLotId] = useState('')
  const [dspLotSearch, setDspLotSearch] = useState('')
  const [carcassDates, setCarcassDates] = useState<Record<string, string>>({})
  const [dspQty, setDspQty] = useState('')
  const [dspUnit, setDspUnit] = useState('kg')
  // Form states — Invoice & Export
  const [invNo, setInvNo] = useState('')
  const [invCpId, setInvCpId] = useState('')
  const [invSub, setInvSub] = useState('')
  const [invTax, setInvTax] = useState('0')
  const [batchCode, setBatchCode] = useState('')
  const [batchFrom, setBatchFrom] = useState('')
  const [batchTo, setBatchTo] = useState('')

  const load = useCallback(async () => {
    try {
      const [sum, cps] = await Promise.all([
        api.commerceSummary(farm.id),
        api.commerceCounterparties(farm.id),
      ])
      setSummary(sum)
      setCounterparties(cps)
      if (isSupervisor) {
        const [ords, tks, dsps, lotRows, cues] = await Promise.all([
          api.commerceOrders(farm.id),
          api.commerceWeighbridgeTickets(farm.id),
          api.commerceDispatches(farm.id),
          api.lots(farm.id, { limit: 200 }),
          // carcass lots keep their date outside the lot record; the care cue carries it for a few days
          Promise.resolve().then(() => api.careCues(farm.id)).then((list) => list.cues).catch(() => []),
        ])
        setOrders(ords)
        setTickets(tks)
        setDispatches(dsps)
        setLots(lotRows)
        setCarcassDates(Object.fromEntries(cues
          .filter((c) => c.code === 'SINCE_HARVEST' && c.params.commodity === 'carcass')
          .map((c) => [String(c.params.traceLotId), String(c.params.harvestedOn)])))
      }
      if (isManager) {
        const [cts, qts, invs, exps] = await Promise.all([
          api.commerceContracts(farm.id),
          api.commerceQuotes(farm.id),
          api.commerceInvoices(farm.id),
          api.commerceExportBatches(farm.id),
        ])
        setContracts(cts)
        setQuotes(qts)
        setInvoices(invs)
        setExportBatches(exps)
      }
      setError('')
    } catch (e) {
      setError(msgOf(e))
    }
  }, [farm.id, isManager, isSupervisor])

  useEffect(() => {
    void load()
  }, [load])

  const filteredLots = useMemo(() => {
    const q = dspLotSearch.trim().toLowerCase()
    if (!q) return lots
    return lots.filter((l) => `${l.lotCode} ${l.productCode}`.toLowerCase().includes(q))
  }, [lots, dspLotSearch])

  const filteredTkOrders = useMemo(() => {
    const q = tkOrderSearch.trim().toLowerCase()
    if (!q) return orders
    return orders.filter((o) => `${o.orderCode} ${o.counterpartyName}`.toLowerCase().includes(q))
  }, [orders, tkOrderSearch])

  const orderSubtotal = useMemo(() => computeOrderSubtotal(orderLines), [orderLines])

  const [busy, setBusy] = useState(false)
  const idemRefs = useRef<Record<string, { body: string; key: string }>>({})
  const keyFor = (slot: string, body: unknown) => {
    const text = JSON.stringify(body)
    const cur = idemRefs.current[slot]
    if (cur && cur.body === text) return cur.key
    const key = makeIdempotencyKey()
    idemRefs.current[slot] = { body: text, key }
    return key
  }
  const clearKey = (slot: string) => { delete idemRefs.current[slot] }

  const submitCounterparty = async (e: FormEvent) => {
    e.preventDefault()
    if (busy) return
    const body = { code: cpCode, name: cpName, partyKind: cpKind }
    setBusy(true)
    try {
      await api.createCommerceCounterparty(farm.id, body, keyFor('cp', body))
      clearKey('cp')
      setCpCode(''); setCpName('')
      toast.success(t(locale, 'com.toast.created'))
      await load()
    } catch (err) {
      const m = msgOf(err)
      setError(m)
      toast.error(m)
    } finally {
      setBusy(false)
    }
  }

  const submitContract = async (e: FormEvent) => {
    e.preventDefault()
    if (busy) return
    if (ctValidTo && ctValidTo < ctValidFrom) {
      setError(t(locale, 'com.error.invalidDateRange'))
      return
    }
    const body = {
      contractCode: ctCode,
      direction: ctDir,
      counterpartyId: ctCpId,
      productCode: ctProduct,
      uomCode: ctUom,
      unitPriceIdr: ctPrice.trim() === '' ? null : Number(ctPrice),
      minQty: ctMinQty.trim() === '' ? null : Number(ctMinQty),
      maxQty: ctMaxQty.trim() === '' ? null : Number(ctMaxQty),
      validFrom: ctValidFrom,
      validTo: ctValidTo || null,
      notes: ctNotes.trim() || null,
    }
    setBusy(true)
    try {
      await api.createCommerceContract(farm.id, body, keyFor('ct', body))
      clearKey('ct')
      setCtCode(''); setCtProduct(''); setCtPrice(''); setCtMinQty(''); setCtMaxQty(''); setCtValidTo(''); setCtNotes('')
      toast.success(t(locale, 'com.toast.contractCreated'))
      await load()
    } catch (err) {
      const m = msgOf(err)
      setError(m)
      toast.error(m)
    } finally {
      setBusy(false)
    }
  }

  const submitQuote = async (e: FormEvent) => {
    e.preventDefault()
    const qty = Number(qtQty)
    if (!Number.isFinite(qty) || qty <= 0) {
      setError(t(locale, 'com.error.positiveQty'))
      return
    }
    setQuoteWarning('')
    try {
      const created = await api.createCommerceQuote(farm.id, {
        quoteCode: qtCode,
        direction: qtDir,
        counterpartyId: qtCpId,
        contractId: qtContractId || null,
        productCode: qtProduct,
        quantity: qty,
        uomCode: qtUom,
        unitPriceIdr: qtPrice.trim() === '' ? null : Number(qtPrice),
        validUntil: qtValidUntil || null,
        notes: qtNotes.trim() || null,
      }, makeIdempotencyKey())
      const maybeWarning = (created as unknown as { warning?: string; advisoryCode?: string })
      if (maybeWarning.warning === 'QUOTE_BELOW_BREAKEVEN' || maybeWarning.advisoryCode === 'QUOTE_BELOW_BREAKEVEN') {
        setQuoteWarning(t(locale, 'com.warning.belowBreakeven'))
        toast.warning(t(locale, 'com.warning.belowBreakeven'))
      } else {
        toast.success(t(locale, 'com.toast.quoteCreated'))
      }
      setQtCode(''); setQtProduct(''); setQtQty(''); setQtPrice(''); setQtValidUntil(''); setQtNotes(''); setQtContractId('')
      await load()
    } catch (err) {
      const m = msgOf(err)
      if (m.includes('QUOTE_BELOW_BREAKEVEN')) {
        setQuoteWarning(t(locale, 'com.warning.belowBreakeven'))
      }
      setError(m)
      toast.error(m)
    }
  }

  const submitOrder = async (e: FormEvent) => {
    e.preventDefault()
    const normalizedLines = orderLines.map((line) => ({
      productCode: line.productCode.trim(),
      grade: line.grade.trim() || null,
      quantity: Number(line.quantity),
      uomCode: line.uomCode.trim(),
      unitPriceIdr: line.unitPriceIdr.trim() === '' ? null : Number(line.unitPriceIdr),
    }))
    if (normalizedLines.some((l) => !l.productCode || !l.uomCode || !Number.isFinite(l.quantity) || l.quantity <= 0)) {
      setError(t(locale, 'com.error.positiveQty'))
      return
    }
    try {
      await api.createCommerceOrder(farm.id, {
        orderCode,
        direction: orderDir,
        counterpartyId: orderCpId,
        contractId: orderContractId || null,
        orderDate: today,
        expectedDate: orderExpectedDate || null,
        lines: normalizedLines,
      }, makeIdempotencyKey())
      setOrderCode(''); setOrderContractId(''); setOrderExpectedDate(''); setOrderLines([newLineDraft(0)])
      toast.success(t(locale, 'com.toast.orderCreated'))
      await load()
    } catch (err) {
      const m = msgOf(err)
      setError(m)
      toast.error(m)
    }
  }

  const submitDispatch = async (e: FormEvent) => {
    e.preventDefault()
    const chosenLot = lots.find((l) => l.id === dspLotId)
    if (chosenLot && isLotHeldForDispatch(chosenLot)) {
      setError(t(locale, 'com.error.lotHeld'))
      return
    }
    try {
      await api.createCommerceDispatch(farm.id, {
        dispatchCode: dspCode,
        orderId: dspOrderId,
        traceLotId: dspLotId,
        weighbridgeTicketId: dspTicketId || null,
        quantity: Number(dspQty),
        uomCode: dspUnit,
        dispatchedOn: today,
      }, makeIdempotencyKey())
      setDspCode(''); setDspLotId(''); setDspTicketId(''); setDspQty('')
      toast.success(t(locale, 'com.toast.created'))
      await load()
    } catch (err) {
      const m = msgOf(err)
      setError(m)
      toast.error(m)
    }
  }

  const submitTicket = async (e: FormEvent) => {
    e.preventDefault()
    if (busy) return
    const body = {
      ticketNo: tkNo,
      orderId: tkOrderId || null,
      vehiclePlate: tkPlate,
      grossKg: Number(tkGross),
      tareKg: Number(tkTare),
      deductionKg: Number(tkDed || '0'),
    }
    setBusy(true)
    try {
      await api.createCommerceWeighbridgeTicket(farm.id, {
        ...body,
        weighedAt: new Date().toISOString(),
      }, keyFor('ticket', body))
      clearKey('ticket')
      setTkNo(''); setTkOrderId(''); setTkPlate(''); setTkGross(''); setTkTare(''); setTkDed('0')
      toast.success(t(locale, 'com.toast.created'))
      await load()
    } catch (err) {
      const m = msgOf(err)
      setError(m)
      toast.error(m)
    } finally {
      setBusy(false)
    }
  }

  const submitInvoice = async (e: FormEvent) => {
    e.preventDefault()
    if (busy) return
    const body = {
      invoiceNo: invNo,
      direction: 'sale',
      counterpartyId: invCpId,
      issuedOn: today,
      subtotalIdr: Number(invSub),
      taxIdr: Number(invTax || '0'),
    }
    setBusy(true)
    try {
      await api.createCommerceInvoice(farm.id, body, keyFor('invoice', body))
      clearKey('invoice')
      setInvNo(''); setInvSub(''); setInvTax('0')
      toast.success(t(locale, 'com.toast.created'))
      await load()
    } catch (err) {
      const m = msgOf(err)
      setError(m)
      toast.error(m)
    } finally {
      setBusy(false)
    }
  }

  const submitBatch = async (e: FormEvent) => {
    e.preventDefault()
    try {
      const batch = await api.createCommerceExportBatch(farm.id, {
        batchCode,
        fromDate: batchFrom || null,
        toDate: batchTo || null,
      }, makeIdempotencyKey())
      setBatchCode('')
      if (batch.items.length > 0) {
        downloadCsv(`commerce-${batch.batchCode}.csv`, batchToCsvRows(batch))
      }
      await load()
    } catch (err) { setError(msgOf(err)) }
  }

  const downloadBatch = async (batch: ExportBatch) => {
    const items = batch.items.length > 0 ? batch.items : await api.commerceExportBatchRows(farm.id, batch.id)
    downloadCsv(`commerce-${batch.batchCode}.csv`, batchToCsvRows({ ...batch, items }))
  }

  const harvestDates: Record<string, string> = {
    ...carcassDates,
    ...Object.fromEntries(lots.flatMap((l) => (l.harvestedOn ? [[l.id, l.harvestedOn]] : []))),
  }
  const dspLotAge = lotAge(harvestDates[dspLotId], new Date(), locale)

  return (
    <CommerceView
      locale={locale}
      tab={tab}
      isManager={isManager}
      isSupervisor={isSupervisor}
      summary={summary}
      counterparties={counterparties}
      contracts={contracts}
      quotes={quotes}
      orders={orders}
      tickets={tickets}
      dispatches={dispatches}
      harvestDates={harvestDates}
      invoices={invoices}
      exportBatches={exportBatches}
      error={error}
      onTab={setTab}
      onDownloadBatch={(b) => void downloadBatch(b)}
      onToggleCounterparty={(cp) => void api.updateCommerceCounterparty(farm.id, cp.id, { active: !cp.active }).then(load).catch((e) => setError(msgOf(e)))}
      onContractStatus={(id, status) => void api.updateCommerceContractStatus(farm.id, id, status).then(load).catch((e) => setError(msgOf(e)))}
      onQuoteStatus={(id, status) => void api.updateCommerceQuoteStatus(farm.id, id, status).then(load).catch((e) => setError(msgOf(e)))}
      onOrderStatus={(id, status) => void api.updateCommerceOrderStatus(farm.id, id, status).then(load).catch((e) => setError(msgOf(e)))}
      onInvoiceStatus={(id, status) => void api.updateCommerceInvoiceStatus(farm.id, id, status).then(load).catch((e) => setError(msgOf(e)))}
    >
      {tab === 'partnerships' && (
        <PartnershipTab
          farm={farm}
          locale={locale}
          isManager={isManager}
          counterparties={counterparties}
        />
      )}

      {tab === 'contacts' && isManager && (
        <div className="stack mb-4">
          <Card>
            <h4 className="m-0 mb-2 text-sm font-semibold">{t(locale, 'com.addContact')}</h4>
            <form className="form-row" onSubmit={(e) => void submitCounterparty(e)}>
              <input aria-label={t(locale, 'com.code')} placeholder={t(locale, 'com.code')} value={cpCode} onChange={(e) => setCpCode(e.target.value)} required />
              <input aria-label={t(locale, 'com.name')} placeholder={t(locale, 'com.name')} value={cpName} onChange={(e) => setCpName(e.target.value)} required />
              <select aria-label={t(locale, 'com.counterparty')} value={cpKind} onChange={(e) => setCpKind(e.target.value)}>
                <option value="customer">{t(locale, 'com.kind.customer')}</option>
                <option value="supplier">{t(locale, 'com.kind.supplier')}</option>
                <option value="both">{t(locale, 'com.kind.both')}</option>
                <option value="partner">{t(locale, 'com.kind.partner')}</option>
              </select>
              <Button type="submit" disabled={busy}>{t(locale, 'com.addContact')}</Button>
            </form>
          </Card>

          <Card>
            <h4 className="m-0 mb-2 text-sm font-semibold">{t(locale, 'com.addContract')}</h4>
            <form className="grid gap-2 md:grid-cols-4" onSubmit={(e) => void submitContract(e)}>
              <input aria-label={t(locale, 'com.code')} placeholder={t(locale, 'com.code')} value={ctCode} onChange={(e) => setCtCode(e.target.value)} required />
              <select aria-label={t(locale, 'com.direction')} value={ctDir} onChange={(e) => setCtDir(e.target.value)}>
                <option value="sale">{t(locale, 'com.dir.sale')}</option>
                <option value="purchase">{t(locale, 'com.dir.purchase')}</option>
              </select>
              <select aria-label={t(locale, 'com.counterparty')} value={ctCpId} onChange={(e) => setCtCpId(e.target.value)} required>
                <option value="">{t(locale, 'com.counterparty')}</option>
                {counterparties.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
              </select>
              <input aria-label={t(locale, 'com.product')} placeholder={t(locale, 'com.product')} value={ctProduct} onChange={(e) => setCtProduct(e.target.value)} required />
              <input aria-label={t(locale, 'com.unit')} placeholder={t(locale, 'com.unit')} value={ctUom} onChange={(e) => setCtUom(e.target.value)} required />
              <input aria-label={t(locale, 'com.unitPrice')} className="tabular-nums" type="number" step="0.01" min="0" placeholder={t(locale, 'com.unitPrice')} value={ctPrice} onChange={(e) => setCtPrice(e.target.value)} />
              <input aria-label={t(locale, 'com.minQty')} className="tabular-nums" type="number" step="0.01" min="0" placeholder={t(locale, 'com.minQty')} value={ctMinQty} onChange={(e) => setCtMinQty(e.target.value)} />
              <input aria-label={t(locale, 'com.maxQty')} className="tabular-nums" type="number" step="0.01" min="0" placeholder={t(locale, 'com.maxQty')} value={ctMaxQty} onChange={(e) => setCtMaxQty(e.target.value)} />
              <input className="tabular-nums" type="date" aria-label={t(locale, 'com.validFrom')} value={ctValidFrom} onChange={(e) => setCtValidFrom(e.target.value)} required />
              <input className="tabular-nums" type="date" aria-label={t(locale, 'com.validTo')} value={ctValidTo} onChange={(e) => setCtValidTo(e.target.value)} />
              <input aria-label={t(locale, 'com.notes')} placeholder={t(locale, 'com.notes')} value={ctNotes} onChange={(e) => setCtNotes(e.target.value)} className="md:col-span-2" />
              <div>
                <Button type="submit" disabled={busy}>{t(locale, 'com.addContract')}</Button>
              </div>
            </form>
          </Card>

          <Card>
            <h4 className="m-0 mb-2 text-sm font-semibold">{t(locale, 'com.addQuote')}</h4>
            {quoteWarning && <Notice tone="warn">{quoteWarning}</Notice>}
            <form className="grid gap-2 md:grid-cols-4" onSubmit={(e) => void submitQuote(e)}>
              <input aria-label={t(locale, 'com.code')} placeholder={t(locale, 'com.code')} value={qtCode} onChange={(e) => setQtCode(e.target.value)} required />
              <select aria-label={t(locale, 'com.direction')} value={qtDir} onChange={(e) => setQtDir(e.target.value)}>
                <option value="sale">{t(locale, 'com.dir.sale')}</option>
                <option value="purchase">{t(locale, 'com.dir.purchase')}</option>
              </select>
              <select aria-label={t(locale, 'com.counterparty')} value={qtCpId} onChange={(e) => setQtCpId(e.target.value)} required>
                <option value="">{t(locale, 'com.counterparty')}</option>
                {counterparties.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
              </select>
              <select aria-label={t(locale, 'com.optionalContract')} value={qtContractId} onChange={(e) => setQtContractId(e.target.value)}>
                <option value="">{t(locale, 'com.optionalContract')}</option>
                {contracts.map((ct) => <option key={ct.id} value={ct.id}>{ct.contractCode} · {ct.productCode}</option>)}
              </select>
              <input aria-label={t(locale, 'com.product')} placeholder={t(locale, 'com.product')} value={qtProduct} onChange={(e) => setQtProduct(e.target.value)} required />
              <input aria-label={t(locale, 'com.qty')} className="tabular-nums" type="number" step="0.01" min="0.01" placeholder={t(locale, 'com.qty')} value={qtQty} onChange={(e) => setQtQty(e.target.value)} required />
              <input aria-label={t(locale, 'com.unit')} placeholder={t(locale, 'com.unit')} value={qtUom} onChange={(e) => setQtUom(e.target.value)} required />
              <input aria-label={t(locale, 'com.unitPrice')} className="tabular-nums" type="number" step="0.01" min="0" placeholder={t(locale, 'com.unitPrice')} value={qtPrice} onChange={(e) => setQtPrice(e.target.value)} />
              <input className="tabular-nums" type="date" aria-label={t(locale, 'com.validUntil')} value={qtValidUntil} onChange={(e) => setQtValidUntil(e.target.value)} />
              <input aria-label={t(locale, 'com.notes')} placeholder={t(locale, 'com.notes')} value={qtNotes} onChange={(e) => setQtNotes(e.target.value)} className="md:col-span-2" />
              <div>
                <Button type="submit" disabled={busy}>{t(locale, 'com.addQuote')}</Button>
              </div>
            </form>
          </Card>
        </div>
      )}
      {tab === 'orders' && isSupervisor && (
        <div className="stack mb-4">
          {isManager && (
            <Card>
              <h4 className="m-0 mb-2 text-sm font-semibold">{t(locale, 'com.addOrder')}</h4>
              <form className="space-y-3" onSubmit={(e) => void submitOrder(e)}>
                <div className="grid gap-2 md:grid-cols-5">
                  <input placeholder={t(locale, 'com.code')} value={orderCode} onChange={(e) => setOrderCode(e.target.value)} required />
                  <select value={orderDir} onChange={(e) => setOrderDir(e.target.value)}>
                    <option value="sale">{t(locale, 'com.dir.sale')}</option>
                    <option value="purchase">{t(locale, 'com.dir.purchase')}</option>
                  </select>
                  <select value={orderCpId} onChange={(e) => setOrderCpId(e.target.value)} required>
                    <option value="">{t(locale, 'com.counterparty')}</option>
                    {counterparties.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
                  </select>
                  <select value={orderContractId} onChange={(e) => setOrderContractId(e.target.value)}>
                    <option value="">{t(locale, 'com.optionalContract')}</option>
                    {contracts.map((ct) => <option key={ct.id} value={ct.id}>{ct.contractCode} · {ct.productCode}</option>)}
                  </select>
                  <input className="tabular-nums" type="date" aria-label={t(locale, 'com.expectedDate')} value={orderExpectedDate} onChange={(e) => setOrderExpectedDate(e.target.value)} />
                </div>

                <div className="space-y-2">
                  {orderLines.map((line, idx) => {
                    const lineTotal = computeOrderLineTotal(line)
                    return (
                      <div key={line.id} className="grid items-center gap-2 md:grid-cols-6">
                        <input
                          placeholder={t(locale, 'com.product')}
                          value={line.productCode}
                          onChange={(e) => setOrderLines((prev) => prev.map((r) => (r.id === line.id ? { ...r, productCode: e.target.value } : r)))}
                          required
                        />
                        <input
                          placeholder={t(locale, 'com.grade')}
                          value={line.grade}
                          onChange={(e) => setOrderLines((prev) => prev.map((r) => (r.id === line.id ? { ...r, grade: e.target.value } : r)))}
                        />
                        <input
                          className="tabular-nums"
                          type="number"
                          step="0.01"
                          min="0.01"
                          placeholder={t(locale, 'com.qty')}
                          value={line.quantity}
                          onChange={(e) => setOrderLines((prev) => prev.map((r) => (r.id === line.id ? { ...r, quantity: e.target.value } : r)))}
                          required
                        />
                        <input
                          placeholder={t(locale, 'com.unit')}
                          value={line.uomCode}
                          onChange={(e) => setOrderLines((prev) => prev.map((r) => (r.id === line.id ? { ...r, uomCode: e.target.value } : r)))}
                          required
                        />
                        <input
                          className="tabular-nums"
                          type="number"
                          step="0.01"
                          min="0"
                          placeholder={t(locale, 'com.unitPrice')}
                          value={line.unitPriceIdr}
                          onChange={(e) => setOrderLines((prev) => prev.map((r) => (r.id === line.id ? { ...r, unitPriceIdr: e.target.value } : r)))}
                        />
                        <div className="flex items-center justify-between gap-2">
                          <span className="text-xs font-medium tabular-nums">
                            {lineTotal === null ? '—' : `${fmtNum(lineTotal, locale, 0)} IDR`}
                          </span>
                          <Button
                            type="button"
                            variant="secondary"
                            aria-label={t(locale, 'com.removeLine')}
                            disabled={orderLines.length <= 1}
                            onClick={() => setOrderLines((prev) => prev.filter((r) => r.id !== line.id))}
                          >
                            <Trash2 size={14} aria-hidden="true" />
                          </Button>
                        </div>
                      </div>
                    )
                  })}
                </div>

                <div className="flex flex-wrap items-center justify-between gap-2 border-t pt-2">
                  <Button
                    type="button"
                    variant="secondary"
                    onClick={() => setOrderLines((prev) => [...prev, newLineDraft(prev.length)])}
                  >
                    <Plus size={14} className="mr-1" aria-hidden="true" />
                    {t(locale, 'com.addLine')}
                  </Button>
                  <div className="flex items-center gap-3">
                    <span className="text-sm font-medium tabular-nums">
                      {t(locale, 'com.orderSubtotal')}:{' '}
                      {orderSubtotal.total === null ? '—' : `${fmtNum(orderSubtotal.total, locale, 0)} IDR`}
                    </span>
                    <Button type="submit">{t(locale, 'com.addOrder')}</Button>
                  </div>
                </div>
              </form>
            </Card>
          )}

          <Card>
            <h4 className="m-0 mb-2 text-sm font-semibold">{t(locale, 'com.addDispatch')}</h4>
            <form className="grid gap-2 md:grid-cols-4" onSubmit={(e) => void submitDispatch(e)}>
              <input placeholder={t(locale, 'com.code')} value={dspCode} onChange={(e) => setDspCode(e.target.value)} required />
              <select value={dspOrderId} onChange={(e) => setDspOrderId(e.target.value)} required>
                <option value="">{t(locale, 'com.order')}</option>
                {orders.map((o) => <option key={o.id} value={o.id}>{o.orderCode} · {o.counterpartyName}</option>)}
              </select>
              <select value={dspTicketId} onChange={(e) => setDspTicketId(e.target.value)}>
                <option value="">{t(locale, 'com.optionalTicket')}</option>
                {tickets.filter((tk) => !tk.voided).map((tk) => (
                  <option key={tk.id} value={tk.id}>{tk.ticketNo} · {fmtNum(tk.netKg, locale, 1)} kg</option>
                ))}
              </select>
              <input
                type="search"
                placeholder={t(locale, 'com.searchLot')}
                value={dspLotSearch}
                onChange={(e) => setDspLotSearch(e.target.value)}
              />
              <select value={dspLotId} onChange={(e) => setDspLotId(e.target.value)} required className="md:col-span-2">
                <option value="">{t(locale, 'com.lot')}</option>
                {filteredLots.map((lot) => {
                  const held = isLotHeldForDispatch(lot)
                  return (
                    <option key={lot.id} value={lot.id} disabled={held}>
                      {formatLotOption(lot, locale)}
                    </option>
                  )
                })}
              </select>
              {dspLotAge && <p className="muted md:col-span-4">{t(locale, 'harvestAge.since', { age: dspLotAge })}</p>}
              <input className="tabular-nums" type="number" step="0.01" min="0.01" placeholder={t(locale, 'com.qty')} value={dspQty} onChange={(e) => setDspQty(e.target.value)} required />
              <input placeholder={t(locale, 'com.unit')} value={dspUnit} onChange={(e) => setDspUnit(e.target.value)} required />
              <div>
                <Button type="submit">{t(locale, 'com.addDispatch')}</Button>
              </div>
            </form>
          </Card>
        </div>
      )}
      {tab === 'weighbridge' && isSupervisor && (
        <Card className="mb-4">
          <form className="grid gap-2 md:grid-cols-4" onSubmit={(e) => void submitTicket(e)}>
            <input placeholder={t(locale, 'com.ticket')} value={tkNo} onChange={(e) => setTkNo(e.target.value)} required />
            <input
              type="search"
              placeholder={t(locale, 'com.searchOrder')}
              value={tkOrderSearch}
              onChange={(e) => setTkOrderSearch(e.target.value)}
            />
            <select value={tkOrderId} onChange={(e) => setTkOrderId(e.target.value)} className="md:col-span-2">
              <option value="">{t(locale, 'com.optionalOrder')}</option>
              {filteredTkOrders.map((o) => <option key={o.id} value={o.id}>{o.orderCode} · {o.counterpartyName}</option>)}
            </select>
            <input placeholder={t(locale, 'com.plate')} value={tkPlate} onChange={(e) => setTkPlate(e.target.value)} required />
            <input className="tabular-nums" type="number" step="0.01" min="0.01" placeholder={t(locale, 'com.grossKg')} value={tkGross} onChange={(e) => setTkGross(e.target.value)} required />
            <input className="tabular-nums" type="number" step="0.01" min="0" placeholder={t(locale, 'com.tareKg')} value={tkTare} onChange={(e) => setTkTare(e.target.value)} required />
            <input className="tabular-nums" type="number" step="0.01" min="0" placeholder={t(locale, 'com.deductionKg')} value={tkDed} onChange={(e) => setTkDed(e.target.value)} />
            <div>
              <Button type="submit">{t(locale, 'com.addTicket')}</Button>
            </div>
          </form>
        </Card>
      )}
      {tab === 'invoices' && isManager && (
        <Card className="mb-4">
          <form className="form-row" onSubmit={(e) => void submitInvoice(e)}>
            <input placeholder={t(locale, 'com.invoiceNo')} value={invNo} onChange={(e) => setInvNo(e.target.value)} required />
            <select value={invCpId} onChange={(e) => setInvCpId(e.target.value)} required>
              <option value="">{t(locale, 'com.counterparty')}</option>
              {counterparties.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
            </select>
            <input type="number" step="0.01" placeholder={t(locale, 'com.subtotal')} value={invSub} onChange={(e) => setInvSub(e.target.value)} required />
            <input type="number" step="0.01" placeholder={t(locale, 'com.tax')} value={invTax} onChange={(e) => setInvTax(e.target.value)} />
            <Button type="submit">{t(locale, 'com.addInvoice')}</Button>
          </form>
        </Card>
      )}
      {tab === 'exports' && isManager && (
        <Card className="mb-4">
          <form className="form-row" onSubmit={(e) => void submitBatch(e)}>
            <input placeholder={t(locale, 'com.batchCode')} value={batchCode} onChange={(e) => setBatchCode(e.target.value)} required />
            <input type="date" aria-label={t(locale, 'com.fromDate')} value={batchFrom} onChange={(e) => setBatchFrom(e.target.value)} />
            <input type="date" aria-label={t(locale, 'com.toDate')} value={batchTo} onChange={(e) => setBatchTo(e.target.value)} />
            <Button type="submit">{t(locale, 'com.createBatch')}</Button>
          </form>
        </Card>
      )}
    </CommerceView>
  )
}
