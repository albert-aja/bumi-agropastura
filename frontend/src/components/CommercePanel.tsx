import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { ClipboardList, FileSpreadsheet, Receipt, Scale, Truck, Users } from 'lucide-react'
import { api } from '../api/client'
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
  Quote,
  WeighbridgeTicket,
} from '../types/api'
import { Badge, Button, Card, EmptyState, KpiCard, Notice, PageHeader, SectionHeader, SegmentedTabs, TableCard } from './ui'
import { farmTodayIso } from '../lib/farmDate'

export type CommerceTab = 'contacts' | 'orders' | 'weighbridge' | 'invoices' | 'exports'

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
  const [error, setError] = useState('')

  // Form states
  const [cpCode, setCpCode] = useState('')
  const [cpName, setCpName] = useState('')
  const [cpKind, setCpKind] = useState('customer')
  const [orderCode, setOrderCode] = useState('')
  const [orderCpId, setOrderCpId] = useState('')
  const [orderDir, setOrderDir] = useState('sale')
  const [orderProduct, setOrderProduct] = useState('')
  const [orderQty, setOrderQty] = useState('')
  const [orderUnit, setOrderUnit] = useState('kg')
  const [orderPrice, setOrderPrice] = useState('')
  const [tkNo, setTkNo] = useState('')
  const [tkPlate, setTkPlate] = useState('')
  const [tkGross, setTkGross] = useState('')
  const [tkTare, setTkTare] = useState('')
  const [tkDed, setTkDed] = useState('0')
  const [dspCode, setDspCode] = useState('')
  const [dspOrderId, setDspOrderId] = useState('')
  const [dspLotId, setDspLotId] = useState('')
  const [dspQty, setDspQty] = useState('')
  const [dspUnit, setDspUnit] = useState('kg')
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
        const [ords, tks, dsps] = await Promise.all([
          api.commerceOrders(farm.id),
          api.commerceWeighbridgeTickets(farm.id),
          api.commerceDispatches(farm.id),
        ])
        setOrders(ords)
        setTickets(tks)
        setDispatches(dsps)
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

  const submitCounterparty = async (e: FormEvent) => {
    e.preventDefault()
    try {
      await api.createCommerceCounterparty(farm.id, { code: cpCode, name: cpName, partyKind: cpKind }, makeIdempotencyKey())
      setCpCode(''); setCpName('')
      await load()
    } catch (err) { setError(msgOf(err)) }
  }

  const submitOrder = async (e: FormEvent) => {
    e.preventDefault()
    try {
      await api.createCommerceOrder(farm.id, {
        orderCode,
        direction: orderDir,
        counterpartyId: orderCpId,
        orderDate: today,
        lines: [{
          productCode: orderProduct,
          quantity: Number(orderQty),
          uomCode: orderUnit,
          unitPriceIdr: orderPrice.trim() === '' ? null : Number(orderPrice),
        }],
      }, makeIdempotencyKey())
      setOrderCode(''); setOrderProduct(''); setOrderQty(''); setOrderPrice('')
      await load()
    } catch (err) { setError(msgOf(err)) }
  }

  const submitDispatch = async (e: FormEvent) => {
    e.preventDefault()
    try {
      await api.createCommerceDispatch(farm.id, {
        dispatchCode: dspCode,
        orderId: dspOrderId,
        traceLotId: dspLotId,
        quantity: Number(dspQty),
        uomCode: dspUnit,
        dispatchedOn: today,
      }, makeIdempotencyKey())
      setDspCode(''); setDspLotId(''); setDspQty('')
      await load()
    } catch (err) { setError(msgOf(err)) }
  }

  const submitTicket = async (e: FormEvent) => {
    e.preventDefault()
    try {
      await api.createCommerceWeighbridgeTicket(farm.id, {
        ticketNo: tkNo,
        vehiclePlate: tkPlate,
        grossKg: Number(tkGross),
        tareKg: Number(tkTare),
        deductionKg: Number(tkDed || '0'),
        weighedAt: new Date().toISOString(),
      }, makeIdempotencyKey())
      setTkNo(''); setTkPlate(''); setTkGross(''); setTkTare(''); setTkDed('0')
      await load()
    } catch (err) { setError(msgOf(err)) }
  }

  const submitInvoice = async (e: FormEvent) => {
    e.preventDefault()
    try {
      await api.createCommerceInvoice(farm.id, {
        invoiceNo: invNo,
        direction: 'sale',
        counterpartyId: invCpId,
        issuedOn: today,
        subtotalIdr: Number(invSub),
        taxIdr: Number(invTax || '0'),
      }, makeIdempotencyKey())
      setInvNo(''); setInvSub(''); setInvTax('0')
      await load()
    } catch (err) { setError(msgOf(err)) }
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
      {tab === 'contacts' && isManager && (
        <Card className="mb-4">
          <form className="form-row" onSubmit={(e) => void submitCounterparty(e)}>
            <input placeholder={t(locale, 'com.code')} value={cpCode} onChange={(e) => setCpCode(e.target.value)} required />
            <input placeholder={t(locale, 'com.name')} value={cpName} onChange={(e) => setCpName(e.target.value)} required />
            <select value={cpKind} onChange={(e) => setCpKind(e.target.value)}>
              <option value="customer">{t(locale, 'com.kind.customer')}</option>
              <option value="supplier">{t(locale, 'com.kind.supplier')}</option>
              <option value="both">{t(locale, 'com.kind.both')}</option>
            </select>
            <Button type="submit">{t(locale, 'com.addContact')}</Button>
          </form>
        </Card>
      )}
      {tab === 'orders' && isSupervisor && (
        <Card className="mb-4">
          {isManager && (
            <form className="form-row mb-3" onSubmit={(e) => void submitOrder(e)}>
              <input placeholder={t(locale, 'com.code')} value={orderCode} onChange={(e) => setOrderCode(e.target.value)} required />
              <select value={orderDir} onChange={(e) => setOrderDir(e.target.value)}>
                <option value="sale">{t(locale, 'com.dir.sale')}</option>
                <option value="purchase">{t(locale, 'com.dir.purchase')}</option>
              </select>
              <select value={orderCpId} onChange={(e) => setOrderCpId(e.target.value)} required>
                <option value="">{t(locale, 'com.counterparty')}</option>
                {counterparties.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
              </select>
              <input placeholder={t(locale, 'com.product')} value={orderProduct} onChange={(e) => setOrderProduct(e.target.value)} required />
              <input type="number" step="0.01" placeholder={t(locale, 'com.qty')} value={orderQty} onChange={(e) => setOrderQty(e.target.value)} required />
              <input placeholder={t(locale, 'com.unit')} value={orderUnit} onChange={(e) => setOrderUnit(e.target.value)} required />
              <input type="number" step="0.01" placeholder={t(locale, 'com.unitPrice')} value={orderPrice} onChange={(e) => setOrderPrice(e.target.value)} />
              <Button type="submit">{t(locale, 'com.addOrder')}</Button>
            </form>
          )}
          <form className="form-row" onSubmit={(e) => void submitDispatch(e)}>
            <input placeholder={t(locale, 'com.code')} value={dspCode} onChange={(e) => setDspCode(e.target.value)} required />
            <select value={dspOrderId} onChange={(e) => setDspOrderId(e.target.value)} required>
              <option value="">{t(locale, 'com.order')}</option>
              {orders.map((o) => <option key={o.id} value={o.id}>{o.orderCode}</option>)}
            </select>
            <input placeholder={t(locale, 'com.lot')} value={dspLotId} onChange={(e) => setDspLotId(e.target.value)} required />
            <input type="number" step="0.01" placeholder={t(locale, 'com.qty')} value={dspQty} onChange={(e) => setDspQty(e.target.value)} required />
            <input placeholder={t(locale, 'com.unit')} value={dspUnit} onChange={(e) => setDspUnit(e.target.value)} required />
            <Button type="submit">{t(locale, 'com.addDispatch')}</Button>
          </form>
        </Card>
      )}
      {tab === 'weighbridge' && isSupervisor && (
        <Card className="mb-4">
          <form className="form-row" onSubmit={(e) => void submitTicket(e)}>
            <input placeholder={t(locale, 'com.ticket')} value={tkNo} onChange={(e) => setTkNo(e.target.value)} required />
            <input placeholder={t(locale, 'com.plate')} value={tkPlate} onChange={(e) => setTkPlate(e.target.value)} required />
            <input type="number" step="0.01" placeholder={t(locale, 'com.grossKg')} value={tkGross} onChange={(e) => setTkGross(e.target.value)} required />
            <input type="number" step="0.01" placeholder={t(locale, 'com.tareKg')} value={tkTare} onChange={(e) => setTkTare(e.target.value)} required />
            <input type="number" step="0.01" placeholder={t(locale, 'com.deductionKg')} value={tkDed} onChange={(e) => setTkDed(e.target.value)} />
            <Button type="submit">{t(locale, 'com.addTicket')}</Button>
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
