import { useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { downloadCsv } from '../../lib/csv'
import { fmtDate } from '../../lib/locale'
import { makeIdempotencyKey } from '../../lib/wizard'
import type { ExportBatch } from '../../types/api'
import { Button, Card, EmptyState, SectionHeader, TableCard } from '../ui'
import { batchToCsvRows, fmtMoney, laborReason, laborToCsvRows, msgOf } from './commerceMath'
import type { CommerceForms } from './formContext'

export function ExportsTables({
  locale,
  exportBatches,
  onDownloadBatch,
}: {
  locale: Locale
  exportBatches: ExportBatch[]
  onDownloadBatch?: (batch: ExportBatch) => void
}) {
  return (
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
              <th>{t(locale, 'dsp.laborTotal')}</th>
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
                <td>{b.totalAmountIdr === null ? '—' : fmtMoney(b.totalAmountIdr, locale)}</td>
                <td>
                  {b.laborWorkerCount === 0 ? '—' : b.laborTotalIdr !== null ? fmtMoney(b.laborTotalIdr, locale)
                    : b.laborPricedIdr === null ? '—'
                      : `— (${t(locale, 'dsp.pricedPart')}: ${fmtMoney(b.laborPricedIdr, locale)})`}
                </td>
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
      {exportBatches.filter((b) => b.laborItems.length > 0).map((b) => (
        <details key={b.id} open={b.laborUnpricedCount > 0}>
          <summary>{t(locale, 'dsp.laborLines')} — {b.batchCode}</summary>
          <TableCard>
            <thead>
              <tr>
                <th>{t(locale, 'dsp.worker')}</th>
                <th>{t(locale, 'dsp.source')}</th>
                <th>{t(locale, 'dsp.entries')}</th>
                <th>{t(locale, 'dsp.grossPay')}</th>
                <th>{t(locale, 'dsp.missing')}</th>
              </tr>
            </thead>
            <tbody>
              {b.laborItems.map((i) => (
                <tr key={i.id}>
                  <td>{i.workerCode} · {i.workerName}</td>
                  <td>{t(locale, `dsp.source.${i.sourceType}`)}</td>
                  <td>{i.entryCount}</td>
                  <td>{i.amountIdr === null ? '—' : fmtMoney(i.amountIdr, locale)}</td>
                  <td>{i.missingReasons.map((r) => laborReason(r, locale)).join(', ')}</td>
                </tr>
              ))}
            </tbody>
          </TableCard>
        </details>
      ))}
    </div>
  )
}

/** The export batch form. Stays mounted while another tab shows, so what was typed is kept. */
export default function ExportsTab({ active, forms }: { active: boolean; forms: CommerceForms }) {
  const { farm, locale, setError, load } = forms

  const [batchCode, setBatchCode] = useState('')
  const [batchFrom, setBatchFrom] = useState('')
  const [batchTo, setBatchTo] = useState('')
  const [withInvoices, setWithInvoices] = useState(true)
  const [laborFrom, setLaborFrom] = useState('')
  const [laborTo, setLaborTo] = useState('')
  const [approved, setApproved] = useState(false)
  const wantsLabor = laborFrom !== '' || laborTo !== ''
  const ready = wantsLabor ? laborFrom !== '' && laborTo !== '' && approved : withInvoices

  const submitBatch = async (e: FormEvent) => {
    e.preventDefault()
    try {
      const batch = await api.createCommerceExportBatch(farm.id, {
        batchCode,
        fromDate: batchFrom || null,
        toDate: batchTo || null,
        includeInvoices: withInvoices,
        ...(wantsLabor ? { laborFrom, laborTo, laborApproved: approved } : {}),
      }, makeIdempotencyKey())
      setBatchCode('')
      setApproved(false)
      if (batch.items.length > 0) {
        downloadCsv(`commerce-${batch.batchCode}.csv`, batchToCsvRows(batch))
      }
      if (batch.laborItems.length > 0) {
        downloadCsv(`labor-${batch.batchCode}.csv`, laborToCsvRows(batch))
      }
      await load()
    } catch (err) { setError(msgOf(err)) }
  }

  if (!active) return null

  return (
    <Card className="mb-4">
      <form className="form-row" onSubmit={(e) => void submitBatch(e)}>
        <input placeholder={t(locale, 'com.batchCode')} value={batchCode} onChange={(e) => setBatchCode(e.target.value)} required />
        <input type="date" aria-label={t(locale, 'com.fromDate')} value={batchFrom} onChange={(e) => setBatchFrom(e.target.value)} />
        <input type="date" aria-label={t(locale, 'com.toDate')} value={batchTo} onChange={(e) => setBatchTo(e.target.value)} />
        <label><input type="checkbox" checked={withInvoices} onChange={(e) => setWithInvoices(e.target.checked)} /> {t(locale, 'dsp.includeInvoices')}</label>
        <label>{t(locale, 'dsp.laborFrom')} <input type="date" value={laborFrom} max={forms.today} onChange={(e) => setLaborFrom(e.target.value)} /></label>
        <label>{t(locale, 'dsp.laborTo')} <input type="date" value={laborTo} max={forms.today} onChange={(e) => setLaborTo(e.target.value)} /></label>
        {wantsLabor && (
          <label><input type="checkbox" checked={approved} onChange={(e) => setApproved(e.target.checked)} /> {t(locale, 'dsp.approveLabor')}</label>
        )}
        <Button type="submit" disabled={!ready}>{t(locale, 'com.createBatch')}</Button>
      </form>
    </Card>
  )
}
