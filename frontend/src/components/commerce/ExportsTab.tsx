import { useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { downloadCsv } from '../../lib/csv'
import { fmtDate } from '../../lib/locale'
import { makeIdempotencyKey } from '../../lib/wizard'
import type { ExportBatch } from '../../types/api'
import { Button, Card, EmptyState, SectionHeader, TableCard } from '../ui'
import { batchToCsvRows, fmtMoney, msgOf } from './commerceMath'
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
  )
}

/** The export batch form. Stays mounted while another tab shows, so what was typed is kept. */
export default function ExportsTab({ active, forms }: { active: boolean; forms: CommerceForms }) {
  const { farm, locale, setError, load } = forms

  const [batchCode, setBatchCode] = useState('')
  const [batchFrom, setBatchFrom] = useState('')
  const [batchTo, setBatchTo] = useState('')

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

  if (!active) return null

  return (
    <Card className="mb-4">
      <form className="form-row" onSubmit={(e) => void submitBatch(e)}>
        <input placeholder={t(locale, 'com.batchCode')} value={batchCode} onChange={(e) => setBatchCode(e.target.value)} required />
        <input type="date" aria-label={t(locale, 'com.fromDate')} value={batchFrom} onChange={(e) => setBatchFrom(e.target.value)} />
        <input type="date" aria-label={t(locale, 'com.toDate')} value={batchTo} onChange={(e) => setBatchTo(e.target.value)} />
        <Button type="submit">{t(locale, 'com.createBatch')}</Button>
      </form>
    </Card>
  )
}
