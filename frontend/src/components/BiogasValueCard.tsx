import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { fmtDate, fmtNum } from '../lib/locale'
import { rateFields } from '../lib/manure'
import { atLeast } from '../lib/roles'
import type { BiogasRate, BiogasValuation, Farm } from '../types/api'
import ApiForm from './ApiForm'
import { Badge, Button, EmptyState, KpiCard, Modal, Notice, SectionHeader, TableCard } from './ui'

const message = (e: unknown) => (e instanceof Error ? e.message : String(e))

/** Estate-wide worth of the gas and electricity in the period, at the rate of each day. Supervisors and above. */
export default function BiogasValueCard({ farm, from, to, today, revision, locale }: {
  farm: Farm
  from: string
  to: string
  today: string
  revision: number
  locale: Locale
}) {
  const [data, setData] = useState<{ value: BiogasValuation; rates: BiogasRate[] } | null>(null)
  const [error, setError] = useState('')
  const [adding, setAdding] = useState(false)
  const [saved, setSaved] = useState(0)

  useEffect(() => {
    let current = true
    setError('')
    Promise.all([api.biogasValuation(farm.id, from, to), api.biogasRates(farm.id)])
      .then(([value, rates]) => { if (current) setData({ value, rates }) })
      .catch((e: unknown) => { if (current) { setData(null); setError(message(e)) } })
    return () => { current = false }
  }, [farm.id, from, to, revision, saved])

  const value = data?.value
  const num = (n: number | null | undefined, digits = 3) => fmtNum(n, locale, digits)

  return (
    <>
      <SectionHeader title={t(locale, 'biogas.value.title')} actions={
        atLeast(farm.role, 'manager') && <Button onClick={() => setAdding(true)}>{t(locale, 'biogas.rate.new')}</Button>
      } />
      <p className="muted">{t(locale, 'biogas.value.help')}</p>
      {error && <Notice tone="error">{error}</Notice>}
      {value && <>
        {value.placeholder && <p><Badge tone="WARNING">{t(locale, 'biogas.value.placeholder')}</Badge></p>}
        {value.unpricedDays > 0 && (
          <Notice tone="warn">{t(locale, 'biogas.value.unpriced', { days: value.unpricedDays })}</Notice>
        )}
        <div className="kpi-grid">
          <KpiCard label={t(locale, 'biogas.value.idr')} value={num(value.totalValueIdr, 0)} />
          <KpiCard label={t(locale, 'biogas.value.kwh')} value={num(value.energyKwh)} />
          <KpiCard label={t(locale, 'biogas.value.gas')} value={num(value.gasM3)} />
          {value.unpricedDays > 0 && (
            <KpiCard label={t(locale, 'biogas.value.known')} value={num(value.knownValueIdr, 0)} />
          )}
        </div>
      </>}
      {data && (data.rates.length === 0 ? <EmptyState>{t(locale, 'biogas.rate.none')}</EmptyState> : (
        <TableCard>
          <thead><tr>
            {['from', 'scope', 'idrPerM3', 'kwhPerM3', 'idrPerKwh'].map((k) => <th key={k}>{t(locale, `biogas.rate.col.${k}`)}</th>)}
          </tr></thead>
          <tbody>
            {data.rates.map((r) => (
              <tr key={r.id}>
                <td>{fmtDate(r.effectiveFrom, locale)}{r.notes && <><br /><span className="muted">{r.notes}</span></>}</td>
                <td>{t(locale, r.organizationWide ? 'biogas.rate.org' : 'biogas.rate.farm')}</td>
                <td>{num(r.idrPerM3, 2)}</td>
                <td>{num(r.kwhPerM3, 2)}</td>
                <td>{num(r.idrPerKwh, 2)}</td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      ))}
      {adding && (
        <Modal title={t(locale, 'biogas.rate.new')} closeLabel={t(locale, 'manure.close')} onClose={() => setAdding(false)}>
          <p className="muted">{t(locale, 'biogas.rate.help')}</p>
          <ApiForm prefix="biogas.rate.field" fields={rateFields(farm.role)} initial={{ effectiveFrom: today }} locale={locale}
            onSubmit={async (body) => {
              await api.addBiogasRate(farm.id, body)
              setAdding(false)
              setSaved((n) => n + 1)
            }} />
        </Modal>
      )}
    </>
  )
}
