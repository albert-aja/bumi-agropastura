import { useState } from 'react'
import { t, type Locale } from '../../i18n'
import type { Trip } from '../../types/api'
import { Button } from '../ui'
import { farmTodayIso } from '../../lib/farmDate'

function ageMonths(birthDate: string | null, on: string | null, missing: string): string {
  if (!birthDate || !on) return missing
  const b = new Date(`${birthDate}T00:00:00Z`)
  const d = new Date(`${on}T00:00:00Z`)
  if (Number.isNaN(b.getTime()) || Number.isNaN(d.getTime())) return missing
  const months = (d.getUTCFullYear() - b.getUTCFullYear()) * 12 + (d.getUTCMonth() - b.getUTCMonth())
  return `${Math.max(0, months)}`
}

interface Props {
  trip: Trip
  farmName: string
  timeZone?: string
}

/** A4 printable animal list (Bahasa Indonesia default, independent English switch). */
export default function TripPrint({ trip, farmName, timeZone }: Props) {
  const [lang, setLang] = useState<Locale>('id')
  const isId = lang === 'id'
  const missing = t(lang, 'tripPrint.missing')
  const refDate = trip.plannedOn ?? trip.leftOn ?? farmTodayIso(timeZone)

  const printNow = () => {
    document.body.classList.add('printing-trip')
    const cleanup = () => {
      document.body.classList.remove('printing-trip')
      window.removeEventListener('afterprint', cleanup)
    }
    window.addEventListener('afterprint', cleanup)
    window.print()
  }

  return (
    <div>
      <div className="row trip-print-hide no-print" style={{ gap: 8, marginBottom: 8 }}>
        <Button onClick={() => setLang(isId ? 'en' : 'id')}>
          {t(lang, 'tripPrint.switchLang')}
        </Button>
        <Button variant="primary" onClick={printNow}>
          {t(lang, 'tripPrint.printList')}
        </Button>
      </div>
      <section className="trip-print-sheet" style={{ display: 'none', padding: 16 }}>
        <h2>{t(lang, 'tripPrint.title')} — {trip.code}</h2>
        <p><strong>{t(lang, 'tripPrint.disclaimer')}</strong></p>
        <p>
          {t(lang, 'tripPrint.originFarm')}: {farmName || missing}<br />
          {t(lang, 'tripPrint.destination')}: {trip.destName || missing} ({trip.destRegency || missing}, {trip.destProvince || missing})<br />
          {t(lang, 'tripPrint.vehicleDriver')}: {trip.vehiclePlate || missing} / {trip.driver || missing}<br />
          {t(lang, 'tripPrint.plannedLeftDate')}: {trip.plannedOn ?? trip.leftOn ?? missing}
        </p>
        <table style={{ width: '100%', borderCollapse: 'collapse' }}>
          <thead>
            <tr>
              <th style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>{t(lang, 'tripPrint.colNo')}</th>
              <th style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>{t(lang, 'tripPrint.colTag')}</th>
              <th style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>{t(lang, 'tripPrint.colSpecies')}</th>
              <th style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>{t(lang, 'tripPrint.colSex')}</th>
              <th style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>{t(lang, 'tripPrint.colAgeMonths')}</th>
              <th style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>{t(lang, 'tripPrint.colLastShots')}</th>
            </tr>
          </thead>
          <tbody>
            {trip.animals.map((a, i) => (
              <tr key={a.animalId}>
                <td style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>{i + 1}</td>
                <td style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>{a.tag}</td>
                <td style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>{a.species}</td>
                <td style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>{a.sex}</td>
                <td style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>{ageMonths(a.birthDate, refDate, missing)}</td>
                <td style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>
                  {a.lastShots.length > 0
                    ? a.lastShots.map((s) => `${s.disease} ${s.dose} (${s.givenOn})`).join(', ')
                    : missing}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
        {trip.untagged.length > 0 && (
          <p style={{ marginTop: 12 }}>
            {t(lang, 'tripPrint.untaggedHeads')}:{' '}
            {trip.untagged.map((h) => `${h.groupName}: ${h.heads}`).join(', ')}
          </p>
        )}
      </section>
    </div>
  )
}
