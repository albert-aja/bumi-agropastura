import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it, vi } from 'vitest'
import { buildAlertParams } from '../api/client'
import { toPage } from '../lib/paging'
import { getPlaybook } from '../lib/alertPlaybooks'
import { AlertPlaybookBlock } from './AlertsPanel'
import { Pagination } from './ui'

describe('AlertPlaybookBlock', () => {
  const pb = getPlaybook('FAUNA_HEAT_CRITICAL')!

  it('renders checklist steps, disclaimer, and encyclopedia link in EN and ID', () => {
    const enHtml = renderToStaticMarkup(
      <AlertPlaybookBlock playbook={pb} locale="en" canCreateWorkOrder={true} onCreateWorkOrder={vi.fn()} />,
    )
    expect(enHtml).toContain('Response playbook')
    expect(enHtml).toContain('Inspect affected pens immediately')
    expect(enHtml).toContain('href="#/help"')
    expect(enHtml).toContain('Create work order from playbook')
    expect(enHtml).not.toContain('playbook.')

    const idHtml = renderToStaticMarkup(
      <AlertPlaybookBlock playbook={pb} locale="id" canCreateWorkOrder={true} onCreateWorkOrder={vi.fn()} />,
    )
    expect(idHtml).toContain('Panduan respons')
    expect(idHtml).toContain('Periksa kandang terdampak segera')
    expect(idHtml).toContain('Buat perintah kerja dari panduan')
    expect(idHtml).not.toContain('playbook.')
  })

  it('hides work-order creation button for field operators', () => {
    const html = renderToStaticMarkup(
      <AlertPlaybookBlock playbook={pb} locale="en" canCreateWorkOrder={false} onCreateWorkOrder={vi.fn()} />,
    )
    expect(html).toContain('Response playbook')
    expect(html).not.toContain('Create work order from playbook')
  })
})

describe('alert search params and pagination envelope', () => {
  it('encodes server-side q and paged params while omitting blank q', () => {
    const params = buildAlertParams({ q: '  sensor drift  ', severity: 'WARNING', limit: 25, offset: 50, paged: true })
    expect(params.get('q')).toBe('sensor drift')
    expect(params.get('severity')).toBe('WARNING')
    expect(params.get('limit')).toBe('25')
    expect(params.get('offset')).toBe('50')
    expect(params.get('paged')).toBe('true')

    const blank = buildAlertParams({ q: '   ' })
    expect(blank.has('q')).toBe(false)
    expect(blank.has('paged')).toBe(false)
  })

  it('parses both PageResponse envelopes and legacy raw arrays safely', () => {
    const envelope = toPage({ items: [{ id: 'a1' }], limit: 25, offset: 0, totalCount: 3, hasMore: true })
    expect(envelope.items).toHaveLength(1)
    expect(envelope.totalCount).toBe(3)
    expect(envelope.hasMore).toBe(true)

    const legacy = toPage([{ id: 'a1' }, { id: 'a2' }], 25, 0)
    expect(legacy.items).toHaveLength(2)
    expect(legacy.totalCount).toBe(2)
    expect(legacy.hasMore).toBe(false)
  })

  it('renders total count, unknown dash, and page size selector in Pagination', () => {
    const known = renderToStaticMarkup(
      <Pagination page={1} pages={3} totalCount={64} pageSize={25} onPageSizeChange={vi.fn()} onChange={vi.fn()} locale="en" />,
    )
    expect(known).toContain('Total: 64')
    expect(known).toContain('Page 1 of 3')
    expect(known).toContain('Per page')

    const unknown = renderToStaticMarkup(
      <Pagination page={1} pages={1} totalCount={null} onChange={vi.fn()} locale="id" />,
    )
    expect(unknown).toContain('Total: —')
  })
})
