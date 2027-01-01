import { renderToString } from 'react-dom/server'
import { describe, expect, it, vi } from 'vitest'
import { en } from '../i18n/en'
import { id } from '../i18n/id'
import type { Farm, OutboxEvent } from '../types/api'
import OutboxAdminPanel, { OutboxAdminView } from './OutboxAdminPanel'

vi.mock('../api/client', () => ({
  api: {
    outboxEvents: vi.fn().mockResolvedValue({ items: [], total: 0, limit: 25, offset: 0 }),
    retryOutboxEvent: vi.fn().mockResolvedValue({}),
  },
}))

const farm: Farm = {
  id: 'farm-1',
  organizationId: 'org-1',
  code: 'F1',
  name: 'Merapi Demo Farm',
  timezone: 'Asia/Jakarta',
  role: 'manager',
  latitude: null,
  longitude: null,
  elevationM: null,
  utmSrid: null,
  provinceCode: null,
}

const failedEvent: OutboxEvent = {
  id: 'evt-1',
  eventType: 'alert.created',
  aggregateType: 'alert',
  aggregateId: 'agg-1',
  status: 'failed',
  attemptCount: 5,
  lastError: 'upstream timeout',
  nextAttemptAt: '2026-12-29T10:00:00Z',
  createdAt: '2026-12-29T09:00:00Z',
  publishedAt: null,
}

const noop = () => {}

describe('OutboxAdminPanel', () => {
  it('renders failed row with status badge, error text, and Retry button', () => {
    const html = renderToString(
      <OutboxAdminView
        farm={farm}
        locale="en"
        items={[failedEvent]}
        total={1}
        page={1}
        status="failed"
        eventType=""
        onStatusChange={noop}
        onEventTypeChange={noop}
        onPageChange={noop}
        onRefresh={noop}
        onRetry={noop}
      />,
    )
    expect(html).toContain('alert.created')
    expect(html).toContain('upstream timeout')
    expect(html).toContain('Failed')
    expect(html).toContain('Retry')
    expect(html).not.toContain('outbox.')
  })

  it('does not render Retry button on published rows and renders status notice', () => {
    const html = renderToString(
      <OutboxAdminView
        farm={farm}
        locale="id"
        items={[{ ...failedEvent, status: 'published', lastError: null, publishedAt: '2026-12-29T10:05:00Z' }]}
        total={1}
        page={1}
        status="published"
        eventType=""
        notice="Event berhasil diantrekan untuk dicoba ulang."
        onStatusChange={noop}
        onEventTypeChange={noop}
        onPageChange={noop}
        onRefresh={noop}
        onRetry={noop}
      />,
    )
    expect(html).toContain('Terkirim')
    expect(html).toContain('Event berhasil diantrekan untuk dicoba ulang.')
    expect(html).not.toContain('Coba ulang')
    expect(html).not.toContain('outbox.')
  })

  it('renders empty state in English and Indonesian', () => {
    const htmlEn = renderToString(<OutboxAdminPanel farm={farm} locale="en" />)
    expect(htmlEn).toContain('No outbox events match the current filters.')
    expect(htmlEn).not.toContain('outbox.')

    const htmlId = renderToString(<OutboxAdminPanel farm={farm} locale="id" />)
    expect(htmlId).toContain('Tidak ada event outbox yang sesuai dengan filter saat ini.')
    expect(htmlId).not.toContain('outbox.')
  })

  it('has EN/ID parity for all outbox and apiError keys', () => {
    const enKeys = Object.keys(en).filter((k) => k.startsWith('outbox.') || k.startsWith('apiError.'))
    const idKeys = Object.keys(id).filter((k) => k.startsWith('outbox.') || k.startsWith('apiError.'))
    expect(enKeys.sort()).toEqual(idKeys.sort())
    expect(en['apiError.EQUIPMENT_RETIRED']).toBeTruthy()
    expect(id['apiError.EQUIPMENT_RETIRED']).toBeTruthy()
    expect(en['apiError.STORAGE_UNAVAILABLE']).toBeTruthy()
    expect(en['apiError.STORAGE_ERROR']).toBeTruthy()
    expect(en['apiError.ATTACHMENT_NOT_FOUND']).toBeTruthy()
  })
})
