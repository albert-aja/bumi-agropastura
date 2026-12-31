import { useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtDate, fmtNum } from '../../lib/locale'
import { makeIdempotencyKey } from '../../lib/wizard'
import type { Contract, Counterparty, Quote } from '../../types/api'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, TableCard } from '../ui'
import { fmtMoney, msgOf } from './commerceMath'
import type { CommerceForms } from './formContext'

export function ContactsTables({
  locale,
  isManager,
  counterparties,
  contracts,
  quotes,
  onToggleCounterparty,
  onContractStatus,
  onQuoteStatus,
}: {
  locale: Locale
  isManager: boolean
  counterparties: Counterparty[]
  contracts: Contract[]
  quotes: Quote[]
  onToggleCounterparty?: (cp: Counterparty) => void
  onContractStatus?: (id: string, status: string) => void
  onQuoteStatus?: (id: string, status: string) => void
}) {
  return (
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
  )
}

/** The add forms. Stays mounted while another tab shows, so what was typed is kept. */
export default function ContactsTab({
  active,
  forms,
  counterparties,
  contracts,
}: {
  active: boolean
  forms: CommerceForms
  counterparties: Counterparty[]
  contracts: Contract[]
}) {
  const { farm, locale, today, toast, busy, setBusy, keyFor, clearKey, setError, load } = forms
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

  if (!active) return null

  return (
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
  )
}
