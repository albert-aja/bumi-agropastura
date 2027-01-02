import { useState } from 'react'
import { t, type Locale } from '../../i18n'
import { farmTodayIso } from '../../lib/farmDate'
import { fmtDate, fmtNum } from '../../lib/locale'
import type { DeliveryNote } from '../../types/api'
import { Button } from '../ui'

/** A4 delivery note, Bahasa Indonesia first with its own language switch. Carries no prices. */
export default function DeliveryNotePrint({
  note, farmName, timeZone, initialLang = 'id',
}: {
  note: DeliveryNote
  farmName: string
  timeZone: string
  initialLang?: Locale
}) {
  const [lang, setLang] = useState<Locale>(initialLang)
  const weight = (v: number | null) => (v === null ? '—' : `${fmtNum(v, lang, 1)} kg`)

  const printNow = () => {
    document.body.classList.add('printing-delivery-note')
    const cleanup = () => {
      document.body.classList.remove('printing-delivery-note')
      window.removeEventListener('afterprint', cleanup)
    }
    window.addEventListener('afterprint', cleanup)
    window.print()
  }

  return (
    <div className="mb-4">
      <div className="row no-print" style={{ gap: 8, marginBottom: 8 }}>
        <Button variant="secondary" onClick={() => setLang(lang === 'id' ? 'en' : 'id')}>{t(lang, 'tripPrint.switchLang')}</Button>
        <Button onClick={printNow}>{t(lang, 'dsp.print')}</Button>
      </div>
      <section className="dn-print-sheet">
        <h2>{t(lang, 'dsp.noteTitle')} — {note.noteNo}</h2>
        <p>
          {farmName}<br />
          {t(lang, 'dsp.buyer')}: {note.buyerName}{note.buyerAddress ? `, ${note.buyerAddress}` : ''}<br />
          {t(lang, 'dsp.order')}: {note.orderCode} · {fmtDate(farmTodayIso(timeZone, new Date(note.dispatchedAt)), lang)}<br />
          {t(lang, 'dsp.plate')}: {note.vehiclePlate} · {t(lang, 'dsp.driver')}: {note.driverName}<br />
          {t(lang, 'dsp.seal')}: {note.sealNumber ?? '—'} · {t(lang, 'com.ticket')}: {note.ticketNo ?? '—'}
        </p>
        <table>
          <thead>
            <tr>
              <th>{t(lang, 'com.lot')}</th>
              <th>{t(lang, 'dsp.origin')}</th>
              <th>{t(lang, 'com.qty')}</th>
              <th>{t(lang, 'dsp.packages')}</th>
              <th>{t(lang, 'com.weightKg')}</th>
            </tr>
          </thead>
          <tbody>
            {note.lines.map((l) => (
              <tr key={l.id}>
                <td>{l.lotCode ?? l.groupCode}{l.grade ? ` (${l.grade})` : ''}</td>
                <td>{l.originLabel ?? '—'}</td>
                <td>{fmtNum(l.quantity, lang, 2)} {l.uomCode}</td>
                <td>{l.packageCount ?? '—'}</td>
                <td>{l.weightKg === null ? '—' : fmtNum(l.weightKg, lang, 1)}</td>
              </tr>
            ))}
          </tbody>
        </table>
        <table>
          <tbody>
            <tr><th>{t(lang, 'dsp.gross')}</th><td data-weight="gross">{weight(note.grossKg)}</td></tr>
            <tr><th>{t(lang, 'dsp.tare')}</th><td data-weight="tare">{weight(note.tareKg)}</td></tr>
            <tr><th>{t(lang, 'dsp.net')}</th><td data-weight="net">{weight(note.netKg)}</td></tr>
          </tbody>
        </table>
        <div className="dn-signatures">
          <span>{t(lang, 'dsp.signSender')}</span><span>{t(lang, 'dsp.signDriver')}</span><span>{t(lang, 'dsp.signReceiver')}</span>
        </div>
      </section>
    </div>
  )
}
