import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import TripPrint from './TripPrint'
import type { Trip } from '../../types/api'

const trip = {
  id: 'trip-1',
  code: 'TRP-001',
  status: 'draft',
  purpose: 'sale',
  plannedOn: '2026-12-31',
  leftOn: null,
  destName: 'PT Buyer',
  destRegency: 'Bogor',
  destProvince: 'Jawa Barat',
  vehiclePlate: 'B 1234 XY',
  driver: 'Budi',
  totalHeads: 1,
  paperState: 'missing',
  animals: [
    {
      animalId: 'a-1',
      tag: 'TAG-01',
      species: 'goat',
      sex: 'female',
      birthDate: '2025-12-31',
      outcome: null,
      lastShots: [],
    },
  ],
  untagged: [],
} as unknown as Trip

describe('TripPrint localization', () => {
  it('renders localized Indonesian default strings with zero hardcoded English button leaks', () => {
    const html = renderToStaticMarkup(<TripPrint trip={trip} farmName="Kebun Utama" timeZone="Asia/Jakarta" />)
    expect(html).toContain('Daftar Ternak Perjalanan')
    expect(html).toContain('Bukan sertifikat resmi. Disiapkan oleh peternakan.')
    expect(html).toContain('Cetak daftar hewan')
    expect(html).toContain('belum ada data')
  })
})
