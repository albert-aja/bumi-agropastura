/** BPS 2-digit Indonesian provinces matching backend `marketprice.Provinces` (PIHPS / SP2KP). */
export interface ProvinceOption {
  code: string
  name: string
}

export const INDONESIAN_PROVINCES: readonly ProvinceOption[] = [
  { code: '11', name: 'Aceh' },
  { code: '51', name: 'Bali' },
  { code: '36', name: 'Banten' },
  { code: '17', name: 'Bengkulu' },
  { code: '34', name: 'DI Yogyakarta' },
  { code: '31', name: 'DKI Jakarta' },
  { code: '75', name: 'Gorontalo' },
  { code: '15', name: 'Jambi' },
  { code: '32', name: 'Jawa Barat' },
  { code: '33', name: 'Jawa Tengah' },
  { code: '35', name: 'Jawa Timur' },
  { code: '61', name: 'Kalimantan Barat' },
  { code: '63', name: 'Kalimantan Selatan' },
  { code: '62', name: 'Kalimantan Tengah' },
  { code: '64', name: 'Kalimantan Timur' },
  { code: '65', name: 'Kalimantan Utara' },
  { code: '19', name: 'Kepulauan Bangka Belitung' },
  { code: '21', name: 'Kepulauan Riau' },
  { code: '18', name: 'Lampung' },
  { code: '81', name: 'Maluku' },
  { code: '82', name: 'Maluku Utara' },
  { code: '52', name: 'Nusa Tenggara Barat' },
  { code: '53', name: 'Nusa Tenggara Timur' },
  { code: '91', name: 'Papua' },
  { code: '92', name: 'Papua Barat' },
  { code: '14', name: 'Riau' },
  { code: '76', name: 'Sulawesi Barat' },
  { code: '73', name: 'Sulawesi Selatan' },
  { code: '72', name: 'Sulawesi Tengah' },
  { code: '74', name: 'Sulawesi Tenggara' },
  { code: '71', name: 'Sulawesi Utara' },
  { code: '13', name: 'Sumatera Barat' },
  { code: '16', name: 'Sumatera Selatan' },
  { code: '12', name: 'Sumatera Utara' },
]

export function provinceName(code: string | null | undefined): string | null {
  if (!code) return null
  return INDONESIAN_PROVINCES.find((p) => p.code === code)?.name ?? null
}

export function filterProvinces(query: string): readonly ProvinceOption[] {
  const q = query.trim().toLowerCase()
  if (!q) return INDONESIAN_PROVINCES
  return INDONESIAN_PROVINCES.filter(
    (p) => p.name.toLowerCase().includes(q) || p.code.includes(q),
  )
}
