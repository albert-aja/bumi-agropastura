import { useState } from 'react'
import type { Trip } from '../../types/api'
import { Button } from '../ui'
import { farmTodayIso } from '../../lib/farmDate'

function ageMonths(birthDate: string | null, on: string | null): string {
  if (!birthDate || !on) return 'belum ada data'
  const b = new Date(`${birthDate}T00:00:00Z`)
  const d = new Date(`${on}T00:00:00Z`)
  if (Number.isNaN(b.getTime()) || Number.isNaN(d.getTime())) return 'belum ada data'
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
  const [lang, setLang] = useState<'id' | 'en'>('id')
  const isId = lang === 'id'
  const missing = 'belum ada data'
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
          {isId ? 'Switch to English' : 'Ganti ke Bahasa Indonesia'}
        </Button>
        <Button variant="primary" onClick={printNow}>
          {isId ? 'Cetak daftar hewan' : 'Print animal list'}
        </Button>
      </div>
      <section className="trip-print-sheet" style={{ display: 'none', padding: 16 }}>
        <h2>{isId ? 'Daftar Ternak Perjalanan' : 'Trip Animal List'} — {trip.code}</h2>
        <p><strong>Bukan sertifikat resmi. Disiapkan oleh peternakan.</strong></p>
        <p>
          {isId ? 'Peternakan asal' : 'Origin farm'}: {farmName || missing}<br />
          {isId ? 'Tujuan' : 'Destination'}: {trip.destName || missing} ({trip.destRegency || missing}, {trip.destProvince || missing})<br />
          {isId ? 'Kendaraan / Sopir' : 'Vehicle / Driver'}: {trip.vehiclePlate || missing} / {trip.driver || missing}<br />
          {isId ? 'Tanggal rencana / berangkat' : 'Planned / left date'}: {trip.plannedOn ?? trip.leftOn ?? missing}
        </p>
        <table style={{ width: '100%', borderCollapse: 'collapse' }}>
          <thead>
            <tr>
              <th style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>No</th>
              <th style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>Tag</th>
              <th style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>{isId ? 'Spesies' : 'Species'}</th>
              <th style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>{isId ? 'Kelamin' : 'Sex'}</th>
              <th style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>{isId ? 'Umur (bln)' : 'Age (mo)'}</th>
              <th style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>{isId ? 'Vaksin terakhir' : 'Last shots'}</th>
            </tr>
          </thead>
          <tbody>
            {trip.animals.map((a, i) => (
              <tr key={a.animalId}>
                <td style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>{i + 1}</td>
                <td style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>{a.tag}</td>
                <td style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>{a.species}</td>
                <td style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>{a.sex}</td>
                <td style={{ border: '1px solid var(--c-printInk)', padding: 6 }}>{ageMonths(a.birthDate, refDate)}</td>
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
            {isId ? 'Ekor tanpa tag' : 'Untagged heads'}:{' '}
            {trip.untagged.map((h) => `${h.groupName}: ${h.heads}`).join(', ')}
          </p>
        )}
      </section>
    </div>
  )
}
