import { renderToString } from 'react-dom/server'
import { describe, expect, it, vi } from 'vitest'
import AuditLogPanel from './AuditLogPanel'
import type { Farm } from '../types/api'

vi.mock('../api/client', () => ({
  api: {
    auditLog: vi.fn().mockResolvedValue({ items: [], total: 0, limit: 25, offset: 0 }),
  },
}))

const farm: Farm = {
  id: 'farm-1',
  organizationId: 'org-1',
  code: 'FA',
  name: 'Farm Alpha',
  timezone: 'Asia/Jakarta',
  role: 'manager',
  latitude: null,
  longitude: null,
  elevationM: null,
  utmSrid: null,
  provinceCode: null,
}

describe('AuditLogPanel', () => {
  it('renders filters and headings in English and Indonesian without raw keys', () => {
    const en = renderToString(<AuditLogPanel farm={farm} locale="en" />)
    expect(en).toContain('Audit log')
    expect(en).toContain('Record type')
    expect(en).toContain('Alert transition')
    expect(en).toContain('Reset filters')
    expect(en).toContain('Export CSV')
    expect(en).not.toContain('audit.')

    const id = renderToString(<AuditLogPanel farm={farm} locale="id" />)
    expect(id).toContain('Log audit')
    expect(id).toContain('Jenis catatan')
    expect(id).toContain('Transisi peringatan')
    expect(id).toContain('Atur ulang filter')
    expect(id).toContain('Ekspor CSV')
    expect(id).not.toContain('audit.')
  })
})
