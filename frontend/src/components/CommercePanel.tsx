import { ReferencePriceCard } from './ReferencePriceCard'
import { useCallback, useEffect, useRef, useState } from 'react'
import { ClipboardList, FileSpreadsheet, Receipt, Scale, Truck, Users } from 'lucide-react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { downloadCsv } from '../lib/csv'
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
import { KpiCard, Notice, PageHeader, SegmentedTabs, useToast } from './ui'
import PartnershipTab from './commerce/PartnershipTab'
import ContactsTab, { ContactsTables } from './commerce/ContactsTab'
import OrdersTab, { OrdersTables } from './commerce/OrdersTab'
import WeighbridgeTab, { WeighbridgeTables } from './commerce/WeighbridgeTab'
import InvoicesTab, { InvoicesTables } from './commerce/InvoicesTab'
import ExportsTab, { ExportsTables } from './commerce/ExportsTab'
import DispatchTab from './commerce/DispatchTab'
import type { CommerceForms } from './commerce/formContext'
import { batchToCsvRows, fmtMoney, laborToCsvRows, msgOf } from './commerce/commerceMath'
import { farmTodayIso } from '../lib/farmDate'

export { computeOrderLineTotal, computeOrderSubtotal, formatLotOption, isLotHeldForDispatch } from './commerce/commerceMath'
export type { OrderLineDraft } from './commerce/commerceMath'

export type CommerceTab = 'dispatch' | 'contacts' | 'orders' | 'weighbridge' | 'invoices' | 'exports' | 'partnerships'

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
    { id: 'dispatch', label: t(locale, 'com.tab.dispatch') },
    // a dispatch clerk reads sales orders (without prices) and books weighbridge tickets
    { id: 'orders', label: t(locale, isSupervisor ? 'com.tab.orders' : 'com.orders') },
    { id: 'weighbridge', label: t(locale, 'com.tab.weighbridge') },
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
        <ContactsTables
          locale={locale}
          isManager={isManager}
          counterparties={counterparties}
          contracts={contracts}
          quotes={quotes}
          onToggleCounterparty={onToggleCounterparty}
          onContractStatus={onContractStatus}
          onQuoteStatus={onQuoteStatus}
        />
      )}

      {tab === 'orders' && (
        <OrdersTables
          locale={locale}
          isManager={isManager}
          showPrices={isSupervisor}
          orders={orders}
          dispatches={dispatches}
          harvestDates={harvestDates}
          onOrderStatus={onOrderStatus}
        />
      )}

      {tab === 'weighbridge' && <WeighbridgeTables locale={locale} tickets={tickets} />}

      {tab === 'invoices' && isManager && (
        <InvoicesTables locale={locale} invoices={invoices} onInvoiceStatus={onInvoiceStatus} />
      )}

      {tab === 'exports' && isManager && (
        <ExportsTables locale={locale} exportBatches={exportBatches} onDownloadBatch={onDownloadBatch} />
      )}
    </section>
  )
}

export default function CommercePanel({ farm, locale }: { farm: Farm; locale: Locale }) {
  const toast = useToast()
  const isManager = atLeast(farm.role, 'manager')
  const isSupervisor = atLeast(farm.role, 'supervisor')
  const today = farmTodayIso(farm.timezone)

  const [tab, setTab] = useState<CommerceTab>(isSupervisor ? 'contacts' : 'dispatch')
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

  const [carcassDates, setCarcassDates] = useState<Record<string, string>>({})

  const load = useCallback(async () => {
    try {
      const [sum, cps] = await Promise.all([
        api.commerceSummary(farm.id),
        api.commerceCounterparties(farm.id),
      ])
      setSummary(sum)
      setCounterparties(cps)
      const [ords, tks] = await Promise.all([api.commerceOrders(farm.id), api.commerceWeighbridgeTickets(farm.id)])
      setOrders(ords)
      setTickets(tks)
      if (isSupervisor) {
        const [dsps, lotRows, cues] = await Promise.all([
          api.commerceDispatches(farm.id),
          api.lots(farm.id, { limit: 200 }),
          // carcass lots keep their date outside the lot record; the care cue carries it for a few days
          Promise.resolve().then(() => api.careCues(farm.id)).then((list) => list.cues).catch(() => []),
        ])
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

  const downloadBatch = async (batch: ExportBatch) => {
    const items = batch.items.length > 0 ? batch.items : await api.commerceExportBatchRows(farm.id, batch.id)
    if (items.length > 0) downloadCsv(`commerce-${batch.batchCode}.csv`, batchToCsvRows({ ...batch, items }))
    if (batch.laborItems.length > 0) downloadCsv(`labor-${batch.batchCode}.csv`, laborToCsvRows(batch))
  }

  const harvestDates: Record<string, string> = {
    ...carcassDates,
    ...Object.fromEntries(lots.flatMap((l) => (l.harvestedOn ? [[l.id, l.harvestedOn]] : []))),
  }

  const forms: CommerceForms = { farm, locale, today, toast, busy, setBusy, keyFor, clearKey, setError, load }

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
      {tab === 'contacts' && isManager && <ReferencePriceCard farmId={farm.id} locale={locale} />}

      {tab === 'partnerships' && (
        <PartnershipTab
          farm={farm}
          locale={locale}
          isManager={isManager}
          counterparties={counterparties}
        />
      )}

      <ContactsTab
        active={tab === 'contacts' && isManager}
        forms={forms}
        counterparties={counterparties}
        contracts={contracts}
      />
      <OrdersTab
        active={tab === 'orders' && isSupervisor}
        forms={forms}
        isManager={isManager}
        counterparties={counterparties}
        contracts={contracts}
        orders={orders}
        tickets={tickets}
        lots={lots}
        harvestDates={harvestDates}
      />
      <WeighbridgeTab active={tab === 'weighbridge'} forms={forms} orders={orders} />
      <DispatchTab active={tab === 'dispatch'} forms={forms} orders={orders} tickets={tickets} />
      <InvoicesTab active={tab === 'invoices' && isManager} forms={forms} counterparties={counterparties} />
      <ExportsTab active={tab === 'exports' && isManager} forms={forms} />
    </CommerceView>
  )
}
