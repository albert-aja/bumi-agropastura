import { renderToString } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { Farm, SetupProgress } from '../types/api'
import { ChecklistCard } from './GettingStarted'

const makeFarm = (role: Farm['role']): Farm => ({
  id: 'f1',
  organizationId: 'o1',
  code: 'F-1',
  name: 'Alpha',
  timezone: 'Asia/Jakarta',
  role,
  latitude: null,
  longitude: null,
  elevationM: null,
  utmSrid: null,
  provinceCode: null,
})

const none: SetupProgress = {
  location: false,
  blocks: 0,
  zones: 0,
  crops: 0,
  waterLines: 0,
  baseline: false,
  device: false,
  reading: false,
}

describe('ChecklistCard', () => {
  it('renders nothing when all four checklist items are done', () => {
    const html = renderToString(
      <ChecklistCard
        farm={makeFarm('owner')}
        progress={{ ...none, location: true, baseline: true, device: true, reading: true }}
        locale="en"
        onGo={() => {}}
      />,
    )
    expect(html).toBe('')
  })

  it('shows three open items and one ticked item when only location is done', () => {
    const html = renderToString(
      <ChecklistCard
        farm={makeFarm('manager')}
        progress={{ ...none, location: true }}
        locale="en"
        onGo={() => {}}
      />,
    )
    expect(html).not.toContain('checklist.')
    expect(html).toContain('✓ ')
    expect(html.match(/○ /g)?.length).toBe(3)
    expect(html).toContain('Continue setup')
  })

  it('hides Continue setup and manager-only buttons for supervisors', () => {
    const html = renderToString(
      <ChecklistCard
        farm={makeFarm('supervisor')}
        progress={none}
        locale="id"
        onGo={() => {}}
      />,
    )
    expect(html).not.toContain('checklist.')
    expect(html).not.toContain('Lanjutkan penyiapan')
    expect(html).toContain('Atur lokasi kebun')
    expect(html).not.toContain('>Atur lokasi</button>')
    expect(html).not.toContain('>Buka perangkat</button>')
    expect(html).toContain('>Tambah nilai awal</button>')
    expect(html).toContain('>Tambah bacaan</button>')
  })
})
