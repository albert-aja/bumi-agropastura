// @vitest-environment jsdom
import { act } from 'react'
import { createRoot } from 'react-dom/client'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { CareCue, Farm } from '../../types/api'

const api = vi.hoisted(() => ({ careCues: vi.fn() }))
vi.mock('../../api/client', async (original) => ({ ...(await original<object>()), api }))
const { default: CareCueList, CARE_CUE_TEXT_KEYS } = await import('./CareCueList')

;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true

const farm = { id: 'f1', name: 'One', timezone: 'Asia/Jakarta' } as Farm
const farms = [farm]

const cue = (code: string, subjectLabel: string, from = -1, until = 1): CareCue => ({
  id: `${code}:${subjectLabel}`,
  code,
  subjectType: 'herd',
  subjectId: subjectLabel,
  subjectLabel,
  showFrom: new Date(Date.now() + from * 3_600_000).toISOString(),
  showUntil: new Date(Date.now() + until * 3_600_000).toISOString(),
  params: {},
  placeholder: true,
})

async function render(cues: CareCue[]) {
  api.careCues.mockResolvedValue({ generatedAt: new Date().toISOString(), cues, recentSprayHours: 24 })
  const host = document.body.appendChild(document.createElement('div'))
  const root = createRoot(host)
  await act(async () => root.render(<CareCueList farms={farms} locale="en" />))
  const html = host.innerHTML
  const text = host.textContent ?? ''
  await act(async () => root.unmount())
  host.remove()
  return { html, text }
}

describe('CareCueList', () => {
  afterEach(() => { delete CARE_CUE_TEXT_KEYS['test.code'] })

  it('draws nothing for an empty list', async () => {
    expect((await render([])).html).toBe('')
    expect(api.careCues).toHaveBeenCalledWith('f1')
  })

  it('draws nothing for a code it does not know', async () => {
    expect((await render([cue('from.a.newer.server', 'H1')])).html).toBe('')
  })

  it('lists the known cues whose window covers now', async () => {
    CARE_CUE_TEXT_KEYS['test.code'] = 'queue.empty'

    const { text } = await render([cue('test.code', 'H1'), cue('test.code', 'Later', 2, 3)])

    expect(text).toContain('Care reminders')
    expect(text).toContain('H1')
    expect(text).toContain('Not yet confirmed by an expert')
    expect(text).not.toContain('Later')
  })
})
