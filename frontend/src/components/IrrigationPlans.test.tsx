import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { en } from '../i18n/en'
import { id } from '../i18n/id'
import IrrigationPlans from './IrrigationPlans'

describe('IrrigationPlans', () => {
  it('renders tabs and heading in English and Indonesian', () => {
    const enHtml = renderToStaticMarkup(
      <IrrigationPlans
        farmId="farm-1"
        locale="en"
        revision={0}
        zoneId=""
        zones={[['zone-1', 'Z1 · Corn']]}
        lines={[{ id: 'zl-1', zoneId: 'zone-1', lineId: 'line-1', code: 'L-A', name: 'Main drip' }]}
        onCancelled={() => {}}
      />,
    )
    expect(enHtml).toContain('Irrigation plans')
    expect(enHtml).toContain('Suggested (0)')
    expect(enHtml).toContain('Pending approval (0)')
    expect(enHtml).toContain('Planned (0)')
    expect(enHtml).toContain('History (0)')

    const idHtml = renderToStaticMarkup(
      <IrrigationPlans
        farmId="farm-1"
        locale="id"
        revision={0}
        zoneId=""
        zones={[['zone-1', 'Z1 · Jagung']]}
        lines={[{ id: 'zl-1', zoneId: 'zone-1', lineId: 'line-1', code: 'L-A', name: 'Tetes utama' }]}
        onCancelled={() => {}}
      />,
    )
    expect(idHtml).toContain('Rencana irigasi')
    expect(idHtml).toContain('Disarankan (0)')
    expect(idHtml).toContain('Riwayat (0)')
  })

  it('has 100% EN/ID key parity for setup.plans.* keys', () => {
    const enKeys = Object.keys(en).filter((k) => k.startsWith('setup.plans.')).sort()
    const idKeys = Object.keys(id).filter((k) => k.startsWith('setup.plans.')).sort()
    expect(idKeys).toEqual(enKeys)
    expect(enKeys.length).toBeGreaterThanOrEqual(20)
  })
})
