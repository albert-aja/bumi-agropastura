import type { Locale } from '../i18n'

export interface AlertPlaybook {
  alertCode: string
  profileCode?: string
  title: Record<Locale, string>
  steps: Record<Locale, readonly string[]>
}

/**
 * Advisory-only alert response checklists linked to the Care Encyclopedia.
 * Never diagnoses disease and never controls pumps, valves, or actuators.
 */
export const ALERT_PLAYBOOKS: Readonly<Record<string, AlertPlaybook>> = {
  FAUNA_HEAT_CRITICAL: {
    alertCode: 'FAUNA_HEAT_CRITICAL',
    profileCode: 'CATTLE_DAIRY',
    title: { en: 'Heat stress response (critical)', id: 'Respons stres panas (kritis)' },
    steps: {
      en: [
        'Inspect affected pens immediately for rapid breathing or crowding.',
        'Verify clean drinking water troughs are full and accessible.',
        'Check shade structures and natural airflow are unobstructed.',
        'Alert the supervisor and escalate to a qualified veterinarian if severe.',
      ],
      id: [
        'Periksa kandang terdampak segera untuk napas cepat atau kepadatan.',
        'Pastikan bak air minum bersih terisi penuh dan mudah dijangkau.',
        'Periksa naungan dan sirkulasi udara tidak terhalang.',
        'Laporkan ke supervisor dan hubungi dokter hewan bila kondisi berat.',
      ],
    },
  },
  FAUNA_HEAT_WARNING: {
    alertCode: 'FAUNA_HEAT_WARNING',
    profileCode: 'CATTLE_BEEF',
    title: { en: 'Heat stress watch', id: 'Waspada stres panas' },
    steps: {
      en: [
        'Confirm drinking water flow and temperature in shaded troughs.',
        'Avoid unnecessary herd movement during midday peak heat.',
        'Log visual observations during the afternoon round.',
      ],
      id: [
        'Pastikan aliran dan kesejukan air minum di area teduh.',
        'Hindari pemindahan ternak yang tidak perlu saat siang terik.',
        'Catat pengamatan visual saat patroli sore.',
      ],
    },
  },
  CRITICAL_DEFICIT: {
    alertCode: 'CRITICAL_DEFICIT',
    profileCode: 'OIL_PALM',
    title: { en: 'Critical soil water deficit', id: 'Defisit air tanah kritis' },
    steps: {
      en: [
        'Verify latest rainfall and sensor readings on the affected zone.',
        'Walk the block to inspect wilting signs and open soil cracks.',
        'Review proposed irrigation plans with the manager before acting.',
      ],
      id: [
        'Verifikasi data curah hujan dan pembacaan sensor terbaru di zona terkait.',
        'Cek lapangan untuk melihat gejala layu dan retakan tanah.',
        'Tinjau rencana irigasi yang diusulkan bersama manajer.',
      ],
    },
  },
  LOW_MOISTURE_WARN: {
    alertCode: 'LOW_MOISTURE_WARN',
    profileCode: 'PADI',
    title: { en: 'Low soil moisture warning', id: 'Peringatan kelembapan tanah rendah' },
    steps: {
      en: [
        'Check manual moisture observation against telemetry.',
        'Inspect bunds/lines for leaks or blocked inlets.',
        'Log observation in Daily input for next run.',
      ],
      id: [
        'Bandingkan pengamatan kelembapan manual dengan telemetri.',
        'Periksa pematang atau saluran dari kebocoran/sumbatan.',
        'Catat pengamatan di Input harian untuk perhitungan berikutnya.',
      ],
    },
  },
  FEED_RUNWAY_LOW: {
    alertCode: 'FEED_RUNWAY_LOW',
    title: { en: 'Low feed runway', id: 'Stok pakan menipis' },
    steps: {
      en: [
        'Count physical feed stock in warehouse bins against system balances.',
        'Review daily feeding totals for upcoming 14 days.',
        'Notify manager to arrange replenishment before stockout.',
      ],
      id: [
        'Hitung fisik stok pakan di gudang dan cocokkan dengan sistem.',
        'Tinjau kebutuhan pakan harian untuk 14 hari ke depan.',
        'Beritahu manajer untuk pemesanan ulang sebelum habis.',
      ],
    },
  },
  VACCINATION_DUE: {
    alertCode: 'VACCINATION_DUE',
    title: { en: 'Vaccination due soon', id: 'Jadwal vaksinasi segera tiba' },
    steps: {
      en: [
        'Confirm which herd tags or untagged groups are due.',
        'Verify vaccine cold-chain storage and lot expiry dates.',
        'Coordinate with the licensed veterinarian before scheduling.',
      ],
      id: [
        'Pastikan eartag atau kelompok ternak yang jatuh tempo.',
        'Periksa penyimpanan rantai dingin dan tanggal kedaluwarsa vaksin.',
        'Koordinasikan dengan dokter hewan berwenang sebelum penjadwalan.',
      ],
    },
  },
}

export function getPlaybook(alertCode: string | null | undefined): AlertPlaybook | null {
  if (!alertCode) return null
  return ALERT_PLAYBOOKS[alertCode] ?? null
}
