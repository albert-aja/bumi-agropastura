import type { Locale } from '../i18n'

export interface AlertPlaybook {
  alertCode: string
  profileCode?: string
  title: Record<Locale, string>
  steps: Record<Locale, readonly string[]>
  /** Common-mistake hint per step, matched to `steps` by index. */
  watchOut?: Record<Locale, readonly (string | null)[]>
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
    watchOut: {
      en: [null, 'A full trough can still be too hot or dirty. Touch and look.', null, null],
      id: [null, 'Bak penuh bisa saja panas atau kotor. Sentuh dan lihat airnya.', null, null],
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
    watchOut: {
      en: [null, null, 'Write down what you saw, not what you think the illness is.'],
      id: [null, null, 'Catat yang terlihat, bukan dugaan penyakitnya.'],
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
    watchOut: {
      en: ['No reading is not the same as zero rain.', null, null],
      id: ['Tidak ada data bukan berarti hujan nol.', null, null],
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
    watchOut: {
      en: ['Do not check only the edge of the plot.', null, null],
      id: ['Jangan hanya memeriksa pinggir petak.', null, null],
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
    watchOut: {
      en: ['Count opened sacks by weight, not as full sacks.', null, null],
      id: ['Timbang karung yang sudah dibuka, jangan dihitung penuh.', null, null],
    },
  },
  VET_FOLLOW_UP_DUE: {
    alertCode: 'VET_FOLLOW_UP_DUE',
    title: { en: 'Vet follow-up due', id: 'Tindak lanjut dokter hewan jatuh tempo' },
    steps: {
      en: [
        "Read the advice recorded at the last visit.",
        'Contact the veterinarian and agree on a date.',
        'Record the new visit, or mark the follow-up as done.',
      ],
      id: [
        'Baca saran yang dicatat pada kunjungan terakhir.',
        'Hubungi dokter hewan dan sepakati tanggalnya.',
        'Catat kunjungan baru, atau tandai tindak lanjut selesai.',
      ],
    },
    watchOut: {
      en: [null, null, null],
      id: [null, null, null],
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
    watchOut: {
      en: [null, 'Do not leave the vaccine box open while you check labels.', null],
      id: [null, 'Jangan biarkan kotak vaksin terbuka saat memeriksa label.', null],
    },
  },
}

/** Checklist items for a work order raised from a playbook. */
export function playbookChecklist(pb: AlertPlaybook, locale: Locale) {
  return pb.steps[locale].map((label, i) => ({
    label: label.slice(0, 200),
    required: false,
    watchOut: pb.watchOut?.[locale][i] ?? null,
  }))
}

export function getPlaybook(alertCode: string | null | undefined): AlertPlaybook | null {
  if (!alertCode) return null
  return ALERT_PLAYBOOKS[alertCode] ?? null
}
