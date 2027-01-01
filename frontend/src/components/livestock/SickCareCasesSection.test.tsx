import { describe, expect, it } from 'vitest'
import { renderToStaticMarkup } from 'react-dom/server'
import SickCareCasesSection from './SickCareCasesSection'
import type { CareCase, Farm } from '../../types/api'

const farm: Farm = {
  id: '00000000-0000-0000-0000-000000000001',
  organizationId: '00000000-0000-0000-0000-000000000002',
  code: 'F1',
  name: 'Estate Alpha',
  timezone: 'Asia/Jakarta',
  latitude: -6.2,
  longitude: 106.8,
  elevationM: 50,
  utmSrid: 32748,
  provinceCode: null,
  role: 'supervisor',
}

const sampleCase: CareCase = {
  id: '00000000-0000-0000-0000-000000000010',
  farmId: farm.id,
  animalId: '00000000-0000-0000-0000-000000000020',
  animalTag: 'TAG-CARE-01',
  groupId: '00000000-0000-0000-0000-000000000030',
  groupCode: 'H-01',
  groupName: 'Dairy Herd',
  penName: 'Pen A',
  conditionName: 'Mastitis',
  severity: 'critical',
  status: 'active',
  careInstructions: 'Apply vet ointment twice daily.',
  isolationRequired: true,
  quarantineActive: false,
  withdrawalUntilDate: '2027-01-05',
  vetVisitId: null,
  quarantineHoldId: null,
  workOrderId: null,
  workOrderStatus: null,
  openedOn: '2026-12-29',
  openedBy: '00000000-0000-0000-0000-000000000099',
  latestNote: null,
  lastRecordedAt: '2026-12-29T10:00:00Z',
  createdAt: '2026-12-29T10:00:00Z',
}

describe('SickCareCasesSection', () => {
  it('renders care case row with safety badges and supervisor controls', () => {
    const html = renderToStaticMarkup(
      <SickCareCasesSection
        farm={farm}
        locale="en"
        groups={[]}
        animals={[]}
        canManage={true}
        canCreateWorkOrder={true}
        initialCases={[sampleCase]}
      />,
    )
    expect(html).toContain('Sick Animals &amp; Care Plans')
    expect(html).toContain('TAG-CARE-01')
    expect(html).toContain('Pen A')
    expect(html).toContain('Mastitis')
    expect(html).toContain('Critical')
    expect(html).toContain('Isolation required')
    expect(html).toContain('New care case')
    expect(html).toContain('Update status')
    expect(html).toContain('Create care work order')
  })

  it('hides supervisor mutation buttons when canManage is false', () => {
    const html = renderToStaticMarkup(
      <SickCareCasesSection
        farm={farm}
        locale="id"
        groups={[]}
        animals={[]}
        canManage={false}
        canCreateWorkOrder={false}
        initialCases={[sampleCase]}
      />,
    )
    expect(html).toContain('Hewan Sakit &amp; Rencana Perawatan')
    expect(html).not.toContain('Kasus perawatan baru')
    expect(html).not.toContain('Perbarui status')
    expect(html).not.toContain('Buat perintah kerja')
  })

  it('lets a vet manage cases without offering a work order', () => {
    const html = renderToStaticMarkup(
      <SickCareCasesSection
        farm={{ ...farm, role: 'vet' }}
        locale="en"
        groups={[]}
        animals={[]}
        canManage={true}
        canCreateWorkOrder={false}
        initialCases={[sampleCase]}
      />,
    )
    expect(html).toContain('New care case')
    expect(html).toContain('Update status')
    expect(html).not.toContain('Create care work order')
  })
})
