import type { Locale } from '../i18n'

/** The calculation engine writes its notes in English; these are the Indonesian readings of them. */
const PHRASES: Record<string, string> = {
  'no irrigation water EC': 'EC air irigasi belum ada',
  'irrigation water is too saline for this crop (LR >= 1)': 'air irigasi terlalu asin untuk tanaman ini (LR >= 1)',
  'no soil test with EC_e that is recent enough': 'belum ada uji tanah EC_e yang cukup baru',
  'a pump has no rated flow': 'ada pompa tanpa debit terpasang',
  'the supply has no limit': 'sumber daya tidak punya batas',
  'the line has no nominal pressure': 'saluran tidak punya tekanan nominal',
  'no pressure while the line ran': 'tidak ada data tekanan saat saluran bekerja',
  'no mean temp_c': 'rata-rata suhu belum ada',
  'no mean rh_pct': 'rata-rata kelembapan udara belum ada',
  'dew point undefined': 'titik embun tidak dapat dihitung',
  'no measured daily soil_moisture_mm': 'belum ada ukuran kelembapan tanah harian',
  'no reading ever received': 'belum pernah menerima pembacaan',
  'device type version has no stale_after_min': 'tipe perangkat tidak punya batas data basi',
  'battery points have no time spread': 'data baterai tidak tersebar dalam waktu',
  'no battery slope': 'laju baterai belum diketahui',
  'not discharging (slope >= 0)': 'baterai tidak sedang berkurang (laju >= 0)',
  'device type version has no battery v_min': 'tipe perangkat tidak punya tegangan minimum baterai',
  'no battery runway': 'sisa umur baterai belum diketahui',
  'temp_max_c missing': 'suhu maksimum belum ada',
  'no heat threshold in crop profile': 'profil tanaman tidak punya ambang panas',
  'no heat threshold in the crop profile': 'profil tanaman tidak punya ambang panas',
  'ET0 is Hargreaves, which is temperature-driven: heat would be counted twice': 'ET0 Hargreaves sudah berdasar suhu: panas akan terhitung dua kali',
  'no exposure index for the zone': 'zona belum punya indeks paparan',
  'single_kc: the crop has no dual-Kc parameters for this stage': 'tanaman tidak punya parameter Kc ganda untuk fase ini',
  'De_open unknown': 'deplesi permukaan awal tidak diketahui',
  'f_cover unknown for the zone': 'tutupan tajuk zona tidak diketahui',
  'no interception capacity for the crop': 'tanaman tidak punya kapasitas intersepsi',
  'single_kc: De is not tracked': 'mode Kc tunggal: De tidak dilacak',
  'TEW unknown for the soil': 'TEW tanah tidak diketahui',
  'no forecast ET0 for tomorrow': 'belum ada perkiraan ET0 besok',
  'no irrigation water EC or no crop EC_e threshold': 'EC air irigasi atau ambang EC_e tanaman belum ada',
  'no end-of-day soil moisture': 'belum ada kelembapan tanah akhir hari',
  'no end-of-day soil moisture for the previous day': 'belum ada kelembapan tanah akhir hari kemarin',
  'the two days come from different sources: an offset is not a drop': 'dua hari berasal dari sumber berbeda: selisih tetap bukan penurunan',
  'no zone meter volume': 'belum ada volume meter zona',
  'deferred to hydraulics.line, which judges the line(s) used today': 'diserahkan ke pemeriksaan saluran yang dipakai hari ini',
  'no logged irrigation minutes to compare the zone meter with': 'belum ada menit irigasi tercatat untuk dibandingkan dengan meter zona',
  'another line of the zone has a fault: how much of the metered volume it gave is unknown': 'saluran lain di zona ini bermasalah: porsinya dari volume meter tidak diketahui',
  'raised by run': 'dibuat oleh perhitungan',
  'raised by system': 'dibuat oleh sistem',
  opening_storage: 'cadangan awal',
  irrigation_actual: 'irigasi aktual',
}

const ENGLISH: Record<string, string> = { opening_storage: 'opening storage', irrigation_actual: 'actual irrigation' }

/** Notes with numbers or names in them. */
const PATTERNS: [RegExp, (m: string[]) => string][] = [
  [/^insufficient battery points: (\d+) < (\d+)$/, (m) => `data baterai kurang: ${m[1]} < ${m[2]}`],
  [/^De unknown and wetting (\S+) mm < TEW (\S+) mm$/, (m) => `De tidak diketahui dan pembasahan ${m[1]} mm < TEW ${m[2]} mm`],
  [/^incomplete inputs: (.+)$/, (m) => `masukan belum lengkap: ${m[1].split(', ').map((x) => phrase(x, 'id')).join(', ')}`],
  [/^line (\S+): none of the planned zones is linked to it, full flow assumed$/, (m) => `saluran ${m[1]}: tidak terhubung ke zona rencana, dianggap debit penuh`],
  [/^line (\S+): no pump linked$/, (m) => `saluran ${m[1]}: belum ada pompa`],
  [/^pump (\S+): no rated flow$/, (m) => `pompa ${m[1]}: debit terpasang belum diisi`],
  [/^pump (\S+): no rated power on a supply$/, (m) => `pompa ${m[1]}: daya terpasang belum diisi`],
  [/^supply (\S+): no limit$/, (m) => `sumber daya ${m[1]}: batas belum diisi`],
  [/^(.+): too many different groups of shared pumps$/, (m) => `${m[1]}: terlalu banyak kelompok pompa bersama`],
  [/^(.+?): ((?:line|pump|supply) .+)$/, (m) => `${m[1]}: ${phrase(m[2], 'id')}`],
]

export function phrase(text: string, locale: Locale): string {
  if (locale !== 'id') return ENGLISH[text] ?? text
  if (PHRASES[text]) return PHRASES[text]
  for (const [pattern, make] of PATTERNS) {
    const m = pattern.exec(text)
    if (m) return make(m)
  }
  return text
}

export function noteText(note: string, locale: Locale): string {
  if (note.startsWith('skipped: ')) return `${locale === 'id' ? 'dilewati' : 'skipped'}: ${phrase(note.slice(9), locale)}`
  if (note === 'skipped') return locale === 'id' ? 'dilewati' : note
  return phrase(note, locale)
}
