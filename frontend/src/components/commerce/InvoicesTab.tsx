import { useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtDate } from '../../lib/locale'
import type { Counterparty, Invoice } from '../../types/api'
import { Badge, Button, Card, EmptyState, SectionHeader, TableCard } from '../ui'
import { fmtMoney, msgOf } from './commerceMath'
import type { CommerceForms } from './formContext'

export function InvoicesTables({
  locale,
  invoices,
  onInvoiceStatus,
}: {
  locale: Locale
  invoices: Invoice[]
  onInvoiceStatus?: (id: string, status: string) => void
}) {
  return (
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
  )
}

/** The invoice form. Stays mounted while another tab shows, so what was typed is kept. */
export default function InvoicesTab({
  active,
  forms,
  counterparties,
}: {
  active: boolean
  forms: CommerceForms
  counterparties: Counterparty[]
}) {
  const { farm, locale, today, toast, busy, setBusy, keyFor, clearKey, setError, load } = forms

  const [invNo, setInvNo] = useState('')
  const [invCpId, setInvCpId] = useState('')
  const [invSub, setInvSub] = useState('')
  const [invTax, setInvTax] = useState('0')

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

  if (!active) return null

  return (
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
  )
}
