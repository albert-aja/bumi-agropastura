import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { filterProvinces, INDONESIAN_PROVINCES, provinceName } from '../lib/provinces'
import { FarmProvinceView } from './FarmProvinceField'

describe('FarmProvinceField', () => {
  it('lists all 34 BPS provinces matching backend PIHPS/SP2KP catalog', () => {
    expect(INDONESIAN_PROVINCES).toHaveLength(34)
    expect(provinceName('12')).toBe('Sumatera Utara')
    expect(provinceName('31')).toBe('DKI Jakarta')
    expect(provinceName('92')).toBe('Papua Barat')
    expect(provinceName('99')).toBeNull()
    expect(provinceName(null)).toBeNull()
  })

  it('filters provinces by name or BPS code', () => {
    expect(filterProvinces('sumatera').map((p) => p.code)).toEqual(['13', '16', '12'])
    expect(filterProvinces('12').map((p) => p.name)).toEqual(['Sumatera Utara'])
    expect(filterProvinces('   ')).toHaveLength(34)
  })

  it('renders current province or unset fallback in EN and ID', () => {
    const enSet = renderToStaticMarkup(
      <FarmProvinceView farmId="f1" initialProvinceCode="12" locale="en" onSave={async () => {}} />,
    )
    expect(enSet).toContain('Sumatera Utara')
    expect(enSet).toContain('Save province')
    expect(enSet).toContain('Clear')

    const idUnset = renderToStaticMarkup(
      <FarmProvinceView farmId="f1" initialProvinceCode={null} locale="id" onSave={async () => {}} />,
    )
    expect(idUnset).toContain('Belum diatur (fallback nasional)')
    expect(idUnset).toContain('Simpan provinsi')
    expect(idUnset).toContain('Hapus')
  })
})
