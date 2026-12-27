import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it, vi } from 'vitest'
import { getPlaybook } from '../lib/alertPlaybooks'
import { AlertPlaybookBlock } from './AlertsPanel'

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
