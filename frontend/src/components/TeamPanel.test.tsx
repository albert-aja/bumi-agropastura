import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it, vi } from 'vitest'
import type { OrgTeam } from '../types/api'
import { TeamView } from './TeamPanel'

const sampleTeam: OrgTeam = {
  organizationId: 'a0000000-0000-0000-0000-000000000001',
  organizationName: 'Bumi Estate',
  farms: [{ farmId: 'c1', name: 'North Block', code: 'NB1' }],
  members: [
    {
      userId: 'u1',
      email: 'owner@example.com',
      displayName: 'Budi Owner',
      orgRole: 'owner',
      active: true,
      revokedAt: null,
      farmAssignments: [],
    },
    {
      userId: 'u2',
      email: 'sup@example.com',
      displayName: 'Siti Supervisor',
      orgRole: 'supervisor',
      active: true,
      revokedAt: null,
      farmAssignments: [
        { farmId: 'c1', farmName: 'North Block', role: 'supervisor', scopes: ['crop', 'aquaculture'], active: true },
      ],
    },
    {
      userId: 'u3',
      email: 'old@example.com',
      displayName: 'Ex Worker',
      orgRole: 'field_operator',
      active: false,
      revokedAt: '2026-12-20T00:00:00Z',
      farmAssignments: [],
    },
  ],
  pendingInvites: [
    {
      id: 'inv1',
      email: 'pending@example.com',
      orgRole: 'field_operator',
      farmId: 'c1',
      farmName: 'North Block',
      farmRole: 'field_operator',
      scopes: ['water'],
      invitedBy: 'u1',
      createdAt: '2026-12-27T00:00:00Z',
    },
  ],
}

const noop = () => ({
  onInvite: vi.fn(),
  onRevokeInvite: vi.fn(),
  onChangeRole: vi.fn(),
  onRequestDeactivate: vi.fn(),
  onConfirmDeactivate: vi.fn(),
  onCancelDeactivate: vi.fn(),
  onReactivate: vi.fn(),
  onSaveFarmAssignment: vi.fn(),
})

describe('TeamView', () => {
  it('renders members, farm assignments, deactivated status, and pending invites in EN and ID', () => {
    const enHtml = renderToStaticMarkup(<TeamView team={sampleTeam} locale="en" {...noop()} />)
    expect(enHtml).toContain('Bumi Estate')
    expect(enHtml).toContain('Budi Owner')
    expect(enHtml).toContain('Siti Supervisor')
    expect(enHtml).toContain('North Block')
    expect(enHtml).toContain('Deactivated')
    expect(enHtml).toContain('pending@example.com')
    expect(enHtml).toContain('Revoke')
    expect(enHtml).not.toContain('teamMgmt.')

    const idHtml = renderToStaticMarkup(<TeamView team={sampleTeam} locale="id" {...noop()} />)
    expect(idHtml).toContain('Tim &amp; keanggotaan')
    expect(idHtml).toContain('Undangan tertunda')
    expect(idHtml).toContain('Cabut')
    expect(idHtml).not.toContain('teamMgmt.')
  })

  it('shows deactivation confirmation prompt when confirmingDeactivateId is set', () => {
    const html = renderToStaticMarkup(
      <TeamView team={sampleTeam} locale="en" confirmingDeactivateId="u2" {...noop()} />,
    )
    expect(html).toContain('Siti Supervisor')
    expect(html).toContain('immediately lose access')
    expect(html).toContain('Deactivate member')
  })

  it('renders specialist role labels and expiry / expired badges', () => {
    const futureIso = new Date(Date.now() + 7 * 86400_000).toISOString()
    const pastIso = new Date(Date.now() - 86400_000).toISOString()
    const specialistTeam: OrgTeam = {
      ...sampleTeam,
      members: [
        {
          userId: 'u-vet',
          email: 'vet@example.com',
          displayName: 'Dr. Rina',
          orgRole: 'field_operator',
          active: true,
          revokedAt: null,
          farmAssignments: [
            { farmId: 'c1', farmName: 'North Block', role: 'vet', scopes: ['livestock'], active: true, expiresAt: futureIso },
          ],
        },
        {
          userId: 'u-agro',
          email: 'agro@example.com',
          displayName: 'Pak Andi',
          orgRole: 'field_operator',
          active: true,
          revokedAt: null,
          farmAssignments: [
            { farmId: 'c1', farmName: 'North Block', role: 'agronomist', scopes: ['crop'], active: false, expiresAt: pastIso },
          ],
        },
      ],
    }

    const html = renderToStaticMarkup(<TeamView team={specialistTeam} locale="en" {...noop()} />)
    expect(html).toContain('Dr. Rina')
    expect(html).toContain('Veterinarian')
    expect(html).toContain('Agronomist')
    expect(html).toContain('Expires ')
    expect(html).toContain('Expired')
    expect(html).not.toContain('teamMgmt.')
  })
})
